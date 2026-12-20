# SPDX-License-Identifier: Apache-2.0
"""Exact upstream Linux x86-64 SDK assets; local use, not redistribution."""
import hashlib
import os
from pathlib import Path, PurePosixPath
import posixpath
import re
import shutil
import stat
import tarfile
import tempfile
import time
from urllib.parse import urlsplit
from urllib.request import Request, build_opener, HTTPRedirectHandler, ProxyHandler

BASE = "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/"
CDN = {"github.com", "release-assets.githubusercontent.com",
       "objects.githubusercontent.com", "github-releases.githubusercontent.com"}
HEX = re.compile(r"[0-9a-f]{64}")
ASSETS = {
    "0.16.8": (43797232, None, 67695812, None),
    "0.17.4": (74693448, "a7258bf50c892c4669712b2aacdfcd5e303245bcf36cb458a296039a664594f5",
               67362472, "035f99f3f2f635fe2ea01ec133f550d7f7ea47409547a9013cc6750aa765eb37"),
    "1.0.1": (70650944, "ca9bc0ff66fafca1dac9d592a36d953cf16d096a9d09b1c0357f021cf9f6a7eb",
              65514348, "960fd8d8690ce130b141736e494a7bae7da1f96956f8da405de66429670b62e9"),
}


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def names(version):
    if version not in ASSETS:
        raise ValueError("Unsupported Linux SDK version: " + version)
    target = "x86_64-zephyr-elf"
    prefix = "gnu_" if version == "1.0.1" else ""
    return ("zephyr-sdk-" + version + "_linux-x86_64_minimal.tar.xz",
            "toolchain_" + prefix + "linux-x86_64_" + target + ".tar.xz")


def official_url(url):
    parts = urlsplit(url)
    if (parts.scheme != "https" or parts.hostname not in CDN or parts.username is not None
            or parts.password is not None or parts.port not in (None, 443) or parts.fragment):
        raise ValueError("Unapproved SDK download origin")


class Redirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        official_url(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch(path, url, size, checksum=None):
    """Exclusive cache publication; checksum manifests use official HTTPS."""
    if not url.startswith(BASE):
        raise ValueError("SDK must come from the exact upstream release")
    official_url(url)
    if os.path.lexists(path):
        info = path.lstat()
        if (not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or info.st_size != size
                or (checksum is not None and digest(path) != checksum)):
            raise ValueError("Existing SDK cache entry differs; preserved: " + str(path))
        return
    opener = build_opener(ProxyHandler({}), Redirect())
    with tempfile.TemporaryDirectory(prefix=".sdk-download-", dir=path.parent) as tmp:
        partial = Path(tmp) / "download"
        sha = hashlib.sha256()
        count = 0
        deadline = time.monotonic() + 900
        with opener.open(Request(url, headers={"User-Agent": "Zephyr-Workbench",
                                                 "Accept-Encoding": "identity"}), timeout=30) as response, partial.open("xb") as stream:
            official_url(response.geturl())
            while block := response.read(262144):
                count += len(block)
                if count > size or time.monotonic() > deadline:
                    raise ValueError("SDK download exceeded exact size/deadline")
                stream.write(block)
                sha.update(block)
            stream.flush()
            os.fsync(stream.fileno())
        if count != size or (checksum is not None and sha.hexdigest() != checksum):
            raise ValueError("SDK archive identity differs")
        os.link(partial, path)
        partial.unlink()


def records(version, cache):
    from sdk_compatibility import manifest_hashes
    files = names(version)
    size1, sha1, size2, sha2 = ASSETS[version]
    proof = "official-release-api"
    manifest_digest = None
    if sha1 is None:
        manifest = cache / "sha256.sum"
        fetch(manifest, BASE + "v" + version + "/sha256.sum", 15373)
        data = manifest.read_bytes()
        hashes = manifest_hashes(data, files)
        sha1, sha2 = (hashes[name] for name in files)
        proof = "official-release-manifest"
        manifest_digest = hashlib.sha256(data).hexdigest()
    result = []
    for file, size, sha in zip(files, (size1, size2), (sha1, sha2)):
        item = {"file": file, "size": size, "sha256": sha,
                "url": BASE + "v" + version + "/" + file, "checksum_source": proof,
                "redistribution": "not-authorized-by-this-record"}
        if manifest_digest:
            item["manifest_sha256"] = manifest_digest
        result.append(item)
    return result


def member_path(name):
    path = PurePosixPath(name)
    if (not path.parts or path.is_absolute() or ".." in path.parts
            or path.as_posix() != name.rstrip("/") or "\\" in name
            or any(ord(char) < 32 for char in name)):
        raise ValueError("Unsafe Linux SDK member: " + name)
    return path


def extract(archive, destination, expected_root):
    """Bounded tar extraction into a new private directory.

    Internal relative symbolic links are preserved. Archive hard links
    to regular members are materialized as separate file copies.
    No external path or symlink-parent writes, devices or FIFOs.
    """
    destination.mkdir(exist_ok=False)
    entries, links, hardlinks, total = {}, {}, {}, 0
    with tarfile.open(archive, "r:xz") as source:
        for item in source:
            path = member_path(item.name)
            if (path.parts[0] != expected_root or path in entries
                    or len(entries) >= 100000 or item.size < 0
                    or not (item.isdir() or item.isfile() or item.issym() or item.islnk())
                    or getattr(item, "sparse", None)):
                raise ValueError("Unexpected Linux SDK archive member: " + item.name)
            total += item.size
            if total > 8 * 1024**3:
                raise ValueError("Linux SDK archive expansion exceeds bound")
            entries[path] = item
            if item.islnk():
                hardlinks[path] = member_path(item.linkname)
            elif item.issym():
                if not item.linkname or PurePosixPath(item.linkname).is_absolute() or "\\" in item.linkname:
                    raise ValueError("External Linux SDK link")
                target = PurePosixPath(posixpath.normpath(posixpath.join(str(path.parent), item.linkname)))
                if not target.parts or target.parts[0] != expected_root:
                    raise ValueError("Escaping Linux SDK link")
                links[path] = target
        root = PurePosixPath(expected_root)
        if root in entries and not entries[root].isdir():
            raise ValueError("SDK archive root is not a directory")
        for path, target in hardlinks.items():
            if target not in entries or not entries[target].isfile():
                raise ValueError("Hard link does not identify a regular archive member")
            total += entries[target].size
            if total > 8 * 1024**3:
                raise ValueError("SDK hard-link copies exceed expansion bound")
        for path in entries:
            for parent in path.parents:
                if parent in entries and not entries[parent].isdir():
                    raise ValueError("Archive member has a non-directory parent")
        for link, target in links.items():
            seen = {link}
            while target in links:
                if target in seen:
                    raise ValueError("Cyclic Linux SDK link")
                seen.add(target)
                target = links[target]
            if target not in entries and not any(target in path.parents for path in entries):
                raise ValueError("Missing Linux SDK link target")
        # Extract links last. tarfile's data filter adds containment checks.
        for path, item in entries.items():
            if path not in links and path not in hardlinks:
                source.extract(item, destination, filter="data")
        for path, target in hardlinks.items():
            output = destination / path
            output.parent.mkdir(parents=True, exist_ok=True)
            with (destination / target).open("rb") as incoming, output.open("xb") as outgoing:
                shutil.copyfileobj(incoming, outgoing)
            output.chmod(stat.S_IMODE((destination / target).stat().st_mode))
        for path in links:
            source.extract(entries[path], destination, filter="data")
    root = (destination / expected_root).resolve(strict=True)
    if root.parent != destination.resolve() or not root.is_dir():
        raise ValueError("Unexpected extracted SDK root")
    for path in links:
        try:
            actual = (destination / path).resolve(strict=True)
        except (OSError, RuntimeError) as error:
            raise ValueError("Unresolvable extracted SDK link") from error
        if not actual.is_relative_to(root):
            raise ValueError("Extracted SDK link escapes its root")
    return root


def install(version, cache, work, artifacts):
    work.mkdir(exist_ok=False)
    expected = names(version)
    if [item["file"] for item in artifacts] != list(expected):
        raise ValueError("Wrong SDK archive pair")
    for item in artifacts:
        fetch(cache / item["file"], item["url"], item["size"], item["sha256"])
    sdk = extract(cache / expected[0], work / "minimal", "zephyr-sdk-" + version)
    target = "x86_64-zephyr-elf"
    toolchain = extract(cache / expected[1], work / "toolchain", target)
    parent = sdk / "gnu" if version == "1.0.1" else sdk
    parent.mkdir(exist_ok=True)
    if parent.is_symlink() or (parent != sdk and parent.resolve().parent != sdk.resolve()):
        raise ValueError("Unexpected SDK toolchain parent")
    if os.path.lexists(parent / target):
        raise ValueError("SDK toolchain destination already exists")
    toolchain.rename(parent / target)
    version_file = sdk / "sdk_version"
    if (not version_file.is_file() or not version_file.resolve().is_relative_to(sdk)
            or version_file.stat().st_size > 128
            or version_file.read_text(encoding="utf-8").strip() != version):
        raise ValueError("Extracted SDK version differs")
    compiler = parent / target / "bin/x86_64-zephyr-elf-gcc"
    if not compiler.is_file() or not compiler.resolve().is_relative_to(sdk.resolve()) or not os.access(compiler, os.X_OK):
        raise ValueError("Exact SDK compiler missing")
    return sdk, compiler
