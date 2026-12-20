#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Register an exactly verified starter profile for explicit IDE selection.

Registration is inside the immutable profile directory, never the old
environment.properties or .zew-ready. No project or global binding changes.
Only the compile-qualified x86 board is advertised. The IDE must reverify
the complete profile before a build; registration is not a signature.
"""
import os

import installation_lifecycle as life
import profile_pipeline as pipeline
import release_profile_lock as profiles
import release_qualification as qualification
import release_sources as sources

REGISTRATION = "registration.json"


def register(root, release, git, digest):
    root = life.existing_directory(root)
    with life.lifecycle_lock(root):
        root, workspace = sources.fresh_root(root, release)
        proposal = pipeline.approved_proposal(root, release, git, digest)
        stage = life.existing_directory(root / (".zew-python-profile-" + digest))
        verification = pipeline.verify_compile(root, workspace, git, stage, proposal)
        if verification["status"] != "PROFILE_COMPILE_VERIFIED":
            raise sources.VersionError("Exact starter compile verification required")
        tools, _ = qualification.verified_tools(stage, proposal)
        if git.resolve() != root / "git/cmd/git.exe":
            raise sources.VersionError("Select this root's managed Git")
        qualification.regular(git)
        # Prevent ambiguous registrations. Recovery can move a registered
        # stage only after the existing offline reference checks succeed.
        for other in root.iterdir():
            if other != stage and life.PROFILE_NAME.fullmatch(other.name):
                life.existing_directory(other)
                if os.path.lexists(other / REGISTRATION):
                    raise sources.VersionError("A different profile is already registered; review offline recovery")
        receipt = stage / "build-qualification/receipt.json"
        result = {"schema": 1, "kind": "qualified-starter-registration",
                  "status": "PROFILE_REGISTERED", "release": release,
                  "profile_sha256": digest, "board": qualification.BOARD,
                  "root": str(root),
                  "compile_receipt_sha256": profiles.digest(receipt),
                  "source_lock_sha256": profiles.digest(workspace / sources.SOURCE_LOCK),
                  "firmware_sha256": verification["firmware_sha256"],
                  "tool_paths": {key: value.relative_to(root).as_posix()
                                 for key, value in tools.items()},
                  "git": git.relative_to(root).as_posix(),
                  "firmware_built": True, "build_ready": False,
                  "explicit_project_selection": True, "hardware_tested": False}
        destination = stage / REGISTRATION
        if os.path.lexists(destination):
            if life.read_json(destination) != result:
                raise sources.VersionError("Existing registration differs; never overwrite")
        else:
            life.write_once(destination, result)
        return result
