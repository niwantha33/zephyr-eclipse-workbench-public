#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Linux offline reversible uninstall/repair preparation and same-path restore.

Independent trusted Python, an explicit reviewed reference inventory and
stopped IDE/build processes are required. Never purge or overwrite a root.
Repair is quarantine followed by a fresh normal install; retained roots
remain restorable only when their original path is absent.
"""
import argparse
import ctypes
import errno
import json
import os
from pathlib import Path
import re
import stat
import sys
import tempfile

from linux_inventory import inventory, life

PREFIX = ".zew-linux-quarantine-"
MARKER = re.compile(r"source-only-linux-x64-v1:(v(?:0|[1-9]\d*)\.\d+\.\d+)\n")
UUID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")


def require_linux():
    if sys.platform != "linux":
        raise ValueError("Linux maintenance requires a native Linux host")


def ownership(root, original):
    marker = root / ".zew-managed"
    info = life.plain(marker)
    if not stat.S_ISREG(info.st_mode) or info.st_size > 128:
        raise ValueError("Invalid Linux marker")
    match = MARKER.fullmatch(marker.read_text(encoding="ascii"))
    owner = life.read_json(root / ".zew-root-owner.json")
    request = life.read_json(root / "install-request.json")
    if (not match or owner.get("schema") != 1 or owner.get("kind") != "linux-root-reservation"
            or owner.get("root") != str(original) or owner.get("release") != match.group(1)
            or not UUID.fullmatch(str(owner.get("reservation", "")))
            or owner.get("request_sha256") != life.fingerprint(request)
            or request.get("root") != str(original) or request.get("release") != match.group(1)
            or request.get("host_required") != "linux-x86_64"
            or request.get("status") != "PLAN_ONLY"):
        raise ValueError("Linux root ownership differs; preserve for manual review")
    return owner


def plan(root, references):
    require_linux()
    root = life.existing_directory(root)
    if root.name.startswith(PREFIX) or os.path.ismount(root):
        raise ValueError("Select an active installation, not a mount or quarantine")
    owner = ownership(root, root)
    refs = life.references(root, references)
    return {"schema": 1, "kind": "linux-quarantine-plan", "root": str(root),
            "owner": owner, "references": refs, "inventory": inventory(root, managed=True),
            "scope": "explicit known references only; independent review and offline maintenance required"}


def approved(record, digest):
    if (not isinstance(record, dict) or record.get("schema") != 1
            or record.get("kind") != "linux-quarantine-plan"
            or not isinstance(digest, str) or not life.HEX.fullmatch(digest)
            or life.fingerprint(record) != digest):
        raise ValueError("Exact reviewed Linux maintenance plan required")


def rename_exclusive(source, target):
    """Linux atomic no-replace rename, including concurrent empty directories.

    Do not fall back to POSIX rename, which can replace an empty directory.
    Unsupported libc/filesystems fail closed.
    """
    require_linux()
    libc = ctypes.CDLL(None, use_errno=True)
    rename = getattr(libc, "renameat2", None)
    if rename is None:
        raise ValueError("Atomic no-replace rename unavailable on this host")
    rename.argtypes = [ctypes.c_int, ctypes.c_char_p, ctypes.c_int, ctypes.c_char_p, ctypes.c_uint]
    rename.restype = ctypes.c_int
    if rename(-100, os.fsencode(source), -100, os.fsencode(target), 1) != 0:
        code = ctypes.get_errno()
        if code == errno.EEXIST:
            raise ValueError("Destination already exists; never overwrite")
        raise OSError(code, os.strerror(code), str(source), None, str(target))


def quarantine(record, digest, offline=False):
    approved(record, digest)
    if offline is not True:
        raise ValueError("Explicit offline maintenance confirmation required")
    root = life.existing_directory(Path(record["root"]))
    life.outside(root)
    if Path(__file__).resolve().is_relative_to(root):
        raise ValueError("Run maintenance helper from outside the selected installation")
    with life.lifecycle_lock(root):
        if plan(root, Path(record["references"]["path"])) != record:
            raise ValueError("Installation or references changed; review again")
        folder = Path(tempfile.mkdtemp(prefix=PREFIX, dir=root.parent))
        receipt = folder / "receipt.json"
        life.write_once(receipt, record)
        rename_exclusive(root, folder / "installation")
        return receipt


def restore(receipt, digest, offline=False):
    if offline is not True:
        raise ValueError("Explicit offline maintenance confirmation required")
    require_linux()
    folder = life.existing_directory(receipt.parent)
    if receipt.name != "receipt.json" or not folder.name.startswith(PREFIX):
        raise ValueError("Select an exact Linux quarantine receipt")
    record = life.read_json(folder / "receipt.json")
    approved(record, digest)
    root = Path(record["root"])
    if (not root.is_absolute() or ".." in root.parts or root.parent != folder.parent
            or root == folder or root.name.startswith(PREFIX)):
        raise ValueError("Invalid original installation location")
    payload = life.existing_directory(folder / "installation")
    life.outside(payload)
    if Path(__file__).resolve().is_relative_to(payload):
        raise ValueError("Run maintenance helper from outside the quarantined installation")
    with life.lifecycle_lock(root):
        if os.path.lexists(root):
            raise ValueError("Original path already exists; never overwrite")
        if life.references(root, Path(record["references"]["path"])) != record["references"]:
            raise ValueError("Reference inventory changed; restore refused")
        if (ownership(payload, root) != record["owner"]
                or inventory(payload, managed=True) != record["inventory"]):
            raise ValueError("Quarantined installation changed; restore refused")
        rename_exclusive(payload, root)
    return root


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    review = sub.add_parser("plan")
    review.add_argument("--root", type=Path, required=True)
    review.add_argument("--references", type=Path, required=True)
    review.add_argument("--output", type=Path, required=True)
    for action in ("quarantine", "restore"):
        command = sub.add_parser(action)
        command.add_argument("--record", type=Path, required=True)
        command.add_argument("--confirm-plan", required=True)
        command.add_argument("--offline-maintenance", action="store_true")
    args = parser.parse_args(argv)
    if args.action == "plan":
        record = plan(args.root, args.references)
        if life.overlap(Path(record["root"]), args.output.resolve()):
            raise ValueError("Plan output must be outside installation")
        life.write_once(args.output, record)
        return {"status": "REVIEW_REQUIRED", "plan_sha256": life.fingerprint(record),
                "release": record["owner"]["release"], "bytes": record["inventory"]["bytes"]}
    if args.action == "quarantine":
        receipt = quarantine(life.read_json(args.record), args.confirm_plan, args.offline_maintenance)
        return {"status": "QUARANTINED", "receipt": str(receipt)}
    return {"status": "RESTORED",
            "root": str(restore(args.record, args.confirm_plan, args.offline_maintenance))}


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True))
    except (OSError, ValueError, KeyError, TypeError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
