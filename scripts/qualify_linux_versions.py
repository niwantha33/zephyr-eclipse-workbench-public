#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Opt-in multi-release Linux compile qualification; no existing roots selected."""
import argparse
import os
from pathlib import Path
import sys

import linux_version_manager as manager
import linux_sdk
import installation_lifecycle as life


from linux_inventory import snapshot


def lifecycle_roundtrip(root, evidence, catalogue, approved, receipt):
    """Exercise whole-root offline restore and fresh reinstall on matrix roots."""
    import linux_version_maintenance as maintenance

    evidence.mkdir(exist_ok=False)
    reference = evidence / "references.json"
    app = evidence / "external.c"
    app.write_bytes(b"/* disposable qualification fixture */\n")
    expected_app = app.read_bytes()
    life.write_once(reference, {"schema": 1, "complete_known_inventory": True,
                                "scope": ["matrix-owned disposable fixture only"],
                                "unresolved": [], "active_jobs": [],
                                "references": [{"project": "fixture", "paths": [str(app)]}]})
    record = maintenance.plan(root, reference)
    digest = life.fingerprint(record)
    baseline = snapshot(root)
    moved = maintenance.quarantine(record, digest, True)
    if os.path.lexists(root):
        raise ValueError("Linux uninstall left active path")
    maintenance.restore(moved, digest, True)
    if snapshot(root) != baseline:
        raise ValueError("Linux restore changed installation bytes")
    retired = maintenance.quarantine(record, digest, True)
    fresh = manager.install(manager.plan(root, receipt["release"], catalogue), approved)
    if (fresh.get("status") != "LINUX_PROFILE_COMPILE_VERIFIED"
            or fresh.get("profile_sha256") != receipt["profile_sha256"]
            or fresh.get("firmware_built") is not True or fresh.get("hardware_tested") is not False):
        raise ValueError("Linux reinstall did not reproduce compile-qualified profile")
    new_owner = maintenance.ownership(root, root)
    if new_owner["reservation"] == record["owner"]["reservation"]:
        raise ValueError("Linux reinstall reused root reservation")
    payload = retired.parent / "installation"
    if maintenance.inventory(payload, managed=True) != record["inventory"] or app.read_bytes() != expected_app:
        raise ValueError("Reinstall changed retained installation or external fixture")
    try:
        maintenance.restore(retired, digest, True)
    except ValueError as error:
        if "already exists" not in str(error):
            raise
    else:
        raise ValueError("Restore overwrote fresh installation")
    return fresh, payload, baseline


def qualify(output, catalogue, approved, releases, execute=False, lifecycle=False):
    if not output.is_absolute() or os.path.lexists(output) or ".." in output.parts:
        raise ValueError("Select a new absolute qualification directory")
    output = life.existing_directory(output.parent) / output.name
    if life.overlap(output, manager.REPO.resolve()) or life.overlap(output, catalogue.resolve()):
        raise ValueError("Qualification directory must be external to checkout and catalogue")
    if len(releases) < 2 or len(set(releases)) != len(releases) or any(r not in manager.RELEASES for r in releases):
        raise ValueError("Select at least two distinct supported releases")
    digest = linux_sdk.digest(catalogue)
    report = {"schema": 1, "status": "PLAN_ONLY", "host": "linux-x86_64",
              "catalogue_sha256": digest, "releases": releases, "hardware_tested": False,
              "cross_release_isolation_verified": False, "rows": [],
              "lifecycle_requested": lifecycle, "lifecycle_verified": False}
    if not execute:
        return report
    if approved != digest:
        raise ValueError("Approve exact reviewed catalogue digest")
    output.mkdir(exist_ok=False)
    report["status"] = "INCOMPLETE"
    inventories = {}
    identities = set()
    retained = {}
    try:
        for release in releases:
            root = output / ("zephyr-" + release[1:])
            row = {"release": release, "status": "INCOMPLETE"}
            report["rows"].append(row)
            try:
                receipt = manager.install(manager.plan(root, release, catalogue), approved)
                identity = receipt["profile_sha256"]
                if (receipt.get("status") != "LINUX_PROFILE_COMPILE_VERIFIED"
                        or receipt.get("release") != release or receipt.get("sdk") != manager.RELEASES[release]
                        or receipt.get("firmware_built") is not True or receipt.get("hardware_tested") is not False
                        or not life.HEX.fullmatch(identity) or identity in identities):
                    raise ValueError("Invalid or duplicate native compile identity")
                identities.add(identity)
                if lifecycle:
                    receipt, payload, baseline = lifecycle_roundtrip(root, output / ("evidence-" + release[1:]),
                                                                    catalogue, approved, receipt)
                    retained[payload] = baseline
                    row["lifecycle_verified"] = True
                inventories[root] = snapshot(root)
                row.update(status=receipt["status"], profile_sha256=identity,
                           firmware_sha256=receipt["firmware"]["sha256"], inventory_sha256=inventories[root])
            except Exception as error:
                row["error"] = str(error)[:2000]
                # Do not launch further installers after timeout or failure;
                # retain all evidence and any remaining processes for inspection.
            for prior, expected in inventories.items():
                if snapshot(prior) != expected:
                    raise ValueError("Earlier Linux installation changed: " + str(prior))
            for payload, expected in retained.items():
                if snapshot(payload) != expected:
                    raise ValueError("Retained Linux installation changed: " + str(payload))
            if row["status"] == "INCOMPLETE":
                break
        if len(inventories) == len(releases):
            report.update(status=("MULTI_RELEASE_LINUX_LIFECYCLE_VERIFIED" if lifecycle
                                  else "MULTI_RELEASE_LINUX_COMPILE_VERIFIED"),
                          cross_release_isolation_verified=True, lifecycle_verified=lifecycle)
    except Exception as error:
        report["error"] = str(error)[:2000]
    finally:
        life.write_once(output / "qualification.json", report)
    return report


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--catalogue", required=True, type=Path)
    parser.add_argument("--approve-catalogue")
    parser.add_argument("--release", action="append", choices=tuple(manager.RELEASES))
    parser.add_argument("--execute", action="store_true")
    parser.add_argument("--lifecycle", action="store_true", help="Also quarantine, restore and reinstall disposable roots")
    args = parser.parse_args(argv)
    report = qualify(args.output, args.catalogue, args.approve_catalogue,
                     args.release or list(manager.RELEASES), args.execute, args.lifecycle)
    import json
    print(json.dumps(report, sort_keys=True))
    return 0 if report["status"] in ("PLAN_ONLY", "MULTI_RELEASE_LINUX_COMPILE_VERIFIED", "MULTI_RELEASE_LINUX_LIFECYCLE_VERIFIED") else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, KeyError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
