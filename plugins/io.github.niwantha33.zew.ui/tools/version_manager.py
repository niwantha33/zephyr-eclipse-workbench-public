#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Small UI bridge for explicit review and profile preparation actions.

No deletion, implicit repair or project rebinding. Network actions are explicit. A compact
result avoids shipping full file inventories through the Eclipse output parser.
"""
import argparse
import json
from pathlib import Path
import sys

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))

import installation_lifecycle as lifecycle
import release_profile_lock as profiles
import release_profile_install as packages
import release_runtime as runtime
import release_sdk as sdk
import release_qualification as qualification
import release_sources as sources
import profile_pipeline
import profile_registration
import release_acquisition
import guided_install


def preview(root, release, git):
    root = lifecycle.existing_directory(root)
    proposal = profiles.plan_cached_profile(root, release, git)
    return {"schema": 1, "status": "PROFILE_REVIEW_ONLY",
            "profile_sha256": proposal["profile_sha256"], "release": release,
            "zephyr_commit": proposal["zephyr_commit"], "python": proposal["python"],
            "sdk": proposal["sdk"]["version"], "toolchain": proposal["sdk"]["toolchain"],
            "sdk_archives": [{"file": item["file"], "sha256": item["sha256"]}
                             for item in proposal["sdk"]["artifacts"]],
            "packages": [{"name": item["name"], "version": item["version"],
                          "file": item["file"], "sha256": item["sha256"]}
                         for item in proposal["packages"]],
            "build_ready": False}


def audit(root, release, git):
    """Read exact source requirements and packaged coverage without acquisition."""
    root, record, profile = profiles.reviewed_inputs(root, release, git, source_only=True)
    path, lock = profiles.read_packaged_lock()
    lock = profiles.alternate_packages(lock, release)
    gaps = profiles.catalogue_gaps(profile, lock["packages"])
    sdk_error = None
    try:
        profiles.reviewed_sdk_inputs(root, profile)
    except (ValueError, OSError, KeyError) as error:
        sdk_error = str(error)
    result = {"schema": 1, "status": "SOURCE_DEPENDENCY_AUDIT",
              "release": release, "zephyr_commit": record["zephyr_commit"],
              "requirements_signature": profile["requirements_signature"],
              "catalogue_sha256": profiles.digest(path),
              "sdk": profile["sdk_recommended"], "sdk_error": sdk_error,
              "direct_requirements_covered": not gaps, "missing": gaps,
              "transitive_resolution_verified": False, "build_ready": False,
              "next_action": ("Review missing exact wheel artifacts" if gaps else
                              "Retrieve SDK checksums" if sdk_error else
                              "Review required downloads; offline solver still required")}
    return {**result, "audit_sha256": lifecycle.fingerprint(result)}


def execute(action, root, release, git, approved):
    root = lifecycle.existing_directory(root)
    if action == "install-plan":
        return guided_install.plan(execute, root, release, git)
    if action == "install-resolve":
        return guided_install.resolve(execute, root, release, git, approved)
    if action == "install-finish":
        return guided_install.finish(execute, root, release, git, approved)
    if action == "audit":
        return audit(root, release, git)
    if action == "review":
        return preview(root, release, git)
    if action == "sdk-checksums":
        return release_acquisition.fetch_sdk_checksums(root, release, git)
    if action == "acquire-review":
        return release_acquisition.review(root, release, git)
    if action == "acquire":
        return release_acquisition.acquire(root, release, git, approved)
    if not isinstance(approved, str) or not profiles.HEX.fullmatch(approved):
        raise sources.VersionError("Review and explicitly approve the exact profile first")
    if action == "register":
        return profile_registration.register(root, release, git, approved)
    if action in ("prepare-all", "verify"):
        return profile_pipeline.run(root, release, git, approved, prepare=action == "prepare-all")
    actions = {"packages": (packages.install_cached_profile, "PACKAGES_STAGED_ONLY"),
               "runtime": (runtime.prepare_runtime, "RUNTIME_VERIFIED_ONLY"),
               "sdk": (sdk.prepare_sdk, "SDK_PROVISIONED_ONLY"),
               "compile": (qualification.qualify, "STARTER_FIRMWARE_BUILT")}
    if action not in actions:
        raise sources.VersionError("Unsupported management action")
    handler, expected = actions[action]
    record = handler(root, release, git, approved)
    fingerprint = record.get("profile_sha256", record.get("profile", {}).get("profile_sha256"))
    if record.get("status") != expected or fingerprint != approved:
        raise sources.VersionError("Backend result does not match the approved action")
    return {"schema": 1, "status": expected, "profile_sha256": approved,
            "release": release, "build_ready": False,
            "firmware_built": record.get("firmware_built") is True}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("install-plan", "install-resolve", "install-finish", "audit", "review", "packages", "runtime", "sdk", "compile", "prepare-all", "verify", "register", "acquire-review", "acquire", "sdk-checksums"))
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--release", required=True)
    parser.add_argument("--git", type=Path, required=True)
    parser.add_argument("--approve-profile")
    args = parser.parse_args()
    try:
        result = execute(args.action, args.root, args.release, args.git, args.approve_profile)
        print("ZEW_PROFILE_RESULT\t" + json.dumps(result, sort_keys=True), flush=True)
        return 0
    except Exception as error:
        print("ERROR: " + str(error), file=sys.stderr, flush=True)
        return 2


if __name__ == "__main__":
    sys.exit(main())
