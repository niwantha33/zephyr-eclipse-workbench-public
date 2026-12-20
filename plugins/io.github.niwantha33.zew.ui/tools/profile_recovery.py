#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Offline, reversible repair of a recorded release profile stage.

Move only the selected stage, never the Zephyr source, cache, root SDK or
user application. An independent interpreter and stopped IDE/build tools
are required for mutations. No automatic deletion, purge or repair.
"""
import argparse
import json
import os
from pathlib import Path
import sys
import tempfile

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))
import installation_lifecycle as life


def review(root, profile, references):
    root = life.existing_directory(root)
    if not life.HEX.fullmatch(profile):
        raise ValueError("Invalid profile SHA-256")
    marker, release = life.marker(root)
    stage = root / (".zew-python-profile-" + profile)
    # Conservative: any known project reference into the installation blocks
    # repair, even when it refers only to source or the bootstrap runtime.
    refs = life.references(root, references)
    snapshot = life.profile_inventory(stage, release)
    return {"schema": 1, "kind": "profile-recovery-plan", "root": str(root),
            "marker": marker, "profile_sha256": profile, "references": refs,
            "inventory": snapshot}


def approved(value, digest):
    if not isinstance(value, dict) or not isinstance(digest, str) or not life.HEX.fullmatch(digest):
        raise ValueError("Invalid recovery approval")
    if (value.get("schema") != 1 or value.get("kind") != "profile-recovery-plan"
            or life.fingerprint(value) != digest
            or not life.HEX.fullmatch(value.get("profile_sha256", ""))):
        raise ValueError("Reviewed recovery digest does not match")


def quarantine(value, digest, offline=False):
    approved(value, digest)
    if not offline:
        raise ValueError("Explicit offline maintenance confirmation required")
    root = life.existing_directory(Path(value["root"]))
    life.outside(root)
    profile = value["profile_sha256"]
    with life.lifecycle_lock(root):
        if review(root, profile, Path(value["references"]["path"])) != value:
            raise ValueError("Profile or reference inventory changed; review again")
        stage = root / (".zew-python-profile-" + profile)
        folder = Path(tempfile.mkdtemp(prefix=".zew-profile-recovery-", dir=root.parent))
        receipt = folder / "receipt.json"
        life.write_once(receipt, value)
        payload = folder / "profile"
        if os.path.lexists(payload):
            raise ValueError("Recovery destination already exists")
        try:
            stage.rename(payload)
        except OSError as error:
            raise ValueError("Profile move failed; original retained, receipt: " + str(receipt)) from error
        return receipt


def restore(receipt, digest, offline=False):
    if not offline:
        raise ValueError("Explicit offline maintenance confirmation required")
    folder = life.existing_directory(receipt.parent)
    if receipt.name != "receipt.json" or not folder.name.startswith(".zew-profile-recovery-"):
        raise ValueError("Select the exact profile recovery receipt")
    value = life.read_json(folder / "receipt.json")
    approved(value, digest)
    root = life.existing_directory(Path(value["root"]))
    if root.parent != folder.parent or root == folder:
        raise ValueError("Recovery receipt does not identify an original sibling installation")
    life.outside(root)
    payload = life.existing_directory(folder / "profile")
    life.outside(payload)
    profile = value["profile_sha256"]
    stage = root / (".zew-python-profile-" + profile)
    with life.lifecycle_lock(root):
        marker, release = life.marker(root)
        if marker != value["marker"]:
            raise ValueError("Original installation identity changed")
        if life.references(root, Path(value["references"]["path"])) != value["references"]:
            raise ValueError("Reference inventory changed; restore refused")
        if os.path.lexists(stage):
            raise ValueError("Original profile path already exists; never overwrite")
        if life.profile_inventory(payload, release, expected=profile) != value["inventory"]:
            raise ValueError("Quarantined profile changed; restore refused")
        payload.rename(stage)
    return stage


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    actions = parser.add_subparsers(dest="action", required=True)
    plan = actions.add_parser("plan")
    plan.add_argument("--root", type=Path, required=True)
    plan.add_argument("--profile", required=True)
    plan.add_argument("--references", type=Path, required=True)
    plan.add_argument("--output", type=Path, required=True)
    for action in ("quarantine", "restore"):
        command = actions.add_parser(action)
        command.add_argument("--record", type=Path, required=True)
        command.add_argument("--confirm-plan", required=True)
        command.add_argument("--offline-maintenance", action="store_true")
    args = parser.parse_args(argv)
    if args.action == "plan":
        value = review(args.root, args.profile, args.references)
        if life.overlap(Path(value["root"]), args.output.resolve()):
            raise ValueError("Recovery plan output must be outside installation")
        life.write_once(args.output, value)
        return {"status": "review-required", "plan_sha256": life.fingerprint(value),
                "profile_sha256": args.profile, "bytes": value["inventory"]["bytes"]}
    if args.action == "quarantine":
        receipt = quarantine(life.read_json(args.record), args.confirm_plan, args.offline_maintenance)
        return {"status": "profile-quarantined", "receipt": str(receipt),
                "retry_requires_new_approval": True}
    return {"status": "profile-restored",
            "profile": str(restore(args.record, args.confirm_plan, args.offline_maintenance))}


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True))
    except (OSError, ValueError, KeyError, TypeError) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
