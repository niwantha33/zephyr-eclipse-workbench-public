# SPDX-License-Identifier: Apache-2.0
"""Lifecycle acceptance for scratch installations created by the matrix.

Use production maintenance backends, never recursively delete anything.
All callbacks run synchronously and must stop owned processes before returning.
The simulated application/reference inventory is scoped to this test only.
"""
import os
from pathlib import Path

import installation_lifecycle as life
import profile_recovery as recovery


def require(condition, message):
    if not condition:
        raise ValueError(message)


def refused(operation, fragment):
    try:
        operation()
    except ValueError as error:
        if fragment not in str(error):
            raise
    else:
        raise ValueError("Unsafe operation unexpectedly succeeded: " + fragment)


def outside_profile(inventory, stage):
    return [row for row in inventory["entries"]
            if row["path"] != stage.name and not row["path"].startswith(stage.name + "/")]


def exercise(spec, evidence, row, *, verify, rebuild, reinstall):
    root = life.existing_directory(Path(spec["root"]))
    evidence = life.existing_directory(evidence)
    release, profile = spec["release"], row["profile_sha256"]
    # Only the newly reserved matrix root with this run's exact owner record.
    owner = life.read_json(root / ".zew-root-owner.json")
    require(root.parent == evidence.parent and root.name == "zephyr-" + release[1:]
            and evidence.name == "evidence-" + release[1:]
            and owner.get("kind") == "managed-root-reservation"
            and owner.get("release") == release
            and owner.get("reservation") == row.get("reservation"),
            "Lifecycle tests require this run's disposable installation")
    life.outside(root)
    require(life.HEX.fullmatch(profile), "Invalid profile identity")
    stage = root / (".zew-python-profile-" + profile)
    baseline = life.inventory(root)
    require(baseline["release"] == release, "Wrong disposable release")
    maintenance = evidence / "lifecycle"
    maintenance.mkdir()
    application = maintenance / "external-app"
    application.mkdir()
    source = application / "main.c"
    source.write_bytes(b"/* qualification-only external application */\n")
    expected_source = source.read_bytes()
    refs = maintenance / "references.json"
    blocked = maintenance / "references-blocked.json"
    reference = {"schema": 1, "complete_known_inventory": True,
                 "scope": ["matrix-owned disposable application only"],
                 "unresolved": [], "active_jobs": [],
                 "references": [{"project": "qualification-fixture", "paths": [str(application)]}]}
    life.write_once(refs, reference)
    life.write_once(blocked, {**reference, "references": [
        {"project": "qualification-fixture", "paths": [str(application), str(root)]}]})
    row["lifecycle"] = {}
    results = row["lifecycle"]

    row["phase"] = "10-reference-protection"
    refused(lambda: life.plan(root, blocked), "referenced by project")
    refused(lambda: recovery.review(root, profile, blocked), "referenced by project")
    require(life.inventory(root) == baseline, "Blocked operation changed installation")
    results["reference_protection"] = True

    row["phase"] = "11-profile-restore"
    healthy = recovery.review(root, profile, refs)
    healthy_digest = life.fingerprint(healthy)
    healthy_receipt = recovery.quarantine(healthy, healthy_digest, True)
    require(not os.path.lexists(stage), "Profile still exists after quarantine")
    require(outside_profile(life.inventory(root), stage) == outside_profile(baseline, stage),
            "Profile quarantine changed unrelated installation files")
    require(recovery.restore(healthy_receipt, healthy_digest, True) == stage,
            "Profile restored to wrong path")
    require(life.inventory(root) == baseline, "Profile restore changed bytes")
    verify(profile, "11-restored-profile-verify")
    results["profile_restore"] = True

    row["phase"] = "12-repair"
    # Damage only a test-owned build output, leaving a structurally valid ELF
    # with different content. The actual verifier must reject its receipt.
    elf = stage / "build-qualification/build/zephyr/zephyr.elf"
    info = life.plain(elf)
    require(info.st_nlink == 1 and elf.is_file(), "Invalid disposable firmware")
    with elf.open("ab") as stream:
        stream.write(b"ZEW lifecycle test corruption\n")
    verify(profile, "12-corrupt-profile-verify", reject=True)
    damaged = recovery.review(root, profile, refs)
    damaged_digest = life.fingerprint(damaged)
    damaged_receipt = recovery.quarantine(damaged, damaged_digest, True)
    require(not os.path.lexists(stage), "Damaged profile was not quarantined")
    rebuilt = rebuild(profile)
    require(rebuilt["profile_sha256"] == profile, "Repair selected a different profile")
    verify(profile, "12-repaired-profile-verify")
    require(outside_profile(life.inventory(root), stage) == outside_profile(baseline, stage),
            "Repair changed source, bootstrap or cache")
    refused(lambda: recovery.restore(damaged_receipt, damaged_digest, True), "already exists")
    require(life.profile_inventory(damaged_receipt.parent / "profile", release,
                                   expected=profile) == damaged["inventory"],
            "Retained damaged profile changed")
    results["repair"] = True
    results["retained_profile_receipt"] = str(damaged_receipt)

    row["phase"] = "13-uninstall-restore"
    before = life.plan(root, refs)
    digest = life.fingerprint(before)
    receipt = life.quarantine(before, digest, True)
    require(not os.path.lexists(root), "Uninstall did not remove active path")
    require(life.inventory(receipt.parent / "installation") == before["inventory"],
            "Quarantined installation differs")
    results["uninstall"] = True
    require(life.restore(receipt, digest, True) == root, "Wrong restored path")
    require(life.inventory(root) == before["inventory"], "Restored installation differs")
    verify(profile, "13-restored-installation-verify")
    results["installation_restore"] = True

    row["phase"] = "14-reinstall"
    # Preserve the repaired original in a second quarantine; reinstall at
    # the original absent path using the full normal acquisition/build path.
    retired = life.plan(root, refs)
    retired_digest = life.fingerprint(retired)
    retired_receipt = life.quarantine(retired, retired_digest, True)
    require(not os.path.lexists(root), "Reinstallation path was not released")
    fresh = reinstall()
    require(fresh["profile_sha256"] == profile
            and fresh["zephyr_commit"] == row["zephyr_commit"]
            and fresh["manifest_sha256"] == row["manifest_sha256"]
            and fresh["reservation"] != owner["reservation"]
            and fresh["firmware_built"] is True
            and fresh["registration_verified"] is True,
            "Reinstallation did not reproduce the exact source/dependency identity")
    verify(profile, "14-reinstalled-profile-verify")
    refused(lambda: life.restore(retired_receipt, retired_digest, True), "already exists")
    payload = retired_receipt.parent / "installation"
    require(life.inventory(payload) == retired["inventory"], "Reinstall changed retained installation")
    require(life.profile_inventory(damaged_receipt.parent / "profile", release,
                                   expected=profile) == damaged["inventory"],
            "Reinstall changed retained profile")
    require(source.read_bytes() == expected_source, "External application changed")
    results.update(reinstallation=True, external_application_preserved=True,
                   retained_installation_receipt=str(retired_receipt),
                   reinstalled_firmware_sha256=fresh["firmware_sha256"])
    row["firmware_sha256"] = fresh["firmware_sha256"]
    row["reservation"] = fresh["reservation"]
    row["phase"] = "15-lifecycle-complete"
    # Include retained payloads in later cross-release checks.
    return [(payload, life.fingerprint(retired["inventory"])),
            (damaged_receipt.parent / "profile", life.fingerprint(damaged["inventory"]), release, profile)]
