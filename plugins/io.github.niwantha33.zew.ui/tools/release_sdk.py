#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Offline SDK preparation for an explicitly approved release-owned profile.

Only reviewed SDK layouts are accepted. Never reuse the starter SDK, modify
another installation, download artifacts, execute a compiler, or mark ready.
"""
import argparse
import json
from pathlib import Path
import shutil
import stat
import subprocess
import sys

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))

import installation_lifecycle as lifecycle
import release_profile_install as staged
import release_profile_lock as profiles
import release_runtime as runtime
import release_sources as sources
import setup
import sdk_compatibility


def reviewed_layout(sdk):
    """Require a version-specific, reviewed archive layout."""
    if sdk["version"] != sdk_compatibility.CURRENT:
        try:
            artifacts = sdk_compatibility.validate_legacy(sdk)
        except ValueError as error:
            raise sources.VersionError(str(error)) from error
        for artifact in artifacts:
            if sdk.get("use_policy") == sdk_compatibility.DIRECT_USE:
                sdk_compatibility.validate_direct_artifact(artifact, sdk["version"])
            else:
                profiles.reviewed_artifact(artifact, "licence_files")
        return artifacts
    if (sdk["version"], sdk["host"], sdk["toolchain"]) != (
            "1.0.1", "windows-x86_64", "x86_64-zephyr-elf"):
        raise sources.VersionError("No reviewed SDK extraction layout for this profile")
    artifacts = sdk["artifacts"]
    if len(artifacts) != len(setup.SDK_ASSETS):
        raise sources.VersionError("Incomplete reviewed SDK archive set")
    for actual, expected in zip(artifacts, setup.SDK_ASSETS):
        profiles.reviewed_artifact(actual, "licence_files")
        if any(actual.get(key) != value for key, value in expected.items()):
            raise sources.VersionError("SDK artifact differs from reviewed layout")
    return artifacts


def verify_runtime(stage, proposal, packages):
    receipt = lifecycle.read_json(stage / "runtime-receipt.json")
    if (receipt.get("schema") != 1 or receipt.get("kind") != "isolated-release-runtime"
            or receipt.get("status") != "RUNTIME_VERIFIED_ONLY"
            or receipt.get("profile_sha256") != proposal["profile_sha256"]
            or receipt.get("python") != "runtime/python.exe"
            or receipt.get("startup_policy") != 1
            or receipt.get("package_inventory_sha256") !=
            lifecycle.fingerprint(packages["package_inventory"])):
        raise sources.VersionError("Runtime receipt differs from approved package profile")
    if staged.package_inventory(stage / "runtime") != receipt.get("runtime_inventory"):
        raise sources.VersionError("Release runtime files differ from recorded inventory")
    if profiles.digest(stage / "runtime/python.exe") != proposal["python_sha256"]:
        raise sources.VersionError("Runtime interpreter differs from approved proposal")
    return receipt


def check_archive(path, artifact):
    info = lifecycle.plain(path)
    if (not stat.S_ISREG(info.st_mode) or info.st_size != artifact["size"]
            or profiles.digest(path) != artifact["sha256"]):
        raise sources.VersionError("SDK cache differs from reviewed bytes: " + path.name)


def verify_notices(directory, artifact):
    for notice in artifact["licence_files"]:
        relative = profiles.relative_path(notice["path"])
        path = directory / relative
        for member in path.parents:
            if member == directory:
                break
            if not stat.S_ISDIR(lifecycle.plain(member).st_mode):
                raise sources.VersionError("SDK notice parent is not a regular directory")
        info = lifecycle.plain(path)
        if (not stat.S_ISREG(info.st_mode) or info.st_size > 16 * 1024**2
                or profiles.digest(path) != notice["sha256"]):
            raise sources.VersionError("SDK licence notice differs from reviewed bytes")


def compiler_path(sdk):
    return "sdk/" + sdk_compatibility.layout(sdk["version"])["compiler"]


def install_legacy_sdk(work, proposal, artifacts):
    """Extract approved pre-1.0 SDK into a private root without setup.cmd."""
    import py7zr

    selected = proposal["sdk"]
    layout = sdk_compatibility.layout(selected["version"])
    folders = []
    for i, artifact in enumerate(artifacts):
        archive = work / "cache" / artifact["file"]
        check_archive(archive, artifact)
        folder = work / ("legacy-extract-" + str(i))
        folder.mkdir()
        with py7zr.SevenZipFile(archive) as source:
            sdk_compatibility.archive_members(source.list())
            source.extractall(folder)
        inventory = staged.package_inventory(folder)
        if selected.get("use_policy") == sdk_compatibility.DIRECT_USE:
            # All upstream files are preserved; this is inventory evidence, not a legal opinion.
            notices = [row for row in inventory if row["kind"] == "file"
                       and any(part.lower().startswith(("license", "licence", "copying", "notice", "copyright"))
                               for part in Path(row["path"]).parts)]
            lifecycle.write_once(work / ("upstream-notices-" + str(i) + ".json"),
                                 {"artifact": artifact["file"], "sha256": artifact["sha256"],
                                  "notice_candidates": notices, "redistribution": "not-reviewed"})
        else:
            verify_notices(folder, artifact)
        folders.append(folder)
    sdk = lifecycle.existing_directory(folders[0] / layout["sdk_root"])
    toolchain = lifecycle.existing_directory(folders[1] / layout["toolchain_directory"])
    if list(folders[0].iterdir()) != [sdk] or list(folders[1].iterdir()) != [toolchain]:
        raise sources.VersionError("Unexpected legacy SDK archive root")
    version = sdk / "sdk_version"
    info = lifecycle.plain(version)
    if not stat.S_ISREG(info.st_mode) or info.st_size > 128 or version.read_text(encoding="utf-8").strip() != selected["version"]:
        raise sources.VersionError("Legacy SDK version differs from reviewed release")
    destination = sdk / layout["toolchain_directory"]
    if destination.exists() or sources.is_link(destination):
        raise sources.VersionError("Unexpected existing legacy toolchain directory")
    toolchain.rename(destination)
    lifecycle.write_once(sdk / ".zew-source-sdk.json", {
        "schema": 1, "kind": "profile-sdk-provisioning", "profile_sha256": proposal["profile_sha256"],
        "release": proposal["release"], "sdk": selected, "firmware_built": False})
    with (sdk / ".zew-sdk-ready").open("x", encoding="utf-8") as marker:
        marker.write("SDK " + selected["version"] + " / " + selected["toolchain"] + "\n")
    result = work / "sdk"
    if result.exists() or sources.is_link(result):
        raise sources.VersionError("Private SDK publication destination exists")
    sdk.rename(result)
    return result


def install_profile_sdk(root, stage, proposal):
    """Internal: stage and proposal must already be verified by the caller."""
    artifacts = reviewed_layout(proposal["sdk"])
    cache = lifecycle.existing_directory(root / sdk_compatibility.cache_relative(proposal["sdk"]["version"]))
    for artifact in artifacts:
        check_archive(cache / artifact["file"], artifact)

    work = stage / "sdk-preparation"
    destination = stage / "sdk"
    if (work.exists() or sources.is_link(work) or destination.exists()
            or sources.is_link(destination) or (stage / "sdk-receipt.json").exists()):
        raise sources.VersionError("SDK preparation already exists; inspect retained evidence")
    if shutil.disk_usage(stage).free < 5 * 1024**3:
        raise sources.VersionError("SDK preparation requires at least 5 GiB free")
    work.mkdir()
    copies = work / "cache"
    copies.mkdir()
    for artifact in artifacts:
        path = copies / artifact["file"]
        shutil.copyfile(cache / artifact["file"], path)
        check_archive(path, artifact)

    if proposal["sdk"]["version"] == sdk_compatibility.CURRENT:
        # The starter installer already implements the reviewed 1.0.1 extraction
        # layout. Run against a freshly reserved private root, not the old SDK.
        # Validate all recorded notices at their original archive paths first.
        import py7zr
        for i, artifact in enumerate(artifacts):
            path = copies / artifact["file"]
            notice_root = work / ("notices-" + str(i))
            notice_root.mkdir()
            with py7zr.SevenZipFile(path) as archive:
                entries = archive.list()
                setup.safe_archive_names(entries)
                targets = [notice["path"] for notice in artifact["licence_files"]]
                names = [entry.filename for entry in entries]
                if any(names.count(target) != 1 for target in targets):
                    raise sources.VersionError("SDK licence inventory is incomplete or ambiguous")
                archive.extract(path=notice_root, targets=targets)
            verify_notices(notice_root, artifact)
        source_receipt = {"schema": 1, "kind": "profile-sdk-provisioning",
                          "profile_sha256": proposal["profile_sha256"],
                          "release": proposal["release"], "sdk": proposal["sdk"],
                          "firmware_built": False}
        result = setup.install_sdk(work, offline=True, source_receipt=source_receipt)
    else:
        result = install_legacy_sdk(work, proposal, artifacts)
    if result != work / "sdk":
        raise sources.VersionError("SDK installer returned unexpected destination")
    inventory = staged.package_inventory(result)
    version = result / "sdk_version"
    compiler = result / sdk_compatibility.layout(proposal["sdk"]["version"])["compiler"]
    if (version.read_text(encoding="utf-8").strip() != proposal["sdk"]["version"]
            or not stat.S_ISREG(lifecycle.plain(compiler).st_mode)):
        raise sources.VersionError("SDK version or compiler layout differs from proposal")
    if destination.exists() or sources.is_link(destination):
        raise sources.VersionError("SDK destination unexpectedly exists")
    result.rename(destination)
    if staged.package_inventory(destination) != inventory:
        raise sources.VersionError("SDK changed during publication")
    receipt = {"schema": 1, "kind": "isolated-release-sdk",
               "status": "SDK_PROVISIONED_ONLY", "profile_sha256": proposal["profile_sha256"],
               "sdk": proposal["sdk"], "sdk_directory": "sdk", "sdk_inventory": inventory,
               "compiler": compiler_path(proposal["sdk"]),
               "compiler_executed": False, "firmware_built": False, "build_ready": False}
    lifecycle.write_once(stage / "sdk-receipt.json", receipt)
    return receipt


def prepare_sdk(root, release, git, approved_profile):
    if not profiles.HEX.fullmatch(approved_profile):
        raise sources.VersionError("Provide exact approved profile SHA-256")
    root = lifecycle.existing_directory(root)
    with lifecycle.lifecycle_lock(root):
        root, workspace = sources.fresh_root(root, release)
        for path in (root / "python", root / "python/python.exe"):
            lifecycle.plain(path)
        proposal = profiles.plan_cached_profile(root, release, git)
        if proposal["profile_sha256"] != approved_profile:
            raise sources.VersionError("Approved profile changed; review again")
        stage = lifecycle.existing_directory(root / (".zew-python-profile-" + approved_profile))
        packages = runtime.verify_stage(stage, proposal)
        verify_runtime(stage, proposal, packages)
        return install_profile_sdk(root, stage, proposal)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--release", required=True)
    parser.add_argument("--git", type=Path, required=True)
    parser.add_argument("--approve-profile", required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(prepare_sdk(args.root, args.release, args.git, args.approve_profile),
                         sort_keys=True))
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
