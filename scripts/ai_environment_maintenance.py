#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Offline reviewed whole-root AI quarantine and same-path restore; never purge."""
import argparse
import json
import os
from pathlib import Path
import re
import stat
import sys
import tempfile

import ai_source_pins as pins

sys.path.insert(0, str(pins.TOOLS))
import installation_lifecycle as life

PREFIX = ".zew-ai-quarantine-"
UUID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
FILES = {"reservation.json", "plan.json", "review-manifest.json", "receipt.json"}
HOST_FILES = FILES | {"host-evidence.json", "requirements.txt"}
HOST_DIRS = {"home", "tmp", "venv", "wheels"}
TARGET_DIRS = {"archives"}


def owner(root, original):
    record = life.read_json(root / "reservation.json")
    plan = life.read_json(root / "plan.json")
    manifest = life.read_json(root / "review-manifest.json")
    kind = record.get("kind")
    release = plan.get("release")
    expected = {"ai-host-reservation": "ai-reviewed-host-manifest",
                "ai-target-reservation": "ai-reviewed-target-manifest"}
    if (kind not in expected or record.get("schema") != 1
            or not UUID.fullmatch(str(record.get("reservation", "")))
            or record.get("root") != str(original)
            or record.get("plan_sha256") != life.fingerprint(plan)
            or plan.get("schema") != 1 or plan.get("status") != "PLAN_ONLY"
            or plan.get("destination") != str(original)
            or release not in pins.RELEASES or manifest.get("schema") != 1
            or manifest.get("kind") != expected[kind] or manifest.get("release") != release
            or plan.get("review_manifest_sha256") != life.fingerprint(manifest)
            or plan.get("zephyr_commit") != manifest.get("zephyr_commit")
            or plan.get("manifest_sha256") != manifest.get("manifest_sha256")
            or not pins.SHA.fullmatch(str(plan.get("zephyr_commit", "")))
            or not pins.DIGEST.fullmatch(str(plan.get("manifest_sha256", "")))):
        raise ValueError("AI ownership evidence is incomplete or inconsistent")
    if kind == "ai-target-reservation" and plan.get("kind") != "ai-target-stage-plan":
        raise ValueError("Unexpected target plan kind")
    source = Path(plan["source_root"])
    if not source.is_absolute() or life.overlap(original, source.resolve()):
        raise ValueError("AI root overlaps recorded Zephyr source root")
    if os.path.lexists(root / "receipt.json"):
        receipt = life.read_json(root / "receipt.json")
        wanted = ("ai-host-installation", "HOST_PACKAGES_INSTALLED_ONLY") if kind == "ai-host-reservation" else (
            "ai-target-source-stage", "SOURCE_ARCHIVES_STAGED_ONLY")
        if (receipt.get("schema") != 1 or (receipt.get("kind"), receipt.get("status")) != wanted
                or receipt.get("plan_sha256") != record["plan_sha256"] or receipt.get("release") != release):
            raise ValueError("AI completion receipt differs")
    return record


def inventory(root, kind):
    dirs, files = (HOST_DIRS, HOST_FILES) if kind == "ai-host-reservation" else (TARGET_DIRS, FILES)
    for path in root.iterdir():
        info = life.plain(path)
        if not ((stat.S_ISDIR(info.st_mode) and path.name in dirs)
                or (stat.S_ISREG(info.st_mode) and path.name in files)):
            raise ValueError("Unexpected AI root member: " + path.name)
    if sys.platform == "linux":
        from linux_inventory import inventory as linux_inventory
        result = linux_inventory(root)
        if any(row["path"].split("/")[-1] == ".project" for row in result["entries"]):
            raise ValueError("Embedded project must be relocated first")
        return result
    if os.name == "nt":
        entries, total = life.tree_inventory(root, dirs, files)
        return {"entries": entries, "bytes": total}
    raise ValueError("AI maintenance supports Windows and Linux only")


def independent(root):
    life.outside(root)
    for path in (Path(sys.prefix), Path(sys.base_prefix), Path(__file__)):
        if path.absolute().is_relative_to(root) or path.resolve().is_relative_to(root):
            raise ValueError("Run from an independent trusted interpreter and checkout")


