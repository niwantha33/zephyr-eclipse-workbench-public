#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Collect exact native-host wheel review evidence and promote reviewed rows.

No wheel code or source build is executed. Collection is opt-in network use;
promotion is offline and never treats discovery as licence approval.
"""
import argparse
from email.parser import BytesParser
import hashlib
import json
import os
import platform
from pathlib import Path, PurePosixPath
import re
import sys
import time
import stat
import zipfile
from urllib.parse import quote, urlsplit
from urllib.request import Request, build_opener, HTTPRedirectHandler, ProxyHandler

from packaging.tags import sys_tags, cpython_tags, compatible_tags
from packaging.utils import canonicalize_name, parse_wheel_filename
from packaging.version import Version

TOOLS = Path(__file__).resolve().parents[1] / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import installation_lifecycle as life

MAX_METADATA = 4 * 1024**2
MAX_WHEEL = 512 * 1024**2
MAX_NOTICE = 2 * 1024**2
HEX = re.compile(r"[0-9a-f]{64}")
NOTICE = re.compile(r"(?:licen[cs]e|copying|notice|copyright|exceptions)", re.I)


def origin(url, host):
    value = urlsplit(url)
    if (value.scheme != "https" or value.hostname != host or value.username is not None
            or value.password is not None or value.port not in (None, 443)
            or value.query or value.fragment):
        raise ValueError("Unexpected PyPI origin")
    return value


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError("Unexpected redirect during exact wheel review")


def open_exact(url, host):
    origin(url, host)
    response = build_opener(ProxyHandler({}), NoRedirect()).open(
        Request(url, headers={"User-Agent": "Zephyr-Workbench-wheel-review",
                              "Accept-Encoding": "identity"}), timeout=30)
    try:
        origin(response.geturl(), host)
        return response
    except Exception:
        response.close()
        raise


def candidates(data, name, version, tags, *, include_universal=False):
    if (canonicalize_name(data["info"]["name"]) != canonicalize_name(name)
            or Version(data["info"]["version"]) != Version(version)):
        raise ValueError("PyPI release identity differs")
    compatible = []
    for row in data["urls"]:
        filename = row["filename"]
        if row.get("yanked") or row.get("packagetype") != "bdist_wheel":
            continue
        if not re.fullmatch(r"[A-Za-z0-9_.+-]+\.whl", filename):
            raise ValueError("Invalid wheel filename")
        distribution, wheel_version, _, wheel_tags = parse_wheel_filename(filename)
        if distribution != canonicalize_name(name) or wheel_version != Version(version):
            raise ValueError("Unexpected wheel identity")
        if not wheel_tags.intersection(tags) or (not include_universal and all(tag.platform == "any" for tag in wheel_tags)):
            continue
        url = origin(row["url"], "files.pythonhosted.org")
        sha = row["digests"]["sha256"]
        if (url.path.rsplit("/", 1)[-1] != filename or not HEX.fullmatch(sha)
                or type(row["size"]) is not int or not 0 < row["size"] <= MAX_WHEEL):
            raise ValueError("Invalid wheel artifact record")
        compatible.append({"name": canonicalize_name(name), "version": version,
                           "file": filename, "url": row["url"], "size": row["size"], "sha256": sha})
    if len({item["file"].casefold() for item in compatible}) != len(compatible):
        raise ValueError("Duplicate wheel record")
    return sorted(compatible, key=lambda item: item["file"])


def inspect_wheel(path, item):
    """Read bounded metadata and notice candidates, without executing the wheel."""
    info = life.plain(path)
    if (not stat.S_ISREG(info.st_mode) or info.st_size != item["size"] or info.st_nlink != 1):
        raise ValueError("Wheel size or ownership differs")
    with path.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != item["sha256"]:
            raise ValueError("Wheel hash differs from PyPI")
    with zipfile.ZipFile(path) as archive:
        entries = archive.infolist()
        if len(entries) > 50000 or sum(e.file_size for e in entries) > 2 * 1024**3:
            raise ValueError("Wheel expansion exceeds review bound")
        seen = set()
        metadata = []
        notices = []
        total_notice_bytes = 0
        for entry in entries:
            name = entry.filename
            posix = PurePosixPath(name)
            if (not posix.parts or posix.is_absolute() or ".." in posix.parts
                    or posix.as_posix() != name.rstrip("/") or "\\" in name
                    or ":" in name or any(ord(c) < 32 for c in name)
                    or name.rstrip("/").casefold() in seen
                    or (entry.external_attr >> 16) & 0o170000 == 0o120000):
                raise ValueError("Unsafe or duplicate wheel member: " + name)
            seen.add(name.rstrip("/").casefold())
            if entry.is_dir():
                continue
            if name.endswith(".dist-info/METADATA"):
                metadata.append(entry)
            if NOTICE.search(posix.name):
                if entry.file_size > MAX_NOTICE or len(notices) >= 256:
                    raise ValueError("Wheel notice exceeds review bound")
                total_notice_bytes += entry.file_size
                if total_notice_bytes > 16 * 1024**2:
                    raise ValueError("Total notice bytes exceed review bound")
                raw = archive.read(entry)
                notices.append({"path": name, "sha256": hashlib.sha256(raw).hexdigest(),
                                "text": raw.decode("utf-8", errors="replace")})
        if len(metadata) != 1 or metadata[0].file_size > MAX_METADATA:
            raise ValueError("Invalid wheel METADATA")
        raw = archive.read(metadata[0])
        message = BytesParser().parsebytes(raw)
        if (len(message.get_all("Name", [])) != 1 or len(message.get_all("Version", [])) != 1
                or canonicalize_name(message["Name"]) != item["name"]
                or Version(message["Version"]) != Version(item["version"])):
            raise ValueError("Wheel METADATA differs from exact release")
        return {"artifact": item, "metadata_sha256": hashlib.sha256(raw).hexdigest(),
                "license_expression": message.get("License-Expression"),
                "license": message.get("License"),
                "license_file_fields": message.get_all("License-File", []),
                "requires_dist": message.get_all("Requires-Dist", []),
                "notice_candidates": sorted(notices, key=lambda row: row["path"]),
                "review": "pending"}


def host_kind(host):
    if host not in ("linux-x86_64", "windows-x86_64"):
        raise ValueError("Unsupported wheel review host")
    return "linux-wheel-review-evidence" if host == "linux-x86_64" else "windows-wheel-review-evidence"


def windows_tags():
    return set(cpython_tags(python_version=(3, 13), platforms=["win_amd64"])) | set(
        compatible_tags(python_version=(3, 13), interpreter="cp313", platforms=["win_amd64"]))


def collect(output, specs, *, host="linux-x86_64"):
    kind = host_kind(host)
    machine = platform.machine().lower()
    if host == "linux-x86_64":
        if not sys.platform.startswith("linux") or machine not in ("x86_64", "amd64"):
            raise ValueError("Collect on the intended Linux x86-64 interpreter")
    elif sys.platform != "win32" or machine not in ("x86_64", "amd64") or sys.version_info[:2] != (3, 13):
        raise ValueError("Collect on native Windows x64 CPython 3.13")
    if not output.is_absolute() or os.path.lexists(output):
        raise ValueError("Choose a fresh absolute evidence directory")
    life.existing_directory(output.parent)
    if not 1 <= len(specs) <= 64:
        raise ValueError("Invalid exact package list")
    requests = []
    for spec in specs:
        name, separator, version = spec.partition("==")
        if (not separator or not re.fullmatch(r"[A-Za-z0-9_.-]+", name)
                or not re.fullmatch(r"[A-Za-z0-9_.+-]+", version)):
            raise ValueError("Use exact name==version package specifications")
        Version(version)
        requests.append((canonicalize_name(name), version))
    if len(set(requests)) != len(requests):
        raise ValueError("Duplicate package request")
    output.mkdir(exist_ok=False)
    cache = output / "wheels"
    cache.mkdir()
    rows, missing = [], []
    total_bytes = 0
    tags = set(sys_tags())
    for name, version in requests:
        url = "https://pypi.org/pypi/" + quote(name) + "/" + quote(version) + "/json"
        with open_exact(url, "pypi.org") as response:
            raw = response.read(MAX_METADATA + 1)
        if len(raw) > MAX_METADATA:
            raise ValueError("PyPI response exceeds metadata limit")
        items = candidates(json.loads(raw), name, version, tags,
                           include_universal=host == "windows-x86_64")
        if not items:
            missing.append(name + "==" + version)
        for item in items:
            total_bytes += item["size"]
            if total_bytes > 2 * 1024**3 or len(rows) >= 480:
                raise ValueError("Wheel review collection exceeds limit")
            target = cache / item["file"]
            sha = hashlib.sha256()
            count = 0
            deadline = time.monotonic() + 600
            with open_exact(item["url"], "files.pythonhosted.org") as response, target.open("xb") as stream:
                while block := response.read(262144):
                    count += len(block)
                    if count > item["size"] or time.monotonic() > deadline:
                        raise ValueError("Wheel download exceeded exact size")
                    sha.update(block)
                    stream.write(block)
            if count != item["size"] or sha.hexdigest() != item["sha256"]:
                raise ValueError("Wheel download differs from PyPI record")
            rows.append(inspect_wheel(target, item))
    report = {"schema": 1, "kind": kind, "host": host,
              "python": ".".join(map(str, sys.version_info[:3])), "rows": rows,
              "missing": missing, "status": "REVIEW_REQUIRED"}
    life.write_once(output / "evidence.json", report)
    # Deliberately non-approving template; the reviewer chooses exact hashes
    # and applicable notice paths after reading evidence and upstream terms.
    life.write_once(output / "decisions-DRAFT.json", {
        "schema": 1, "evidence_sha256": life.fingerprint(report),
        "reviewer": "", "approvals": [],
        "candidates": [{"file": row["artifact"]["file"], "sha256": row["artifact"]["sha256"],
                        "license_paths": [notice["path"] for notice in row["notice_candidates"]]}
                       for row in rows]})
    return report


def promote(evidence, decisions, output, *, host="linux-x86_64"):
    """Require per-artifact explicit review, bound to exact evidence bytes."""
    report = life.read_json(evidence)
    decision = life.read_json(decisions)
    if (report.get("schema") != 1 or report.get("kind") != host_kind(host)
            or report.get("host") != host or report.get("status") != "REVIEW_REQUIRED"
            or decision.get("schema") != 1 or decision.get("evidence_sha256") != life.fingerprint(report)
            or not isinstance(decision.get("reviewer"), str) or not decision["reviewer"].strip()
            or not isinstance(decision.get("approvals"), list)):
        raise ValueError("Review decisions must identify exact evidence")
    by_hash = {row["artifact"]["sha256"]: row for row in report["rows"]}
    if len(by_hash) != len(report["rows"]):
        raise ValueError("Ambiguous evidence")
    approved = []
    seen = set()
    import release_profile_lock as profiles
    for approval in decision["approvals"]:
        sha = approval["sha256"]
        if sha not in by_hash or sha in seen or approval.get("review") != "approved-build-use" or approval.get("mandatory_fees") is not False:
            raise ValueError("Missing or duplicate explicit build-use decision")
        if not isinstance(approval.get("rationale"), str) or not approval["rationale"].strip():
            raise ValueError("Record independent licence review rationale")
        seen.add(sha)
        row = by_hash[sha]
        item = row["artifact"]
        filename = item["file"]
        if not re.fullmatch(r"[A-Za-z0-9_.+-]+\.whl", filename):
            raise ValueError("Unsafe evidence filename")
        distribution, version, _, tags = parse_wheel_filename(filename)
        url = origin(item["url"], "files.pythonhosted.org")
        if (distribution != item["name"] or version != Version(item["version"])
                or (host == "linux-x86_64" and all(tag.platform == "any" for tag in tags))
                or (host == "windows-x86_64" and not tags.intersection(windows_tags()))
                or url.path.rsplit("/", 1)[-1] != filename
                or type(item.get("size")) is not int or not 0 < item["size"] <= MAX_WHEEL
                or not HEX.fullmatch(item["sha256"])):
            raise ValueError("Invalid reviewed wheel identity")
        cache = life.existing_directory(evidence.parent / "wheels")
        actual = inspect_wheel(cache / filename, item)
        if actual != row:
            raise ValueError("Wheel review evidence changed")
        notices = {n["path"]: n["sha256"] for n in row["notice_candidates"]}
        paths = approval["license_paths"]
        if not isinstance(paths, list) or not paths or len(set(paths)) != len(paths) or any(p not in notices for p in paths):
            raise ValueError("Select reviewed licence notice paths")
        record = {**item, "review": "approved-build-use", "mandatory_fees": False,
                  "license_files": [{"path": p, "sha256": notices[p]} for p in sorted(paths)]}
        profiles.reviewed_artifact(record, "license_files")
        approved.append(record)
    if not approved:
        raise ValueError("No independently approved wheels")
    catalogue = {"schema": 1, "host": host, "packages": approved,
                 "review_evidence_sha256": life.fingerprint(report),
                 "review_decisions_sha256": life.fingerprint(decision)}
    life.write_once(output, catalogue)
    return catalogue


def pinned_native_requests():
    """Seed review with exact versions already present in the Windows lock."""
    records = life.read_json(TOOLS / "setup-lock.json")["packages"]
    result = []
    for item in records:
        if item["file"].endswith(".whl"):
            _, _, _, tags = parse_wheel_filename(item["file"])
            if not any(tag.platform == "any" for tag in tags):
                result.append(item["name"] + "==" + item["version"])
    return sorted(set(result))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    gather = sub.add_parser("collect")
    gather.add_argument("--host", choices=("linux-x86_64", "windows-x86_64"), default="linux-x86_64")
    gather.add_argument("--output", type=Path, required=True)
    gather.add_argument("--package", action="append", default=[])
    gather.add_argument("--from-lock", action="store_true", help="Include exact versions of native wheels in the existing lock")
    accept = sub.add_parser("promote")
    accept.add_argument("--host", choices=("linux-x86_64", "windows-x86_64"), default="linux-x86_64")
    accept.add_argument("--evidence", type=Path, required=True)
    accept.add_argument("--decisions", type=Path, required=True)
    accept.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.action == "collect":
        specs = (pinned_native_requests() if args.from_lock else []) + args.package
        result = collect(args.output, sorted(set(specs)), host=args.host)
        print(json.dumps({"status": result["status"], "rows": len(result["rows"]),
                          "missing": result["missing"], "evidence_sha256": life.fingerprint(result)}))
    else:
        result = promote(args.evidence, args.decisions, args.output, host=args.host)
        print(json.dumps({"status": "CATALOGUE_WRITTEN", "packages": len(result["packages"])}))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
