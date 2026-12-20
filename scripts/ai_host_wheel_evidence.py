#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Offline, exact-wheel AI host dependency and licence evidence (no install)."""
import argparse
from email.parser import BytesParser
import hashlib
import json
from pathlib import Path, PurePosixPath
import platform
import re
import sys
import zipfile

from packaging.markers import default_environment
from packaging.requirements import Requirement
from packaging.specifiers import SpecifierSet
from packaging.tags import sys_tags
from packaging.utils import canonicalize_name, parse_wheel_filename
from packaging.version import Version

import ai_source_pins as pins
import linux_wheel_catalogue as wheels

MAX_TOTAL = 2 * 1024**3
MAX_ROWS = 256
MAX_INPUT = 2 * 1024**2
NATIVE = re.compile(r"(?:\.so(?:\.[0-9.]+)?|\.dll|\.dylib|\.pyd|\.a|\.lib|\.exe)$", re.I)


def read_input(path):
    info = wheels.life.plain(path)
    if not path.is_file() or not 0 < info.st_size <= MAX_INPUT:
        raise ValueError("Invalid host wheel request size")
    return json.loads(path.read_bytes())


def inspect(path, item):
    # The shared wheel reader verifies archive bounds, paths, exact bytes,
    # package identity and notice candidates; it never executes wheel code.
    report = wheels.inspect_wheel(path, item)
    notices = {n["path"]: n["sha256"] for n in report["notice_candidates"]}
    declared, missing, native = [], [], []
    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        metadata = next(n for n in names if n.endswith(".dist-info/METADATA"))
        raw = archive.read(metadata)
        if hashlib.sha256(raw).hexdigest() != report["metadata_sha256"]:
            raise ValueError("Wheel metadata changed during inspection")
        msg = BytesParser().parsebytes(raw)
        fields = report["license_file_fields"]
        if len(fields) > 256 or len(set(fields)) != len(fields):
            raise ValueError("Ambiguous or excessive declared licence fields")
        for field in fields:
            rel = PurePosixPath(field)
            if (not rel.parts or rel.is_absolute() or ".." in rel.parts
                    or rel.as_posix() != field or "\\" in field or ":" in field):
                raise ValueError("Unsafe declared licence path")
            name = metadata.rsplit("/", 1)[0] + "/licenses/" + field
            if name not in names or archive.getinfo(name).is_dir():
                missing.append(field)
                continue
            entry = archive.getinfo(name)
            if entry.file_size > wheels.MAX_NOTICE or len(declared) >= 256:
                raise ValueError("Declared licence evidence exceeds bound")
            digest = hashlib.sha256(archive.read(entry)).hexdigest()
            declared.append({"path": name, "sha256": digest})
            notices[name] = digest
        native = sorted(n for n in names if NATIVE.search(n) and not n.endswith("/"))
        if len(native) > 10000:
            raise ValueError("Native payload list exceeds bound")
        requires_python = msg.get_all("Requires-Python", [])
        if len(requires_python) > 1:
            raise ValueError("Ambiguous Requires-Python")
        extras = sorted({canonicalize_name(e) for e in msg.get_all("Provides-Extra", [])})
        if len(extras) > 128 or len(report["requires_dist"]) > 512:
            raise ValueError("Host dependency metadata exceeds review bound")
        if any(len(text) > 4096 for text in report["requires_dist"]):
            raise ValueError("Host requirement exceeds review bound")
    with path.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != item["sha256"]:
            raise ValueError("Wheel changed during inspection")
    flags = []
    if not notices:
        flags.append("no-notice-candidate")
    if missing:
        flags.append("declared-licence-file-missing")
    if not report["license_expression"]:
        flags.append("no-declared-spdx-expression")
    if native:
        flags.append("native-payload-review-required")
    return {"artifact": item, "metadata_sha256": report["metadata_sha256"],
            "requires_dist": report["requires_dist"], "requires_python": requires_python[0] if requires_python else None,
            "provides_extra": extras, "declared_license_expression": report["license_expression"],
            "declared_license": report["license"], "declared_license_files": declared,
            "missing_license_files": sorted(missing),
            "notices": [{"path": n, "sha256": h} for n, h in sorted(notices.items())],
            "native_payload_candidates": native, "review_flags": flags, "review": "pending"}


