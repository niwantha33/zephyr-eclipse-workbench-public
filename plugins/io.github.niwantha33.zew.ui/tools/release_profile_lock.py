#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Resolve an exact-release artifact proposal using only reviewed cached wheels.

No installation, network, source builds or readiness changes. The caller must
trust the packaged catalogue and selected interpreter. An artifact proposal is
not firmware qualification. Unsupported catalogues remain source-only.
"""
import argparse
import base64
import csv
import io
import stat
from email.parser import BytesParser
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import sys
import tempfile
import tarfile
from urllib.parse import urlsplit
from urllib.request import url2pathname
import zipfile

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))

from packaging.requirements import Requirement
from packaging.markers import default_environment
from packaging.tags import sys_tags
from packaging.utils import canonicalize_name, parse_wheel_filename
from packaging.version import Version

import release_sources as sources
import sdk_compatibility
from project_versions import relative_path

MAX_ARCHIVE = 512 * 1024 * 1024
MAX_TOTAL = 2 * 1024 * 1024 * 1024
MAX_METADATA = 2 * 1024 * 1024
HEX = re.compile(r"[0-9a-f]{64}")


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        while block := stream.read(262144):
            value.update(block)
    return value.hexdigest()


def reviewed_artifact(item, license_key):
    name = item["file"]
    notices = item.get(license_key)
    if (not re.fullmatch(r"[A-Za-z0-9_.+-]+", name) or name in (".", "..")
            or type(item.get("size")) is not int or not 0 < item["size"] <= MAX_ARCHIVE
            or not HEX.fullmatch(str(item.get("sha256", "")))
            or item.get("review") != "approved-build-use" or item.get("mandatory_fees") is not False
            or not isinstance(notices, list) or not notices or len(notices) > 256):
        raise sources.VersionError("Artifact lacks an exact reviewed identity: " + name)
    seen = set()
    for notice in notices:
        path = notice["path"]
        if (relative_path(path).as_posix() != path or path.casefold() in seen
                or not HEX.fullmatch(str(notice.get("sha256", "")))):
            raise sources.VersionError("Unsafe or duplicate reviewed licence path: " + name)
        seen.add(path.casefold())
    return item


def select_sdk(profile, catalog, host, toolchain):
    """Exact host/recommended-version selection, never substitute an SDK."""
    matches = [entry for entry in catalog if entry.get("version") == profile["sdk_recommended"]
               and entry.get("host") == host and entry.get("toolchain") == toolchain]
    if len(matches) != 1:
        raise sources.VersionError("No unique reviewed SDK profile for " + str(profile["sdk_recommended"])
                                   + " / " + host + " / " + toolchain)
    selected = matches[0]
    version = selected["version"]
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        raise sources.VersionError("Invalid reviewed SDK release")
    artifacts = selected["artifacts"]
    if not isinstance(artifacts, list) or not 1 <= len(artifacts) <= 8:
        raise sources.VersionError("Missing or oversized reviewed SDK artifact list")
    names = set()
    for item in artifacts:
        if selected.get("use_policy") == sdk_compatibility.DIRECT_USE:
            sdk_compatibility.validate_legacy(selected)
            sdk_compatibility.validate_direct_artifact(item, version)
        else:
            reviewed_artifact(item, "licence_files")
        url = "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/v" + version + "/" + item["file"]
        if item["url"] != url or item["file"].casefold() in names:
            raise sources.VersionError("SDK artifact origin or identity differs from reviewed release")
        names.add(item["file"].casefold())
    return selected


def requirement(text):
    if not isinstance(text, str) or not 0 < len(text) <= 1024 or "\n" in text or "\r" in text:
        raise sources.VersionError("Invalid dependency requirement")
    value = Requirement(text)
    if value.url:
        raise sources.VersionError("Direct URL requirements need independent review; offline resolution refused")
    return value


def wheel_metadata(path, item):
    """Check the exact reviewed archive, identity, notices and transitive URLs."""
    name, version, _, tags = parse_wheel_filename(path.name)
    if name != canonicalize_name(item["name"]) or version != Version(item["version"]):
        raise sources.VersionError("Wheel filename identity differs from catalogue: " + path.name)
    if not tags.intersection(sys_tags()):
        raise sources.VersionError("Wheel is incompatible with selected interpreter: " + path.name)
    with zipfile.ZipFile(path) as wheel:
        entries = wheel.infolist()
        if len(entries) > 50000:
            raise sources.VersionError("Wheel metadata inventory exceeds limit")
        metadata = [entry for entry in entries if entry.filename.endswith(".dist-info/METADATA")]
        if len(metadata) != 1:
            raise sources.VersionError("Wheel metadata identity is ambiguous")
        def read(entry):
            if entry.file_size > MAX_METADATA:
                raise sources.VersionError("Wheel metadata or notice exceeds limit")
            return wheel.read(entry)
        info = BytesParser().parsebytes(read(metadata[0]))
        if (canonicalize_name(info.get("Name", "")) != name or Version(info.get("Version", "")) != version
                or len(info.get_all("Name", [])) != 1 or len(info.get_all("Version", [])) != 1):
            raise sources.VersionError("Wheel METADATA identity differs from catalogue")
        for dep in info.get_all("Requires-Dist", []):
            requirement(dep)
        for notice in item["license_files"]:
            matching = [entry for entry in entries if entry.filename == notice["path"]]
            if len(matching) != 1 or hashlib.sha256(read(matching[0])).hexdigest() != notice["sha256"]:
                raise sources.VersionError("Wheel licence bytes differ from reviewed record: " + path.name)



def reviewed_docopt_wheel(source, cache):
    """Derive a review candidate only from the exact approved source and local
    wheel. Compare all executable code and the licence to source bytes.
    Local build receipts alone are not sufficient; no source code is run here.
    """
    reviewed_artifact(source, "license_files")
    if (source["name"], source["version"], source["file"]) != ("docopt", "0.6.2", "docopt-0.6.2.tar.gz"):
        raise sources.VersionError("Unsupported source-wheel review")
    archive = cache / source["file"]
    proof = cache / "docopt-local-build.json"
    if not proof.exists() and not sources.is_link(proof):
        return None
    for path in (archive, proof):
        if sources.is_link(path) or not path.is_file():
            raise sources.VersionError("Missing or linked local wheel provenance")
    if archive.stat().st_size != source["size"] or digest(archive) != source["sha256"] or proof.stat().st_size > 16384:
        raise sources.VersionError("Local Docopt source/provenance differs from review")
    record = json.loads(proof.read_text(encoding="utf-8"))
    filename = record.get("wheel", "")
    if (record.get("name") != "docopt" or record.get("version") != "0.6.2"
            or record.get("source_sha256") != source["sha256"]
            or not re.fullmatch(r"docopt-0\.6\.2-[A-Za-z0-9_.-]+\.whl", filename)
            or not HEX.fullmatch(str(record.get("wheel_sha256", "")))):
        raise sources.VersionError("Invalid local Docopt build receipt")
    wheel = cache / filename
    if (sources.is_link(wheel) or not wheel.is_file() or not 0 < wheel.stat().st_size <= 2 * 1024**2
            or digest(wheel) != record["wheel_sha256"]):
        raise sources.VersionError("Local Docopt wheel differs from recorded bytes")
    notice = source["license_files"][0]
    with tarfile.open(archive) as tar:
        def source_bytes(name):
            matches = [entry for entry in tar.getmembers() if entry.name == name]
            if len(matches) != 1 or not matches[0].isfile() or matches[0].size > MAX_METADATA:
                raise sources.VersionError("Invalid reviewed Docopt source member")
            with tar.extractfile(matches[0]) as stream:
                return stream.read()
        code = source_bytes("docopt-0.6.2/docopt.py")
        licence = source_bytes(notice["path"])
    if hashlib.sha256(licence).hexdigest() != notice["sha256"]:
        raise sources.VersionError("Docopt source licence differs from review")
    info_dir = "docopt-0.6.2.dist-info/"
    metadata_names = {"METADATA", "WHEEL", "RECORD", "top_level.txt",
                      "LICENSE-MIT", "licenses/LICENSE-MIT"}
    with zipfile.ZipFile(wheel) as zipped:
        entries = zipped.infolist()
        names = [entry.filename for entry in entries]
        if (len(names) != len(set(names)) or len(names) > 16
                or sum(entry.file_size for entry in entries) > MAX_METADATA
                or any(entry.is_dir() or stat.S_IFMT(entry.external_attr >> 16) not in (0, stat.S_IFREG)
                       for entry in entries)
                or any(name != "docopt.py" and
                       (not name.startswith(info_dir) or name[len(info_dir):] not in metadata_names)
                       for name in names)
                or not {"docopt.py", info_dir + "METADATA", info_dir + "WHEEL",
                        info_dir + "RECORD"}.issubset(names)):
            raise sources.VersionError("Unexpected executable or metadata in local Docopt wheel")
        if zipped.read("docopt.py") != code:
            raise sources.VersionError("Local Docopt executable code differs from reviewed source")
        notices = [name for name in names if name.endswith("/LICENSE-MIT")]
        if len(notices) != 1 or zipped.read(notices[0]) != licence:
            raise sources.VersionError("Local Docopt licence differs from reviewed source")
        # RECORD cannot point outside the reviewed wheel or name hidden extras.
        rows = list(csv.reader(io.StringIO(zipped.read(info_dir + "RECORD").decode("utf-8"))))
        if len(rows) != len(names) or any(len(row) != 3 for row in rows):
            raise sources.VersionError("Invalid local Docopt RECORD")
        if sorted(row[0] for row in rows) != sorted(names):
            raise sources.VersionError("Local Docopt RECORD differs from archive inventory")
        for name, checksum, size in rows:
            if name == info_dir + "RECORD":
                if checksum or size:
                    raise sources.VersionError("Unexpected local Docopt RECORD self-hash")
                continue
            data = zipped.read(name)
            expected = "sha256=" + base64.urlsafe_b64encode(hashlib.sha256(data).digest()).decode("ascii").rstrip("=")
            if checksum != expected or size != str(len(data)):
                raise sources.VersionError("Local Docopt RECORD integrity mismatch")
        wheel_info = BytesParser().parsebytes(zipped.read(info_dir + "WHEEL"))
        if wheel_info.get("Root-Is-Purelib", "").lower() != "true":
            raise sources.VersionError("Local Docopt must be a pure Python wheel")
        meta = BytesParser().parsebytes(zipped.read(info_dir + "METADATA"))
        if meta.get_all("Requires-Dist", []) or meta.get_all("Provides-Extra", []):
            raise sources.VersionError("Unexpected local Docopt dependencies")
    result = dict(source, file=filename, sha256=record["wheel_sha256"],
                  size=wheel.stat().st_size, license_files=[{"path": notices[0], "sha256": notice["sha256"]}],
                  local_source={"file": source["file"], "sha256": source["sha256"],
                                "wheel_provenance": "source-code-and-licence-byte-match"})
    wheel_metadata(wheel, result)
    return result


def materialize_docopt_wheel(source, cache):
    """Build a deterministic pure-Python wheel from the exact reviewed module.

    Only Docopt 0.6.2 is supported. No setup.py, build backend, or downloaded
    source code is executed. Keep the original source archive and licence.
    Caller must own the installation lifecycle lock. Existing cache entries
    are never replaced; a crash before writing provenance can be retried only
    when the existing wheel exactly matches the deterministic reconstruction.
    """
    import installation_lifecycle as life

    cache = life.existing_directory(cache)
    reviewed_artifact(source, "license_files")
    if (source.get("name"), source.get("version"), source["file"]) != (
            "docopt", "0.6.2", "docopt-0.6.2.tar.gz"):
        raise sources.VersionError("Unsupported deterministic source wheel")
    if len(source["license_files"]) != 1 or source["license_files"][0]["path"] != "docopt-0.6.2/LICENSE-MIT":
        raise sources.VersionError("Unexpected reviewed Docopt licence inventory")
    existing = reviewed_docopt_wheel(source, cache)
    if existing is not None:
        return existing
    archive = cache / source["file"]
    info = life.plain(archive)
    if (not stat.S_ISREG(info.st_mode) or info.st_nlink != 1
            or info.st_size != source["size"] or digest(archive) != source["sha256"]):
        raise sources.VersionError("Docopt source differs from reviewed bytes")
    # Read only selected regular members, never extract the archive or run it.
    with tarfile.open(archive, "r:gz") as tar:
        members = tar.getmembers()
        if len(members) > 500 or sum(item.size for item in members) > 16 * 1024**2:
            raise sources.VersionError("Docopt source archive exceeds bounds")
        def read_member(name):
            entries = [item for item in members if item.name == name]
            if len(entries) != 1 or not entries[0].isfile() or not 0 < entries[0].size <= MAX_METADATA:
                raise sources.VersionError("Invalid reviewed Docopt source member: " + name)
            with tar.extractfile(entries[0]) as stream:
                data = stream.read(MAX_METADATA + 1)
            if len(data) != entries[0].size:
                raise sources.VersionError("Incomplete Docopt source member")
            return data
        module = read_member("docopt-0.6.2/docopt.py")
        notice = read_member("docopt-0.6.2/LICENSE-MIT")
    if hashlib.sha256(notice).hexdigest() != source["license_files"][0]["sha256"]:
        raise sources.VersionError("Docopt source licence differs from review")
    if digest(archive) != source["sha256"]:
        raise sources.VersionError("Docopt source changed during materialization")

    info_dir = "docopt-0.6.2.dist-info/"
    filename = "docopt-0.6.2-py3-none-any.whl"
    files = {
        "docopt.py": module,
        info_dir + "LICENSE-MIT": notice,
        info_dir + "METADATA": b"Metadata-Version: 2.1\nName: docopt\nVersion: 0.6.2\nLicense: MIT\n\n",
        info_dir + "WHEEL": b"Wheel-Version: 1.0\nGenerator: zew-reviewed-docopt-1\nRoot-Is-Purelib: true\nTag: py3-none-any\n",
        info_dir + "top_level.txt": b"docopt\n",
    }
    rows = []
    for name, data in sorted(files.items()):
        checksum = base64.urlsafe_b64encode(hashlib.sha256(data).digest()).decode("ascii").rstrip("=")
        rows.append((name, "sha256=" + checksum, str(len(data))))
    rows.append((info_dir + "RECORD", "", ""))
    record = io.StringIO(newline="")
    csv.writer(record, lineterminator="\n").writerows(rows)
    files[info_dir + "RECORD"] = record.getvalue().encode("utf-8")
    with tempfile.TemporaryDirectory(prefix=".zew-docopt-", dir=cache) as directory:
        private = Path(directory)
        wheel = private / filename
        with zipfile.ZipFile(wheel, "x", compression=zipfile.ZIP_STORED) as zipped:
            for name, data in sorted(files.items()):
                entry = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
                entry.create_system = 3
                entry.external_attr = (stat.S_IFREG | 0o644) << 16
                zipped.writestr(entry, data)
        # Verify with exactly the same verifier used by offline resolution.
        shutil.copyfile(archive, private / source["file"])
        proof = {"name": "docopt", "version": "0.6.2", "source_sha256": source["sha256"],
                 "wheel_sha256": digest(wheel), "wheel": filename,
                 "materializer": "zew-reviewed-docopt-1"}
        life.write_once(private / "docopt-local-build.json", proof)
        reviewed_docopt_wheel(source, private)
        target = cache / filename
        if os.path.lexists(target):
            info = life.plain(target)
            if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or digest(target) != proof["wheel_sha256"]:
                raise sources.VersionError("Existing Docopt wheel differs; preserved for manual review")
        else:
            os.link(wheel, target)
            wheel.unlink()
        # Publish only after the wheel exists. Never replace a provenance file.
        os.link(private / "docopt-local-build.json", cache / "docopt-local-build.json")
        (private / "docopt-local-build.json").unlink()
    return reviewed_docopt_wheel(source, cache)


def resolve_wheels(profile, packages, cache):
    """Use pip's solver for this interpreter, ignoring installed packages.

    The wheelhouse contains only exact reviewed bytes. No sdist is executed;
    missing reviewed wheels are an explicit blocker, not an online fallback.
    """
    if profile.get("status") != "requirements-identified" or profile.get("blockers"):
        raise sources.VersionError("Release requirements are unresolved")
    if Version(platform.python_version()) < Version(profile["python_minimum"]):
        raise sources.VersionError("Selected Python is below the release minimum")
    if not cache.is_dir() or sources.is_link(cache) or len(packages) > 512:
        raise sources.VersionError("Invalid reviewed wheel cache or oversized catalogue")
    reqs, constraints = [], []
    for row in profile["requirements"]:
        if row["kind"] not in ("requirement", "constraint"):
            raise sources.VersionError("Unsupported requirement kind")
        value = str(requirement(row["text"]))
        (reqs if row["kind"] == "requirement" else constraints).append(value)
    if not reqs or len(reqs) + len(constraints) > 4096:
        raise sources.VersionError("Invalid requirement graph size")
    # Host tools use the selected release's CMake minimum, not the starter lock.
    reqs.extend(["cmake>=" + str(Version(profile["cmake_minimum"])), "ninja"])
    available_tags = set(sys_tags())
    with tempfile.TemporaryDirectory(prefix="zew-profile-") as directory:
        stage = Path(directory).resolve()
        house = stage / "wheels"; house.mkdir()
        records, seen, missing, total = {}, set(), [], 0
        for item in packages:
            if not item["file"].endswith(".whl"):
                if item["name"] != "docopt":
                    continue
                item = reviewed_docopt_wheel(item, cache)
                if item is None:
                    continue
            reviewed_artifact(item, "license_files")
            filename = item["file"]
            url = urlsplit(item["url"])
            origin_filename = item.get("local_source", {}).get("file", filename)
            if (url.scheme != "https" or url.netloc != "files.pythonhosted.org"
                    or url.path.rsplit("/", 1)[-1] != origin_filename or url.query or url.fragment):
                raise sources.VersionError("Wheel has an unreviewed download origin: " + filename)
            if filename.casefold() in seen:
                raise sources.VersionError("Duplicate reviewed wheel filename")
            seen.add(filename.casefold())
            if not parse_wheel_filename(filename)[3].intersection(available_tags):
                continue
            path = cache / filename
            if sources.is_link(path):
                raise sources.VersionError("Linked wheel cache entry refused")
            if not path.exists():
                missing.append(filename)
                continue
            if not path.is_file() or path.stat().st_size != item["size"] or digest(path) != item["sha256"]:
                raise sources.VersionError("Cached wheel differs from reviewed bytes: " + filename)
            total += item["size"]
            if total > MAX_TOTAL:
                raise sources.VersionError("Wheelhouse exceeds byte limit")
            copied = house / filename
            shutil.copyfile(path, copied)
            if digest(copied) != item["sha256"]:
                raise sources.VersionError("Wheel changed during staging")
            wheel_metadata(copied, item)
            records[filename] = item
        if not records:
            raise sources.VersionError("No compatible reviewed wheels in the local cache")
        request = stage / "requirements.txt"; request.write_text("\n".join(reqs) + "\n", encoding="utf-8")
        limits = stage / "constraints.txt"; limits.write_text("\n".join(constraints) + "\n", encoding="utf-8")
        report = stage / "report.json"
        env = {key: value for key, value in os.environ.items()
               if not key.upper().startswith(("PYTHON", "PIP_", "VIRTUAL_ENV", "CONDA_"))}
        env["PIP_CONFIG_FILE"] = os.devnull
        command = [sys.executable, "-I", "-X", "utf8", "-m", "pip", "--isolated", "install",
                   "--disable-pip-version-check", "--no-cache-dir", "--no-index", "--only-binary=:all:",
                   "--ignore-installed", "--dry-run", "--report", str(report), "--find-links", str(house),
                   "-r", str(request), "-c", str(limits)]
        result = subprocess.run(command, cwd=stage, env=env, stdin=subprocess.DEVNULL,
                                capture_output=True, text=True, errors="replace", timeout=120)
        if result.returncode or not report.is_file() or report.stat().st_size > 8 * 1024 * 1024:
            raise sources.VersionError("Reviewed cached wheels cannot resolve this release (source archives are not used): "
                                       + result.stderr[-1000:])
        data = json.loads(report.read_text(encoding="utf-8"))
        if data.get("version") != "1" or not isinstance(data.get("install"), list):
            raise sources.VersionError("Unsupported pip resolution report")
        selected = {}
        for row in data["install"]:
            url = urlsplit(row["download_info"]["url"])
            path = Path(url2pathname(url.path)).resolve()
            if url.scheme != "file" or url.netloc or url.query or url.fragment or path.parent != house or path.name not in records:
                raise sources.VersionError("Resolver selected an artifact outside the reviewed wheelhouse")
            item = records[path.name]
            name = canonicalize_name(item["name"])
            if (name in selected or canonicalize_name(row["metadata"]["name"]) != name
                    or Version(row["metadata"]["version"]) != Version(item["version"])
                    or digest(path) != item["sha256"]):
                raise sources.VersionError("Resolver selected an inconsistent artifact identity")
            selected[name] = item
        if not {"west", "cmake", "ninja"}.issubset(selected):
            raise sources.VersionError("Required host tools are missing from resolution")
        return {"packages": [selected[name] for name in sorted(selected)],
                "uncached_candidates": sorted(missing), "resolver_version": data.get("pip_version")}


def catalogue_gaps(profile, packages, *, tags=None, environment=None):
    """Necessary direct-dependency coverage, not a transitive solver or approval.

    Evaluate the selected interpreter's markers and compatible wheel tags.
    An absent direct requirement cannot be fixed by downloading the existing
    catalogue. Do not substitute versions or fetch additional packages.
    """
    if profile.get("status") != "requirements-identified" or profile.get("blockers"):
        raise sources.VersionError("Release requirements are unresolved")
    if Version(platform.python_version()) < Version(profile["python_minimum"]):
        raise sources.VersionError("Selected Python is below the release minimum")
    if not isinstance(packages, list) or len(packages) > 512:
        raise sources.VersionError("Invalid reviewed package catalogue")
    tags = set(sys_tags()) if tags is None else set(tags)
    environment = default_environment() if environment is None else dict(environment)
    environment["extra"] = ""
    required, constraints = {}, {}
    for row in profile["requirements"]:
        if row["kind"] not in ("requirement", "constraint"):
            raise sources.VersionError("Unsupported requirement kind")
        req = requirement(row["text"])
        if req.marker is not None and not req.marker.evaluate(environment):
            continue
        name = canonicalize_name(req.name)
        group = required if row["kind"] == "requirement" else constraints
        group.setdefault(name, []).append(req)
    if not required:
        raise sources.VersionError("Invalid requirement graph size")
    for text in ("cmake>=" + str(Version(profile["cmake_minimum"])), "ninja"):
        req = requirement(text)
        required.setdefault(canonicalize_name(req.name), []).append(req)

    versions = {}
    for item in packages:
        reviewed_artifact(item, "license_files")
        name, version = canonicalize_name(item["name"]), Version(item["version"])
        filename = item["file"]
        if filename.endswith(".whl"):
            wheel_name, wheel_version, _, wheel_tags = parse_wheel_filename(filename)
            if wheel_name != name or wheel_version != version:
                raise sources.VersionError("Reviewed wheel filename differs from package identity")
            if not wheel_tags.intersection(tags):
                continue
        elif (name, str(version), filename) != ("docopt", "0.6.2", "docopt-0.6.2.tar.gz"):
            continue
        versions.setdefault(name, set()).add(version)

    gaps = []
    for name, requirements in sorted(required.items()):
        checks = requirements + constraints.get(name, [])
        if not any(all(req.specifier.contains(version, prereleases=True) for req in checks)
                   for version in versions.get(name, ())):
            gaps.append({"name": name, "requirements": sorted({str(req) for req in checks}),
                         "catalogued_versions": sorted(str(version) for version in versions.get(name, ()))})
    return gaps


def require_catalogue_coverage(profile, packages):
    gaps = catalogue_gaps(profile, packages)
    if gaps:
        details = "; ".join(", ".join(row["requirements"]) for row in gaps)
        raise sources.VersionError("Reviewed catalogue cannot resolve this release; "
                                   "missing compatible direct requirements: " + details
                                   + ". Review exact additional wheel artifacts before downloading.")
    return gaps


def alternate_packages(lock, release):
    """Only packaged, independently reviewed additions; never a user cache catalogue."""
    additions = lock.get("alternate_release_packages", {})
    if not isinstance(additions, dict) or len(additions) > 32:
        raise sources.VersionError("Invalid alternate-release package catalogue")
    extra = additions.get(release)
    if extra is None:
        return lock
    if (not isinstance(extra, dict) or extra.get("host") != "windows-x86_64"
            or extra.get("schema") != 1
            or not HEX.fullmatch(str(extra.get("review_evidence_sha256", "")))
            or not HEX.fullmatch(str(extra.get("review_decisions_sha256", "")))
            or not isinstance(extra.get("packages"), list) or not extra["packages"]):
        raise sources.VersionError("Invalid reviewed alternate-release catalogue")
    merged = list(lock["packages"])
    names = {item["file"].casefold(): item for item in merged}
    for item in extra["packages"]:
        reviewed_artifact(item, "license_files")
        if not item["file"].endswith(".whl"):
            raise sources.VersionError("Alternate-release additions must be reviewed wheels")
        name = item["file"].casefold()
        if name in names:
            if names[name] != item:
                raise sources.VersionError("Conflicting reviewed wheel identity: " + item["file"])
            continue
        names[name] = item
        merged.append(item)
    if len(merged) > 512:
        raise sources.VersionError("Alternate-release catalogue exceeds limit")
    # Starter setup still reads only the original packages from setup-lock.json.
    # The original catalogue digest already covers the additions in that file.
    return {**lock, "packages": merged}


def reviewed_inputs(root, release, git, *, source_only=False):
    """Read exact source requirements and the existing packaged reviewed catalogue."""
    root, workspace = sources.fresh_root(root, release)
    python = root / "python/python.exe"
    if Path(sys.executable).resolve() != python.resolve() or sys.platform != "win32" or platform.machine().lower() not in ("amd64", "x86_64"):
        raise sources.VersionError("Select the candidate's managed Windows x64 interpreter")
    record = sources.verify_candidate(workspace, python, git, tool_root=root)
    if record["release"] != release:
        raise sources.VersionError("Source release mismatch")
    profile = sources.release_profile_metadata(workspace / "zephyr", record["zephyr_commit"], git,
                                               sources.source_environment(root, workspace, python, git))
    if source_only:
        return root, record, profile
    lock, sdk, catalogue_sha256 = reviewed_sdk_inputs(root, profile)
    return root, record, profile, alternate_packages(lock, release), sdk, catalogue_sha256


def read_packaged_lock():
    import setup
    lock_path = Path(__file__).resolve().with_name("setup-lock.json")
    if lock_path.stat().st_size > 4 * 1024 * 1024:
        raise sources.VersionError("Packaged reviewed catalogue exceeds limit")
    lock = json.loads(lock_path.read_text(encoding="utf-8"))
    setup.validate_lock(lock)
    return lock_path, lock


def reviewed_sdk_inputs(root, profile):
    """Use one validated packaged SDK identity for checksum and profile actions."""
    import setup
    lock_path, lock = read_packaged_lock()
    reviews = {entry["artifact"]: entry for entry in lock["external_artifact_reviews"]}
    artifacts = []
    for item in setup.SDK_ASSETS:
        review = reviews[item["file"]]
        if review["sha256"] != item["sha256"]:
            raise sources.VersionError("Packaged SDK review digest mismatch")
        artifacts.append({**review, **item})
    # Preserve the existing 1.0.1 proposal identity; the packaged legacy
    # catalogue is consulted only when that release explicitly recommends it.
    catalogue_sha256 = digest(lock_path)
    catalog = [{"version": lock["sdk"], "host": "windows-x86_64",
                "toolchain": lock["toolchain"], "artifacts": artifacts}]
    if profile["sdk_recommended"] != lock["sdk"]:
        legacy_path = lock_path.with_name(sdk_compatibility.CATALOG)
        catalog.extend(sdk_compatibility.read_catalog(legacy_path, root, profile["sdk_recommended"]))
        # Bind the chosen profile to the exact packaged review catalogue bytes.
        catalogue_sha256 = hashlib.sha256((catalogue_sha256 + ":" + digest(legacy_path)).encode("ascii")).hexdigest()
    sdk = select_sdk(profile, catalog, "windows-x86_64", "x86_64-zephyr-elf")
    return lock, sdk, catalogue_sha256


def plan_cached_profile(root, release, git):
    root, record, profile, lock, sdk, catalogue_sha256 = reviewed_inputs(root, release, git)
    python = root / "python/python.exe"
    require_catalogue_coverage(profile, lock["packages"])
    resolution = resolve_wheels(profile, lock["packages"], root / "cache")
    identity = {"schema": 1, "kind": "release-artifact-proposal", "release": release,
                "zephyr_commit": record["zephyr_commit"], "manifest_sha256": record["west_manifest_sha256"],
                "requirements_signature": profile["requirements_signature"], "host": "windows-x86_64",
                "python": platform.python_version(), "python_sha256": digest(python),
                "catalogue_sha256": catalogue_sha256, "sdk": sdk, "packages": resolution["packages"],
                "resolver_version": resolution["resolver_version"]}
    fingerprint = hashlib.sha256(json.dumps(identity, sort_keys=True, separators=(",", ":")).encode("utf-8")).hexdigest()
    return {**identity, "profile_sha256": fingerprint, "status": "reviewed-artifact-proposal",
            "uncached_candidates": resolution["uncached_candidates"], "installed": False,
            "build_ready": False, "firmware_built": False}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--release", required=True)
    parser.add_argument("--git", type=Path, required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(plan_cached_profile(args.root, args.release, args.git), sort_keys=True))
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError, zipfile.BadZipFile) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
