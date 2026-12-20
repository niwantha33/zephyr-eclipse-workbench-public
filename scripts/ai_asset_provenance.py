#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Offline AI asset identity and declared derivation evidence, not rights approval."""
import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import stat
import sys

import ai_source_pins as pins

sys.path.insert(0, str(pins.TOOLS))
import installation_lifecycle as life

MAX_ASSETS = 1024
MAX_FILE = 2 * 1024**3
MAX_TOTAL = 8 * 1024**3
MAX_REQUEST = 4 * 1024**2
KINDS = {"model", "dataset", "calibration", "model-card", "template",
         "generator", "generated-model", "generated-source", "firmware",
         "vendor-pack", "vendor-pdsc", "vendor-blob", "licence", "build-record"}
GENERATED = {"generated-model", "generated-source", "firmware"}
VENDOR = {"vendor-pack", "vendor-pdsc", "vendor-blob"}
SCOPES = {"local-review", "local-build", "proposed-distribution", "external-only"}
ID = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")
PART = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_. -]{0,254}")
RESERVED = re.compile(r"(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?", re.I)


def safe_path(root, value):
    if not isinstance(value, str) or len(value) > 1024:
        raise ValueError("Invalid asset path")
    path = PurePosixPath(value)
    if (not path.parts or path.is_absolute() or path.as_posix() != value
            or any(not PART.fullmatch(p) or p.endswith((" ", ".")) or RESERVED.fullmatch(p)
                   for p in path.parts)):
        raise ValueError("Unsafe asset path")
    current = root
    for part in path.parts[:-1]:
        current = current / part
        if not stat.S_ISDIR(life.plain(current).st_mode):
            raise ValueError("Asset parent must be a regular directory")
    return current / path.name


def shared_stamp(info, *, windows):
    """Compare fields with the same meaning for path and descriptor stats."""
    # CPython issue #157671: Windows path st_ctime can be creation time
    # while fstat st_ctime is metadata change time. Compare birthtime
    # across APIs, and retain ctime comparisons within each API.
    timestamp = info.st_birthtime_ns if windows else info.st_ctime_ns
    if not info.st_ino:
        raise ValueError("Asset file identity unavailable")
    return (info.st_dev, info.st_ino, stat.S_IFMT(info.st_mode), info.st_nlink,
            info.st_size, info.st_mtime_ns, timestamp)


def identity(root, value, limit):
    path = safe_path(root, value)
    before = life.plain(path)
    if not stat.S_ISREG(before.st_mode) or before.st_nlink != 1 or before.st_size > limit:
        raise ValueError("Asset must be a bounded regular non-hard-linked file")
    if not path.resolve(strict=True).is_relative_to(root):
        raise ValueError("Asset escapes evidence directory")
    h = hashlib.sha256()
    count = 0
    with path.open("rb") as stream:
        opened = os.fstat(stream.fileno())
        windows = os.name == "nt"
        def stamp(info):
            return shared_stamp(info, windows=windows)
        if stamp(opened) != stamp(before):
            raise ValueError("Asset changed before inspection")
        while block := stream.read(1024 * 1024):
            count += len(block)
            if count > before.st_size:
                raise ValueError("Asset grew during inspection")
            h.update(block)
        # Compare each API against its own baseline. Do not discard Windows
        # handle change-time checks simply because path ctime differs.
        after_open = os.fstat(stream.fileno())
        after_path = life.plain(safe_path(root, value))
        if (count != before.st_size
                or stamp(after_open) != stamp(opened)
                or after_open.st_ctime_ns != opened.st_ctime_ns
                or stamp(after_path) != stamp(before)
                or after_path.st_ctime_ns != before.st_ctime_ns):
            raise ValueError("Asset changed during inspection")
    return {"size": count, "sha256": h.hexdigest()}


def references(value):
    if (not isinstance(value, list) or len(value) > MAX_ASSETS
            or any(not isinstance(x, str) or not ID.fullmatch(x) for x in value)
            or len(set(value)) != len(value)):
        raise ValueError("Invalid or duplicate asset references")
    return sorted(value)


def note(value):
    if not isinstance(value, str) or not value.strip() or len(value) > 2048:
        raise ValueError("Provide a bounded nonempty provenance statement")
    return value


