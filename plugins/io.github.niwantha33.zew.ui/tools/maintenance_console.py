#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Interactive offline maintenance for a reviewed Zephyr installation.

Run with a trusted Python outside the affected root, after closing all IDEs
and external tools. The reference record must be explicitly completed by
the owner; exported workspace snapshots are drafts, not removal approval.
"""
import json
from pathlib import Path
import sys

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))

import installation_lifecycle as life
import profile_recovery as recovery


def path_input(prompt):
    # Permit paths pasted with surrounding quotes, but no shell expansion.
    value = input(prompt).strip()
    if len(value) >= 2 and value[0] == value[-1] == '"':
        value = value[1:-1]
    path = Path(value)
    if not path.is_absolute():
        raise ValueError("An absolute path is required")
    return path


def confirm(value, operation, root):
    digest = life.fingerprint(value)
    print("Operation:", operation)
    print("Original installation:", root)
    print("Inventory bytes:", value["inventory"]["bytes"])
    print("Inventory entries:", len(value["inventory"]["entries"]))
    print("Review SHA-256:", digest)
    print("Review the saved JSON plan before approving. No disk space is reclaimed by quarantine.")
    if input("Type the exact installation path to confirm ownership: ").strip() != str(root):
        raise ValueError("Ownership confirmation did not match")
    if input("Type the exact review SHA-256 to approve: ").strip() != digest:
        raise ValueError("Review confirmation did not match")
    if input("All IDEs, builds, debuggers and external tools stopped? Type OFFLINE: ").strip() != "OFFLINE":
        raise ValueError("Offline confirmation required")
    return digest


def main():
    print("Zephyr offline maintenance — reversible moves only")
    print("1: Review uninstall plan")
    print("2: Review profile repair plan")
    print("3: Apply reviewed uninstall or repair plan")
    print("4: Restore a quarantined installation or profile")
    action = input("Select action (or Enter to exit): ").strip()
    if not action:
        return
    if action in ("1", "2"):
        root = life.existing_directory(path_input("Installation root: "))
        life.outside(root)
        refs = path_input("Completed reference inventory JSON: ")
        if action == "1":
            value = life.plan(root, refs)
        else:
            profile = input("Exact profile SHA-256: ").strip()
            value = recovery.review(root, profile, refs)
        output = path_input("New external plan JSON path: ")
        if life.overlap(root, output.resolve()):
            raise ValueError("Plan must be outside installation")
        life.existing_directory(output.parent)
        life.write_once(output, value)
        print(json.dumps({"plan": str(output), "sha256": life.fingerprint(value),
                          "bytes": value["inventory"]["bytes"]}, indent=2))
        print("No installation changed. Review this plan before selecting action 3.")
        return
    if action not in ("3", "4"):
        raise ValueError("Unknown maintenance action")
    record = path_input("Reviewed plan or quarantine receipt JSON: ")
    life.existing_directory(record.parent)
    value = life.read_json(record)
    root = Path(value["root"])
    if value.get("kind") not in ("quarantine-plan", "profile-recovery-plan"):
        raise ValueError("Unsupported maintenance record")
    profile = value["kind"] == "profile-recovery-plan"
    if action == "3":
        # Full revalidation occurs inside the respective backend lock.
        digest = confirm(value, "Quarantine profile" if profile else "Quarantine installation", root)
        if profile:
            receipt = recovery.quarantine(value, digest, True)
        else:
            receipt = life.quarantine(value, digest, True)
        print("Quarantined. Keep this receipt:", receipt)
    else:
        digest = confirm(value, "Restore profile" if profile else "Restore installation", root)
        if profile:
            restored = recovery.restore(record, digest, True)
        else:
            restored = life.restore(record, digest, True)
        print("Restored:", restored)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError, EOFError, KeyboardInterrupt) as error:
        print("STOPPED:", error, file=sys.stderr)
        sys.exit(2)
