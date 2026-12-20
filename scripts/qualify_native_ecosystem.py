# SPDX-License-Identifier: Apache-2.0
"""ECO-08A: compare captured native Ninja target inventories across releases/hosts."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys

from native_report_discovery import TARGETS, inspect, read_listing

MAX_MANIFEST = 65536
VERSION = re.compile(r"[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}")
SHA = re.compile(r"[a-f0-9]{64}")
SAFE_PART = re.compile(r"[A-Za-z0-9_-][A-Za-z0-9_.-]{0,127}")
HOSTS = ("windows", "linux")
IMAGES = ("single", "sysbuild-application")


def unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate JSON key")
        result[key] = value
    return result


def constant(_):
    raise ValueError("Nonfinite JSON")


def read_manifest(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError("Select a regular manifest")
    with path.open("rb") as stream:
        raw = stream.read(MAX_MANIFEST + 1)
    if len(raw) > MAX_MANIFEST:
        raise ValueError("Manifest too large")
    return json.loads(raw.decode("utf-8"), object_pairs_hook=unique,
                      parse_constant=constant), hashlib.sha256(raw).hexdigest()


def capture_path(root, name):
    if not isinstance(name, str) or not 1 <= len(name) <= 512:
        raise ValueError("Invalid capture path")
    parts = name.split("/")
    if not all(SAFE_PART.fullmatch(part) and not part.endswith(".") for part in parts):
        raise ValueError("Capture paths must be safe relative slash-separated names")
    path = root
    for part in parts:
        path = path / part
        if path.is_symlink() or (hasattr(path, "is_junction") and path.is_junction()):
            raise ValueError("Linked capture paths are unsupported")
    if not path.is_file() or not path.resolve(strict=True).is_relative_to(root):
        raise ValueError("Capture missing or outside manifest directory")
    return path


def qualify(manifest, root):
    if (not isinstance(manifest, dict)
            or set(manifest) != {"schema_version", "lts", "latest", "captures"}
            or type(manifest["schema_version"]) is not int
            or manifest["schema_version"] != 1):
        raise ValueError("Invalid matrix manifest")
    versions = [manifest["lts"], manifest["latest"]]
    if (any(not isinstance(v, str) or not VERSION.fullmatch(v) for v in versions)
            or tuple(map(int, versions[0].split("."))) >= tuple(map(int, versions[1].split(".")))):
        raise ValueError("Select two distinct ordered exact release versions")
    captures = manifest["captures"]
    if not isinstance(captures, list) or len(captures) > 8:
        raise ValueError("Expected up to eight matrix captures")
    root = root.resolve(strict=True)
    expected = [(host, version, image) for host in HOSTS
                for version in versions for image in IMAGES]
    observed, paths = {}, set()
    for row in captures:
        if (not isinstance(row, dict)
                or set(row) != {"host", "version", "image", "listing", "sha256"}):
            raise ValueError("Invalid capture record")
        key = (row["host"], row["version"], row["image"])
        if (not all(isinstance(value, str) for value in key)
                or key not in expected or key in observed):
            raise ValueError("Unknown or duplicate matrix cell")
        digest = row["sha256"]
        if not isinstance(digest, str) or not SHA.fullmatch(digest):
            raise ValueError("Expected captured listing SHA-256")
        path = capture_path(root, row["listing"])
        identity = path.stat()
        # File identity, where supplied by the host, also rejects hard-link reuse.
        file_id = (identity.st_dev, identity.st_ino) if identity.st_ino else str(path.resolve())
        if file_id in paths:
            raise ValueError("Each matrix cell needs a separate captured file")
        paths.add(file_id)
        raw = read_listing(path)
        if not raw.strip():
            raise ValueError("Empty target listing is not evidence")
        report = inspect(raw)
        if report["sha256"] != digest:
            raise ValueError("Captured listing SHA-256 mismatch")
        observed[key] = report

    rows = []
    for host, version, image in expected:
        report = observed.get((host, version, image))
        state = ("missing" if report is None else
                 "ambiguous" if any(t["state"] == "ambiguous" for t in report["targets"])
                 else "inventory-observed")
        rows.append({"host": host, "version": version, "image": image, "state": state,
                     "listing_sha256": None if report is None else report["sha256"],
                     "targets": [] if report is None else report["targets"]})
    differences = []
    for host in HOSTS:
        for image in IMAGES:
            old, new = (observed.get((host, version, image)) for version in versions)
            for target in TARGETS:
                def state(report):
                    if report is None:
                        return "unknown"
                    return next(t["state"] for t in report["targets"] if t["target"] == target)
                before, after = state(old), state(new)
                change = ("unknown" if before in ("unknown", "ambiguous")
                          or after in ("unknown", "ambiguous") else
                          "unchanged" if before == after else
                          "newly-listed" if after == "listed" else "no-longer-listed")
                differences.append({"host": host, "image": image, "target": target,
                                    "lts_state": before, "latest_state": after, "change": change})
    complete = all(row["state"] == "inventory-observed" for row in rows)
    return {"schema_version": 1, "kind": "native-ecosystem-inventory-matrix",
            "status": "inventory-complete" if complete else "inventory-incomplete",
            "observed_cells": len(observed), "required_cells": len(expected),
            "release_host_image_identity": "user-declared-not-attested",
            "native_execution": "not-qualified", "installed_ui": "not-qualified",
            "physical_hardware": "not-tested", "ecosystem_qualification": "open",
            "rows": rows, "differences": differences}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--matrix", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        manifest, digest = read_manifest(args.matrix)
        report = qualify(manifest, args.matrix.parent)
        report["manifest_sha256"] = digest
    except (OSError, ValueError, RecursionError):
        print('{"status":"error","message":"Invalid matrix or captured listing"}', file=sys.stderr)
        return 2
    print(json.dumps(report, sort_keys=True, indent=2))
    return 0 if report["status"] == "inventory-complete" else 1


if __name__ == "__main__":
    raise SystemExit(main())
