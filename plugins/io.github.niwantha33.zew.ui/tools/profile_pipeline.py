#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Resume exact-profile preparation, or verify an existing compile receipt.

No overwrite, automatic quarantine, network download, IDE rebinding or
hardware claim. Existing stages are reused only after fresh verification.
"""
import os
from pathlib import Path

import installation_lifecycle as life
import release_profile_install as packages
import release_profile_lock as profiles
import release_qualification as qualification
import release_runtime as runtime
import release_sdk as sdk
import release_sources as sources


def existing(path):
    return os.path.lexists(path)


def approved_proposal(root, release, git, digest):
    if not isinstance(digest, str) or not profiles.HEX.fullmatch(digest):
        raise sources.VersionError("Review and approve the exact profile first")
    proposal = profiles.plan_cached_profile(root, release, git)
    if proposal["profile_sha256"] != digest:
        raise sources.VersionError("Approved profile changed; review again")
    return proposal


def verify_compile(root, workspace, git, stage, proposal):
    tools, inventories = qualification.verified_tools(stage, proposal)
    qualification.verify_source(root, workspace, git, proposal, tools["python"])
    attempt = life.existing_directory(stage / "build-qualification")
    receipt = life.read_json(attempt / "receipt.json")
    expected = {"schema": 1, "kind": "release-compile-qualification",
                "status": "STARTER_FIRMWARE_BUILT", "profile_sha256": proposal["profile_sha256"],
                "release": proposal["release"], "zephyr_commit": proposal["zephyr_commit"],
                "manifest_sha256": proposal["manifest_sha256"], "board": qualification.BOARD,
                "tool_inventories": inventories, "firmware_built": True}
    if any(receipt.get(key) != value for key, value in expected.items()):
        raise sources.VersionError("Compile receipt differs from selected profile")
    application = life.existing_directory(attempt / "application")
    names = ("CMakeLists.txt", "prj.conf", "src/main.c")
    life.existing_directory(application / "src")
    hashes = {name: profiles.digest(qualification.regular(application / name)) for name in names}
    if receipt.get("application") != hashes:
        raise sources.VersionError("Qualification application changed")
    build = life.existing_directory(attempt / "build")
    life.existing_directory(build / "zephyr")
    selected = qualification.verify_cmake_cache(build / "CMakeCache.txt", tools, workspace / "zephyr")
    firmware = qualification.firmware_evidence(build / "zephyr/zephyr.elf")
    if selected != receipt.get("cmake_selection") or firmware != receipt.get("firmware"):
        raise sources.VersionError("Qualification artifact or selected tools changed")
    return {"schema": 1, "status": "PROFILE_COMPILE_VERIFIED",
            "profile_sha256": proposal["profile_sha256"], "release": proposal["release"],
            "board": qualification.BOARD, "firmware_sha256": firmware["sha256"],
            "firmware_built": True, "build_ready": False, "ide_selected": False,
            "hardware_tested": False}


def run(root, release, git, digest, *, prepare=False):
    root = life.existing_directory(root)
    with life.lifecycle_lock(root):
        root, workspace = sources.fresh_root(root, release)
        proposal = approved_proposal(root, release, git, digest)
        stage = root / (".zew-python-profile-" + digest)
        if not prepare:
            return verify_compile(root, workspace, git, life.existing_directory(stage), proposal)

        if not existing(stage):
            print("Preparing reviewed packages...", flush=True)
            packages._install_cached_profile(root, release, git, digest)
        else:
            print("Existing package stage: verifying recorded files...", flush=True)
        stage = life.existing_directory(stage)
        package_receipt = runtime.verify_stage(stage, proposal)

        if not existing(stage / "runtime") and not existing(stage / "runtime-receipt.json"):
            print("Preparing release-owned Python...", flush=True)
            runtime._prepare_runtime(root, release, git, digest)
        else:
            print("Existing runtime: verifying recorded files...", flush=True)
        sdk.verify_runtime(stage, proposal, package_receipt)

        if not any(existing(stage / name) for name in ("sdk", "sdk-preparation", "sdk-receipt.json")):
            print("Preparing reviewed SDK...", flush=True)
            sdk.install_profile_sdk(root, stage, proposal)
        else:
            print("Existing SDK: verifying recorded files...", flush=True)
        qualification.verified_tools(stage, proposal)

        if not existing(stage / "build-qualification"):
            print("Compiling independent starter firmware...", flush=True)
            qualification._qualify(root, release, git, digest)
        else:
            print("Existing compile attempt: verifying recorded evidence...", flush=True)
        return verify_compile(root, workspace, git, stage, proposal)