def collect(root, request):
    root = life.existing_directory(root)
    release = request.get("release")
    if request.get("schema") != 1 or release not in pins.RELEASES:
        raise ValueError("Select an exact supported release")
    assets = request["assets"]
    if not isinstance(assets, list) or not 1 <= len(assets) <= MAX_ASSETS:
        raise ValueError("Invalid asset inventory")
    rows, paths, total = {}, set(), 0
    for item in assets:
        name, kind, scope = item["id"], item["kind"], item["scope"]
        if (not isinstance(name, str) or not ID.fullmatch(name) or name in rows
                or kind not in KINDS or scope not in SCOPES):
            raise ValueError("Invalid or duplicate asset identity")
        path = item["path"]
        if not isinstance(path, str) or path.casefold() in paths:
            raise ValueError("Duplicate asset path")
        paths.add(path.casefold())
        if (type(item["size"]) is not int or not 0 <= item["size"] <= MAX_FILE
                or not isinstance(item["sha256"], str) or not pins.DIGEST.fullmatch(item["sha256"])):
            raise ValueError("Provide an exact asset size and SHA-256")
        total += item["size"]
        if total > MAX_TOTAL:
            raise ValueError("Asset inventory exceeds total byte limit")
        actual = identity(root, path, item["size"])
        if actual != {"size": item["size"], "sha256": item["sha256"]}:
            raise ValueError("Asset identity mismatch: " + name)
        parents = references(item.get("derived_from", []))
        notices = references(item.get("licence_evidence", []))
        metadata = references(item.get("supporting_evidence", []))
        flags = []
        if kind != "licence" and not notices:
            flags.append("licence-evidence-missing")
        if kind in GENERATED and not parents:
            flags.append("derivation-missing")
        if kind in ("dataset", "calibration"):
            flags.append("data-rights-and-privacy-review-required")
        if kind in VENDOR:
            if scope != "external-only":
                raise ValueError("Vendor pack and blob candidates must remain external-only")
            flags.append("vendor-terms-review-required")
        if kind == "firmware":
            flags.append("actual-link-inputs-not-verified")
        row = {"id": name, "kind": kind, "scope": scope, "path": path, **actual,
               "origin_statement": note(item["origin_statement"]),
               "derived_from": parents, "licence_evidence": notices,
               "supporting_evidence": metadata, "review_flags": flags, "review": "pending"}
        if kind in VENDOR:
            row["declared_vendor_version"] = note(item["vendor_version"])
        rows[name] = row
    for name, row in rows.items():
        parents, notices, metadata = (row[k] for k in
                                     ("derived_from", "licence_evidence", "supporting_evidence"))
        if name in parents + notices + metadata or any(x not in rows for x in parents + notices + metadata):
            raise ValueError("Unknown or self asset reference: " + name)
        if any(rows[x]["kind"] != "licence" for x in notices):
            raise ValueError("Licence evidence must reference a licence asset")
        if row["kind"] == "vendor-pack" and not any(rows[x]["kind"] == "vendor-pdsc" for x in metadata):
            row["review_flags"].append("pdsc-evidence-missing")
        if row["kind"] == "firmware" and not any(rows[x]["kind"] == "build-record" for x in metadata):
            row["review_flags"].append("build-record-missing")
        if row["kind"] == "model" and not any(rows[x]["kind"] == "model-card" for x in metadata):
            row["review_flags"].append("model-card-missing")
    # Topologically order the declared derivation graph. Never infer that
    # conversion, quantization or compilation clears parent obligations.
    pending = {name: set(row["derived_from"]) for name, row in rows.items()}
    ordered = []
    while pending:
        ready = sorted(name for name, parents in pending.items() if not parents)
        if not ready:
            raise ValueError("Cyclic asset derivation")
        ordered.extend(ready)
        for name in ready:
            del pending[name]
        for parents in pending.values():
            parents.difference_update(ready)
    # Repeat the bounded byte checks before reporting; require a quiescent
    # review directory, not an adversarial or concurrently modified filesystem.
    for row in rows.values():
        if identity(root, row["path"], row["size"]) != {"size": row["size"], "sha256": row["sha256"]}:
            raise ValueError("Asset changed during collection")
    return {"schema": 1, "kind": "ai-asset-provenance-evidence", "status": "REVIEW_REQUIRED",
            "release": release, "sdk_candidate": pins.RELEASES[release],
            "request_sha256": life.fingerprint(request), "assets": [rows[name] for name in ordered],
            "origin_verified": False, "derivation_verified": False, "licence_approved": False,
            "data_rights_verified": False, "linked_firmware_verified": False,
            "vendor_terms_accepted": False, "distribution_approved": False,
            "firmware_built": False, "hardware_tested": False}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--request", type=Path, required=True)
    args = parser.parse_args(argv)
    root = life.existing_directory(args.root)
    info = life.plain(args.request)
    if not stat.S_ISREG(info.st_mode) or not 0 < info.st_size <= MAX_REQUEST:
        raise ValueError("Invalid asset request")
    return collect(root, json.loads(args.request.read_bytes()))


if __name__ == "__main__":
    try:
        print(json.dumps(main(), indent=2, sort_keys=True))
    except (ValueError, OSError, KeyError, TypeError) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
