#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Explicit acquisition of reviewed build artifacts; no package installation.

The plan is bound to the exact selected source, catalogue and interpreter.
Only missing reviewed cache entries may be downloaded. Corrupt or unknown
existing files are preserved, not automatically repaired. No index fallback.
"""
import hashlib
import os
from pathlib import Path
import shutil
import stat
import tempfile
import time
from urllib.parse import urlsplit
from urllib.request import Request, build_opener, HTTPSHandler, HTTPRedirectHandler, ProxyHandler

import installation_lifecycle as life
import release_profile_lock as profiles
import release_sources as sources
import sdk_compatibility

MAX_TOTAL = 2 * 1024**3
MAX_SECONDS = 600
PYPI = "files.pythonhosted.org"
GITHUB = "github.com"
CDN = {"release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com"}


def origin(url, hosts, *, query=False):
    parts = urlsplit(url)
    if (parts.scheme != "https" or parts.hostname not in hosts or parts.username is not None
            or parts.password is not None or parts.port not in (None, 443)
            or parts.fragment or (parts.query and not query)):
        raise sources.VersionError("Unapproved artifact HTTPS origin")
    return parts


class Redirect(HTTPRedirectHandler):
    def __init__(self, initial):
        self.hosts = {initial} | (CDN if initial == GITHUB else set())

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        origin(newurl, self.hosts, query=True)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def validate_item(artifact, sdk_version=None):
    embedded = sdk_version is None and artifact.get("artifact") == "python-3.13.7-embed-amd64.zip"
    key = "licence_files" if sdk_version is not None or embedded else "license_files"
    if sdk_version is not None and artifact.get("use_policy") == sdk_compatibility.DIRECT_USE:
        sdk_compatibility.validate_direct_artifact(artifact, sdk_version)
    else:
        profiles.reviewed_artifact(artifact, key)
    filename = artifact["file"]
    if embedded:
        origin(artifact["url"], {"www.python.org"})
        if (filename != artifact["artifact"] or artifact["url"] != "https://www.python.org/ftp/python/3.13.7/" + filename
                or artifact["size"] != 10922561 or artifact["sha256"] != "f6cca216a359be84797cabb54149ce5e062afb16cc7567eb7fc51cacb2d86b65"):
            raise sources.VersionError("Embedded Python differs from reviewed bootstrap")
        folder = Path("cache")
        filename = "python.zip"
    elif sdk_version is None:
        parts = origin(artifact["url"], {PYPI})
        if not filename.endswith((".whl", ".tar.gz")) or parts.path.rsplit("/", 1)[-1] != filename:
            raise sources.VersionError("Unapproved package archive origin")
        folder = Path("cache")
    else:
        parts = origin(artifact["url"], {GITHUB})
        if parts.path != "/zephyrproject-rtos/sdk-ng/releases/download/v" + sdk_version + "/" + filename:
            raise sources.VersionError("Unapproved SDK archive origin")
        folder = sdk_compatibility.cache_relative(sdk_version)
    return {"relative_path": (folder / filename).as_posix(),
            "artifact": artifact, "sdk_version": sdk_version}


def cache_path(root, entry, create=False):
    # Derive the path again from the reviewed item; do not trust a caller path.
    if entry != validate_item(entry["artifact"], entry["sdk_version"]):
        raise sources.VersionError("Acquisition item identity changed")
    relative = Path(entry["relative_path"])
    parent = root
    for part in relative.parts[:-1]:
        parent = parent / part
        if not os.path.lexists(parent):
            if not create:
                return root / relative
            parent.mkdir()
        life.existing_directory(parent)
    return root / relative


def existing_verified(path, artifact):
    if not os.path.lexists(path):
        return False
    info = life.plain(path)
    if (not stat.S_ISREG(info.st_mode) or info.st_nlink != 1
            or info.st_size != artifact["size"] or profiles.digest(path) != artifact["sha256"]):
        raise sources.VersionError("Existing cache entry is invalid; preserved: " + str(path))
    return True


def plan(root, release, git):
    root = life.existing_directory(root)
    root, record, profile, lock, sdk, catalogue = profiles.reviewed_inputs(root, release, git)
    if profile.get("status") != "requirements-identified" or profile.get("blockers"):
        raise sources.VersionError("Release requirements are unresolved")
    if profiles.Version(profiles.platform.python_version()) < profiles.Version(profile["python_minimum"]):
        raise sources.VersionError("Selected Python is below the release minimum")
    profiles.require_catalogue_coverage(profile, lock["packages"])
    tags = set(profiles.sys_tags())
    entries = []
    for item in lock["packages"]:
        name = item["file"]
        if name.endswith(".whl"):
            if not profiles.parse_wheel_filename(name)[3].intersection(tags):
                continue
        elif (item.get("name"), item.get("version"), name) != ("docopt", "0.6.2", "docopt-0.6.2.tar.gz"):
            continue
        entries.append(validate_item(item))
    entries.extend(validate_item(item, sdk["version"]) for item in sdk["artifacts"])
    embedded = [item for item in lock["external_artifact_reviews"]
                if item["artifact"] == "python-3.13.7-embed-amd64.zip"]
    if lock["python"] != "3.13.7" or len(embedded) != 1:
        raise sources.VersionError("No reviewed embedded Python acquisition record")
    entries.append(validate_item({**embedded[0], "file": embedded[0]["artifact"],
                                  "size": 10922561,
                                  "url": "https://www.python.org/ftp/python/3.13.7/" + embedded[0]["artifact"]}))
    if len(entries) > 520 or not entries:
        raise sources.VersionError("Invalid acquisition catalogue size")
    entries.sort(key=lambda entry: entry["relative_path"])
    keys = [entry["relative_path"].casefold() for entry in entries]
    if len(set(keys)) != len(keys):
        raise sources.VersionError("Duplicate cache destination")
    total = sum(entry["artifact"]["size"] for entry in entries)
    if total > MAX_TOTAL:
        raise sources.VersionError("Reviewed acquisition catalogue exceeds size limit")
    identity = {"schema": 1, "kind": "reviewed-artifact-acquisition",
                "root": str(root), "release": release, "zephyr_commit": record["zephyr_commit"],
                "manifest_sha256": record["west_manifest_sha256"],
                "requirements_signature": profile["requirements_signature"],
                "python_sha256": profiles.digest(root / "python/python.exe"),
                "catalogue_sha256": catalogue, "sdk": sdk["version"], "entries": entries}
    return root, identity


def summary(root, identity):
    rows = []
    for entry in identity["entries"]:
        item = entry["artifact"]
        path = cache_path(root, entry)
        present = existing_verified(path, item)
        rows.append({"file": entry["relative_path"], "size": item["size"],
                     "sha256": item["sha256"], "cached": present})
    return {"schema": 1, "status": "ACQUISITION_REVIEW_ONLY",
            "release": identity["release"], "sdk": identity["sdk"],
            "acquisition_sha256": life.fingerprint(identity),
            "artifacts": rows, "download_bytes": sum(row["size"] for row in rows if not row["cached"]),
            "scope": "all compatible reviewed catalogue candidates; exact dependency closure resolved offline afterwards",
            "build_ready": False}


def review(root, release, git):
    root, identity = plan(root, release, git)
    return summary(root, identity)


def download(root, entry, opener_factory=build_opener):
    artifact = entry["artifact"]
    path = cache_path(root, entry, create=True)
    if existing_verified(path, artifact):
        return False
    host = urlsplit(artifact["url"]).hostname
    opener = opener_factory(ProxyHandler({}), HTTPSHandler(), Redirect(host))
    deadline = time.monotonic() + MAX_SECONDS
    # Private staging; exclusive publication prevents replacing existing data.
    with tempfile.TemporaryDirectory(prefix=".zew-download-", dir=path.parent) as folder:
        temporary = Path(folder) / "artifact"
        request = Request(artifact["url"], headers={"User-Agent": "Zephyr-Eclipse-Workbench",
                                                   "Accept-Encoding": "identity"})
        count = 0
        digest = hashlib.sha256()
        with opener.open(request, timeout=30) as response, temporary.open("xb") as stream:
            origin(response.geturl(), {host} | (CDN if host == GITHUB else set()), query=True)
            while block := response.read(262144):
                count += len(block)
                if count > artifact["size"] or time.monotonic() > deadline:
                    raise sources.VersionError("Artifact download exceeded reviewed size or time limit")
                stream.write(block)
                digest.update(block)
            stream.flush()
            os.fsync(stream.fileno())
        if count != artifact["size"] or digest.hexdigest() != artifact["sha256"]:
            raise sources.VersionError("Downloaded artifact differs from reviewed bytes: " + artifact["file"])
        # Hard-link publication fails if a destination appeared concurrently.
        # On success remove the private name before rechecking link count.
        os.link(temporary, path)
        temporary.unlink()
        existing_verified(path, artifact)
    return True


def acquire(root, release, git, approved):
    if not isinstance(approved, str) or not profiles.HEX.fullmatch(approved):
        raise sources.VersionError("Approve the exact acquisition plan first")
    root = life.existing_directory(root)
    with life.lifecycle_lock(root):
        root, identity = plan(root, release, git)
        if life.fingerprint(identity) != approved:
            raise sources.VersionError("Acquisition plan changed; review again")
        before = summary(root, identity)
        if shutil.disk_usage(root).free < before["download_bytes"] + 64 * 1024**2:
            raise sources.VersionError("Insufficient free disk space for reviewed downloads")
        count = 0
        for entry in identity["entries"]:
            if download(root, entry):
                count += 1
                print("Verified cache entry: " + entry["relative_path"], flush=True)
        # Local pure-Python derivation is part of the approved acquisition;
        # no source code is executed and existing files are preserved.
        docopt = [entry["artifact"] for entry in identity["entries"]
                  if entry["sdk_version"] is None and entry["artifact"].get("name") == "docopt"]
        if len(docopt) > 1:
            raise sources.VersionError("Ambiguous reviewed Docopt source")
        if docopt:
            profiles.materialize_docopt_wheel(docopt[0], root / "cache")
        result = summary(root, identity)
        if result["download_bytes"]:
            raise sources.VersionError("Acquisition incomplete")
        return {**result, "status": "ARTIFACT_CACHE_VERIFIED", "downloaded": count}


def fetch_sdk_checksums(root, release, git, *, opener_factory=build_opener):
    """Explicit network action, exact source-recommended SDK only.

    Use existing reviewed pins for the current SDK; for legacy releases,
    cache the official release manifest rather than accepting caller-supplied
    archive digests. This relies on authenticated upstream HTTPS and a trusted
    local cache; the manifest is not a separate cryptographic signature.
    """
    root = life.existing_directory(root)
    with life.lifecycle_lock(root):
        root, _, profile = profiles.reviewed_inputs(root, release, git, source_only=True)
        version = profile["sdk_recommended"]
        if version == sdk_compatibility.CURRENT:
            # The current SDK already has reviewed, pinned archive hashes.
            # Do not look for it in the legacy manifest-only catalogue.
            _, selected, _ = profiles.reviewed_sdk_inputs(root, profile)
            return {"schema": 1, "status": "SDK_CHECKSUMS_AVAILABLE", "release": release,
                    "sdk": version, "checksum_sha256": life.fingerprint(selected),
                    "artifacts": selected["artifacts"], "build_ready": False}
        catalogue = life.read_json(Path(__file__).with_name(sdk_compatibility.CATALOG))
        rows = [row for row in catalogue["review_candidates"]
                if row.get("version") == version and row.get("use_policy") == sdk_compatibility.DIRECT_USE]
        if len(rows) != 1:
            raise sources.VersionError("No supported upstream checksum candidate for " + str(version))
        candidate = rows[0]
        artifacts = sdk_compatibility.validate_legacy(candidate)
        if all(profiles.HEX.fullmatch(str(item.get("sha256", ""))) for item in artifacts):
            selected = sdk_compatibility.direct_profile(candidate, root)
        else:
            size = candidate.get("manifest_size")
            if type(size) is not int or not 0 < size <= 128 * 1024:
                raise sources.VersionError("No exact official manifest identity")
            folder = root
            for part in sdk_compatibility.cache_relative(version).parts:
                folder = folder / part
                if not os.path.lexists(folder):
                    folder.mkdir()
                life.existing_directory(folder)
            target = folder / sdk_compatibility.MANIFEST
            if not os.path.lexists(target):
                url = "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/v" + version + "/sha256.sum"
                opener = opener_factory(ProxyHandler({}), HTTPSHandler(), Redirect(GITHUB))
                deadline = time.monotonic() + 60
                with tempfile.TemporaryDirectory(prefix=".zew-checksums-", dir=folder) as temporary:
                    path = Path(temporary) / "sha256.sum"
                    with opener.open(Request(url, headers={"User-Agent": "Zephyr-Eclipse-Workbench",
                                                            "Accept-Encoding": "identity"}), timeout=20) as response:
                        origin(response.geturl(), {GITHUB} | CDN, query=True)
                        data = response.read(size + 1)
                    if len(data) != size or time.monotonic() > deadline:
                        raise sources.VersionError("Official checksum manifest size or deadline mismatch")
                    hashes = sdk_compatibility.manifest_hashes(data, [item["file"] for item in artifacts])
                    if any(item["sha256"] is not None and hashes[item["file"]] != item["sha256"] for item in artifacts):
                        raise sources.VersionError("Official checksum manifest conflicts with pinned metadata")
                    with path.open("xb") as stream:
                        stream.write(data)
                        stream.flush()
                        os.fsync(stream.fileno())
                    os.link(path, target)
                    path.unlink()
            selected = sdk_compatibility.direct_profile(candidate, root)
        return {"schema": 1, "status": "SDK_CHECKSUMS_AVAILABLE", "release": release,
                "sdk": version, "checksum_sha256": life.fingerprint(selected),
                "artifacts": selected["artifacts"], "build_ready": False}
