# SPDX-License-Identifier: Apache-2.0
"""Inspect the exact pinned Python archives; never install, extract or execute them.

The retained JSON contains original notice bytes and metadata, not a legal
conclusion or a notice bundle to ship with Workbench.
"""
import argparse
import base64
from email.parser import BytesParser
from email.policy import compat32
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import re
import tarfile
import urllib.request
import zipfile

try:
    from .security_lock_inventory import LOCKS, TOOLS, inventory
except ImportError:
    from security_lock_inventory import LOCKS, TOOLS, inventory

MAX_ARCHIVE = 128 * 1024 * 1024
MAX_EXPANDED = 512 * 1024 * 1024
MAX_MEMBER = 4 * 1024 * 1024
MAX_MEMBERS = 50000
MAX_NOTICE_TOTAL = 64 * 1024 * 1024


def digest(data):
    return hashlib.sha256(data).hexdigest()


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError("Unexpected archive download redirect")


def download(row):
    size = row["size"]
    if not isinstance(size, int) or not 0 < size <= MAX_ARCHIVE:
        raise ValueError("Invalid archive size")
    request = urllib.request.Request(row["url"], headers={"User-Agent": "ZEW licence evidence"})
    opener = urllib.request.build_opener(NoRedirect())
    with opener.open(request, timeout=60) as response:
        data = response.read(size + 1)
    if len(data) != size or digest(data) != row["sha256"]:
        raise ValueError("Archive differs from exact pinned size or digest")
    return data


def safe_name(name):
    path = PurePosixPath(name)
    return bool(path.parts) and not path.is_absolute() and "\\" not in name and ":" not in name and ".." not in path.parts


def is_notice(name):
    p = PurePosixPath(name.lower())
    return (any(x in ("license", "licence", "licenses", "licences") for x in p.parts[:-1])
            or p.name.startswith(("license", "licence", "copying", "notice", "copyright", "authors", "unlicense"))
            or p.name.endswith((".license", ".licence")))


def is_metadata(name):
    p = PurePosixPath(name)
    return p.name == "PKG-INFO" or (p.name == "METADATA" and p.parent.name.endswith(".dist-info"))


def inspect(row, data):
    if len(data) != row["size"] or digest(data) != row["sha256"]:
        raise ValueError("Unverified pinned archive")
    pins = {r["path"]: r["sha256"] for r in row.get("license_files", [])}
    seen, notices, metadata = set(), [], []
    expanded = 0
    total_notice = 0

    def visit(name, size, reader):
        nonlocal expanded, total_notice
        if not safe_name(name) or name in seen or len(seen) >= MAX_MEMBERS:
            raise ValueError("Unsafe/duplicate archive path or count")
        seen.add(name)
        expanded += size
        if size < 0 or expanded > MAX_EXPANDED:
            raise ValueError("Expanded archive exceeds bound")
        if not (name in pins or is_notice(name) or is_metadata(name)):
            return
        if size > MAX_MEMBER:
            raise ValueError("Notice/metadata exceeds bound")
        with reader() as stream:
            raw = stream.read(size + 1)
        if len(raw) != size:
            raise ValueError("Archive member size mismatch")
        if is_metadata(name):
            message = BytesParser(policy=compat32).parsebytes(raw, headersonly=True)
            metadata.append({"path": name, "name": message.get("Name"),
                             "version": message.get("Version"),
                             "license_expression": message.get("License-Expression"),
                             "license_field": message.get("License"),
                             "license_files": message.get_all("License-File", []),
                             "license_classifiers": [s for s in message.get_all("Classifier", [])
                                                     if s.startswith("License ::")]})
        if name in pins or is_notice(name):
            total_notice += len(raw)
            if total_notice > MAX_NOTICE_TOTAL:
                raise ValueError("Notice bytes exceed bound")
            notices.append({"path": name, "sha256": digest(raw), "bytes": len(raw),
                            "content_base64": base64.b64encode(raw).decode("ascii")})

    if row["file"].endswith((".whl", ".zip")):
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            for member in archive.infolist():
                if member.is_dir():
                    continue
                if (member.external_attr >> 16) & 0o170000 == 0o120000:
                    raise ValueError("Linked archive member")
                visit(member.filename, member.file_size, lambda m=member: archive.open(m))
    elif row["file"].endswith(".tar.gz"):
        with tarfile.open(fileobj=io.BytesIO(data), mode="r|gz") as archive:
            for member in archive:
                if member.isdir():
                    continue
                if not member.isfile():
                    raise ValueError("Unsupported archive member")
                visit(member.name, member.size, lambda m=member: archive.extractfile(m))
    else:
        raise ValueError("Unsupported package format")

    by_path = {n["path"]: n for n in notices}
    comparisons = []
    for path, sha in sorted(pins.items()):
        actual = by_path.get(path)
        status = "not-observed" if actual is None else "digest-mismatch" if actual["sha256"] != sha else "match"
        comparisons.append({"path": path, "expected_sha256": sha, "status": status})
    return {"name": row["name"], "version": row["version"], "file": row["file"],
            "archive_sha256": row["sha256"], "declared_lock_licence": row.get("license"),
            "metadata": metadata, "notices": sorted(notices, key=lambda n: n["path"]),
            "pinned_notice_comparison": comparisons, "member_count": len(seen),
            "review": "notice-material-observed" if notices else "no-notice-file-observed",
            "limitations": "Notice filenames and metadata only; embedded/native code, source headers and transitive terms require review."}


def collect(output):
    archives = {}
    profiles = {}
    for name in LOCKS:
        lock = json.loads((TOOLS / name).read_text(encoding="utf-8"))
        inventory(lock)  # strict pinned PyPI URL/name/hash validation
        profiles[name] = []
        for row in lock["packages"]:
            sha = row["sha256"]
            key = (sha, row["file"])
            if key not in archives:
                data = download(row)
                archives[key] = inspect(row, data)
            else:
                # Identical archive can be referenced by several profiles, but
                # each lock's independent notice assertions must be represented.
                data = None
            report = archives[key]
            by_path = {n["path"]: n for n in report["notices"]}
            pins = [{"path": r["path"], "expected_sha256": r["sha256"],
                     "status": ("not-observed" if r["path"] not in by_path else
                                "match" if by_path[r["path"]]["sha256"] == r["sha256"] else "digest-mismatch")}
                    for r in row.get("license_files", [])]
            profiles[name].append({"name": row["name"], "version": row["version"],
                                   "file": row["file"], "sha256": sha,
                                   "declared_lock_licence": row.get("license"),
                                   "pinned_notice_comparison": pins})
    report = {"schema": 1, "profiles": profiles, "archives": list(archives.values()),
              "scope": "Upstream archive notice bytes; external build tools not shipped",
              "redistribution_approved": False}
    with output.open("x", encoding="utf-8") as stream:
        json.dump(report, stream, indent=2)
        stream.write("\n")
    print("Inspected", len(archives), "unique pinned archives; review notices and metadata.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    collect(parser.parse_args().output)