def graph(roots, rows, environment):
    by_name = {row["artifact"]["name"]: row for row in rows}
    if len(by_name) != len(rows):
        raise ValueError("Provide exactly one wheel per distribution")
    selected, issues, edges = {}, set(), set()

    def follow(req, parent):
        name = canonicalize_name(req.name)
        if req.url:
            issues.add((parent, name, "direct-reference-unresolved"))
            return False
        row = by_name.get(name)
        if not row:
            issues.add((parent, name, "missing-wheel"))
            return False
        if (not req.specifier.contains(row["artifact"]["version"], prereleases=True)
                or (parent == "@root" and Version(row["artifact"]["version"])
                    != Version(next(iter(req.specifier)).version))):
            issues.add((parent, name, "version-mismatch"))
            return False
        edges.add((parent, name, str(req.specifier), ",".join(sorted(req.extras))))
        wanted = {canonicalize_name(e) for e in req.extras}
        before = selected.get(name)
        if before is None or not wanted.issubset(before):
            selected[name] = (before or set()) | wanted
            return True
        return False

    for text in roots:
        req = Requirement(text)
        specifiers = list(req.specifier)
        if (req.url or req.marker or len(specifiers) != 1
                or specifiers[0].operator != "==" or "*" in specifiers[0].version):
            raise ValueError("Root requests must use exact name[extras]==version")
        follow(req, "@root")
    # Extras may be activated through several dependency paths; revisit until
    # no package or extra is added, including cyclic dependency graphs.
    for _ in range(4096):
        changed = False
        for name, extras in list(selected.items()):
            row = by_name[name]
            if row["requires_python"] and not SpecifierSet(row["requires_python"]).contains(
                    environment["python_full_version"], prereleases=True):
                issues.add((name, name, "requires-python-mismatch"))
            for extra in extras - set(row["provides_extra"]):
                issues.add((name, extra, "unknown-extra"))
            for text in row["requires_dist"]:
                req = Requirement(text)
                if req.marker is None or any(req.marker.evaluate(dict(environment, extra=e))
                                             for e in {""} | extras):
                    changed |= follow(req, name)
        if not changed:
            break
    else:
        raise ValueError("Host dependency graph exceeds convergence bound")
    return {"selected": [{"name": n, "extras": sorted(e)} for n, e in sorted(selected.items())],
            "edges": [{"from": a, "to": b, "specifier": c, "extras": d.split(",") if d else []}
                      for a, b, c, d in sorted(edges)],
            "unresolved": [{"from": a, "name": b, "reason": c} for a, b, c in sorted(issues)],
            "unused_wheels": sorted(set(by_name) - set(selected)),
            "declared_metadata_closure": not issues}


def collect(request, wheel_dir, tags, environment):
    release = request.get("release")
    if request.get("schema") != 1 or release not in pins.RELEASES:
        raise ValueError("Select an exact supported Zephyr release")
    roots, items = request["roots"], request["wheels"]
    if (not isinstance(roots, list) or not 1 <= len(roots) <= 32
            or any(not isinstance(r, str) or len(r) > 512 for r in roots)
            or not isinstance(items, list) or not 1 <= len(items) <= MAX_ROWS):
        raise ValueError("Invalid exact host wheel request")
    rows, seen, total = [], set(), 0
    for item in items:
        filename = item["file"]
        if not re.fullmatch(r"[A-Za-z0-9_.+-]+\.whl", filename):
            raise ValueError("Unsafe wheel filename")
        name, version, _, wheel_tags = parse_wheel_filename(filename)
        if (item["name"] != name or Version(item["version"]) != version
                or name in seen or not wheel_tags.intersection(tags)
                or not wheels.HEX.fullmatch(item["sha256"])
                or type(item["size"]) is not int or not 0 < item["size"] <= wheels.MAX_WHEEL):
            raise ValueError("Duplicate, incompatible or invalid exact wheel identity")
        total += item["size"]
        if total > MAX_TOTAL:
            raise ValueError("Host wheel inventory exceeds total size bound")
        seen.add(name)
        # Copy only evidence fields; a declared origin is not verified provenance.
        exact = {k: item[k] for k in ("name", "version", "file", "size", "sha256")}
        row = inspect(wheel_dir / filename, exact)
        rows.append(row)
    result = graph(roots, rows, environment)
    return {"schema": 1, "kind": "ai-host-wheel-evidence", "status": "REVIEW_REQUIRED",
            "release": release, "sdk_candidate": pins.RELEASES[release],
            "marker_environment": environment, "rows": sorted(rows, key=lambda r: r["artifact"]["name"]),
            "roots": roots, "dependency_graph": result, "provenance_verified": False,
            "host_dependencies_qualified": False, "licence_approved": False,
            "runtime_qualified": False, "firmware_built": False, "hardware_tested": False}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--request", required=True, type=Path)
    parser.add_argument("--wheel-dir", required=True, type=Path)
    args = parser.parse_args(argv)
    if sys.platform not in ("win32", "linux") or platform.machine().lower() not in ("x86_64", "amd64"):
        raise ValueError("Run on the intended Windows/Linux x86-64 AI host interpreter")
    return collect(read_input(args.request), wheels.life.existing_directory(args.wheel_dir),
                   set(sys_tags()), default_environment())


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True, indent=2))
    except (ValueError, OSError, KeyError, TypeError, zipfile.BadZipFile) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