def plan(root, references):
    root = life.existing_directory(root)
    if root.name.startswith(PREFIX) or os.path.ismount(root):
        raise ValueError("Select an active AI root, not a mount or quarantine")
    independent(root)
    record = owner(root, root)
    refs = life.references(root, references)
    return {"schema": 1, "kind": "ai-quarantine-plan", "root": str(root),
            "owner": record, "references": refs, "inventory": inventory(root, record["kind"])}


def approved(record, digest):
    if (record.get("schema") != 1 or record.get("kind") != "ai-quarantine-plan"
            or not isinstance(digest, str) or not pins.DIGEST.fullmatch(digest)
            or life.fingerprint(record) != digest):
        raise ValueError("Exact reviewed AI maintenance plan required")


def rename_exclusive(source, target):
    if sys.platform == "linux":
        from linux_version_maintenance import rename_exclusive as linux_rename
        linux_rename(source, target)
    elif os.name == "nt":
        # Windows os.rename refuses an existing destination; do not use replace.
        os.rename(source, target)
    else:
        raise ValueError("No supported no-replace rename on this host")


def quarantine(record, digest, offline=False):
    approved(record, digest)
    if offline is not True:
        raise ValueError("Stop all AI tools and explicitly confirm offline maintenance")
    root = life.existing_directory(Path(record["root"]))
    independent(root)
    with life.lifecycle_lock(root):
        if plan(root, Path(record["references"]["path"])) != record:
            raise ValueError("AI installation or references changed; review again")
        folder = Path(tempfile.mkdtemp(prefix=PREFIX, dir=root.parent))
        receipt = folder / "receipt.json"
        life.write_once(receipt, record)
        rename_exclusive(root, folder / "installation")
    return receipt


def restore(receipt, digest, offline=False):
    if offline is not True:
        raise ValueError("Explicit offline maintenance confirmation required")
    folder = life.existing_directory(receipt.parent)
    if receipt.name != "receipt.json" or not folder.name.startswith(PREFIX):
        raise ValueError("Select an exact AI quarantine receipt")
    record = life.read_json(receipt)
    approved(record, digest)
    root = Path(record["root"])
    if (not root.is_absolute() or ".." in root.parts or root.parent != folder.parent
            or root.name.startswith(PREFIX)):
        raise ValueError("Invalid original AI root")
    payload = life.existing_directory(folder / "installation")
    independent(payload)
    with life.lifecycle_lock(root):
        if os.path.lexists(root):
            raise ValueError("Original path already exists; never overwrite")
        if life.references(root, Path(record["references"]["path"])) != record["references"]:
            raise ValueError("Reference inventory changed; restore refused")
        if (owner(payload, root) != record["owner"]
                or inventory(payload, record["owner"]["kind"]) != record["inventory"]):
            raise ValueError("Quarantined AI installation changed")
        rename_exclusive(payload, root)
    return root


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    review = sub.add_parser("plan")
    for arg in ("root", "references", "output"):
        review.add_argument("--" + arg, required=True, type=Path)
    for action in ("quarantine", "restore"):
        cmd = sub.add_parser(action)
        cmd.add_argument("--record", type=Path, required=True)
        cmd.add_argument("--confirm-plan", required=True)
        cmd.add_argument("--offline-maintenance", action="store_true")
    args = parser.parse_args(argv)
    if args.action == "plan":
        record = plan(args.root, args.references)
        if life.overlap(Path(record["root"]), args.output.resolve()):
            raise ValueError("Plan output must be outside AI installation")
        life.write_once(args.output, record)
        return {"status": "REVIEW_REQUIRED", "plan_sha256": life.fingerprint(record)}
    if args.action == "quarantine":
        return {"status": "QUARANTINED", "receipt": str(quarantine(
            life.read_json(args.record), args.confirm_plan, args.offline_maintenance))}
    return {"status": "RESTORED", "root": str(restore(args.record, args.confirm_plan, args.offline_maintenance))}


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True))
    except (ValueError, OSError, KeyError, TypeError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
