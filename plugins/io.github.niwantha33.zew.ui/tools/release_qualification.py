#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Qualify a release-owned profile by compiling a fresh minimal x86 application.

Explicit approval, local sources and reviewed tools only. Does not select an
IDE installation, flash hardware, or claim general board compatibility.
A failed attempt is retained; no success receipt is written.
"""
import argparse
import json
import os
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
import release_sdk as sdk
import release_sources as sources
import setup
from qualification_evidence import elf_machine

BOARD = "qemu_x86/atom"
MAX_CACHE = 8 * 1024**2
MAX_ELF = 64 * 1024**2


def regular(path):
    if not stat.S_ISREG(lifecycle.plain(path).st_mode):
        raise sources.VersionError("Expected regular file: " + str(path))
    return path


def verified_tools(stage, proposal):
    packages = runtime.verify_stage(stage, proposal)
    runtime_receipt = sdk.verify_runtime(stage, proposal, packages)
    sdk.reviewed_layout(proposal["sdk"])
    receipt = lifecycle.read_json(stage / "sdk-receipt.json")
    compiler_path = sdk.compiler_path(proposal["sdk"])
    if (receipt.get("schema") != 1 or receipt.get("kind") != "isolated-release-sdk"
            or receipt.get("status") != "SDK_PROVISIONED_ONLY"
            or receipt.get("profile_sha256") != proposal["profile_sha256"]
            or receipt.get("sdk") != proposal["sdk"]
            or receipt.get("sdk_directory") != "sdk"
            or receipt.get("compiler") != compiler_path):
        raise sources.VersionError("SDK receipt differs from approved release profile")
    if staged.package_inventory(stage / "sdk") != receipt.get("sdk_inventory"):
        raise sources.VersionError("SDK files differ from recorded inventory")
    # Use the real binaries shipped in the reviewed wheels, not entry-point
    # launchers which may embed the bootstrap interpreter's absolute path.
    cmake = regular(stage / "packages/cmake/data/bin/cmake.exe")
    ninja = regular(stage / "packages/ninja/data/bin/ninja.exe")
    python = regular(stage / "runtime/python.exe")
    compiler = regular(stage / compiler_path)
    return {"python": python, "cmake": cmake, "ninja": ninja, "compiler": compiler,
            "sdk": stage / "sdk"}, {
                "packages": lifecycle.fingerprint(packages["package_inventory"]),
                "runtime": lifecycle.fingerprint(runtime_receipt["runtime_inventory"]),
                "sdk": lifecycle.fingerprint(receipt["sdk_inventory"])}


def build_environment(root, workspace, git, tools, attempt, host):
    # An allowlist rather than subtracting a few host settings. In particular
    # do not inherit user credentials, proxies, build flags or tool search paths.
    allowed = {"SYSTEMROOT", "WINDIR", "SYSTEMDRIVE", "COMSPEC", "PATHEXT",
               "NUMBER_OF_PROCESSORS", "PROCESSOR_ARCHITECTURE", "OS"}
    env = sources.source_environment(root, workspace, tools["python"], git,
                                     host={k: v for k, v in host.items() if k.upper() in allowed})
    private_home = attempt / "home"
    temporary = attempt / "tmp"
    private_home.mkdir()
    temporary.mkdir()
    appdata = private_home / "appdata"
    appdata.mkdir()
    env.update(HOME=str(private_home), USERPROFILE=str(private_home),
               APPDATA=str(appdata), LOCALAPPDATA=str(appdata),
               TEMP=str(temporary), TMP=str(temporary), TMPDIR=str(temporary),
               ZEPHYR_BASE=setup.cmake_path(workspace / "zephyr"),
               ZEPHYR_SDK_INSTALL_DIR=setup.cmake_path(tools["sdk"]),
               ZEPHYR_TOOLCHAIN_VARIANT="zephyr")
    extra = [tools["cmake"].parent, tools["ninja"].parent,
             tools["sdk"] / "hosttools/bin", tools["sdk"] / "hosttools/usr/bin"]
    if any(os.pathsep in str(path) for path in extra):
        raise sources.VersionError("Profile tool path contains PATH delimiter")
    env["PATH"] = os.pathsep.join([*map(str, extra), env["PATH"]])
    return setup.offline_environment(env)


def starter(attempt):
    project = attempt / "application"
    project.mkdir()
    (project / "src").mkdir()
    files = {
        "CMakeLists.txt": ("cmake_minimum_required(VERSION 3.20.5)\n"
                           "find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})\n"
                           "project(zew_profile_qualification)\n"
                           "target_sources(app PRIVATE src/main.c)\n"),
        "prj.conf": "# Minimal compile-only qualification\n",
        "src/main.c": ('#include <zephyr/kernel.h>\n#include <zephyr/sys/printk.h>\n'
                       'int main(void) { printk("ZEW qualification\\n"); return 0; }\n')}
    for path, data in files.items():
        (project / path).write_text(data, encoding="utf-8")
    return project, {name: profiles.digest(project / name) for name in files}


def build_command(tools, project, build):
    path = setup.cmake_path
    return [str(tools["python"]), "-I", "-B", "-X", "utf8", "-m", "west", "build",
            "--build-dir", path(build), "--board", BOARD, path(project), "--",
            "-DZEPHYR_MODULES=", "-DCMAKE_FIND_USE_PACKAGE_REGISTRY=FALSE",
            "-DCMAKE_FIND_USE_SYSTEM_PACKAGE_REGISTRY=FALSE",
            "-DCMAKE_MAKE_PROGRAM:FILEPATH=" + path(tools["ninja"]),
            "-DPython3_EXECUTABLE:FILEPATH=" + path(tools["python"])]


def verify_cmake_cache(cache, tools, source):
    regular(cache)
    if cache.stat().st_size > MAX_CACHE:
        raise sources.VersionError("CMake cache exceeds qualification limit")
    wanted = {"CMAKE_C_COMPILER": tools["compiler"], "CMAKE_MAKE_PROGRAM": tools["ninja"],
              "Python3_EXECUTABLE": tools["python"], "CMAKE_COMMAND": tools["cmake"],
              "ZEPHYR_BASE": source}
    found = {}
    for line in cache.read_text(encoding="utf-8").splitlines():
        if "=" not in line or line.startswith(("//", "#")):
            continue
        left, value = line.split("=", 1)
        key = left.split(":", 1)[0]
        if key in wanted:
            if key in found:
                raise sources.VersionError("Ambiguous CMake tool selection: " + key)
            found[key] = value
    for key, expected in wanted.items():
        value = found.get(key)
        if not value or not Path(value).is_absolute() or Path(value).resolve() != expected.resolve():
            raise sources.VersionError("CMake selected a different or unrecorded tool: " + key)
    return found


def firmware_evidence(elf):
    regular(elf)
    size = elf.stat().st_size
    if not 52 <= size <= MAX_ELF:
        raise sources.VersionError("Missing or invalid firmware ELF size")
    try:
        with elf.open("rb") as stream:
            machine = elf_machine(stream, size)
    except ValueError as error:
        raise sources.VersionError(str(error)) from error
    return {"path": "build/zephyr/zephyr.elf", "size": size,
            "sha256": profiles.digest(elf), "elf_machine": machine}


def verify_source(root, workspace, git, proposal, python):
    record = sources.verify_candidate(workspace, python, git, tool_root=root)
    if (record["release"] != proposal["release"]
            or record["zephyr_commit"] != proposal["zephyr_commit"]
            or record["west_manifest_sha256"] != proposal["manifest_sha256"]):
        raise sources.VersionError("Source identity differs from approved release profile")


def qualify(root, release, git, approved_profile):
    if not profiles.HEX.fullmatch(approved_profile):
        raise sources.VersionError("Provide the exact approved profile SHA-256")
    root = lifecycle.existing_directory(root)
    with lifecycle.lifecycle_lock(root):
        return _qualify(root, release, git, approved_profile)


def _qualify(root, release, git, approved_profile):
    root, workspace = sources.fresh_root(root, release)
    bootstrap = root / "python/python.exe"
    for path in (bootstrap.parent, bootstrap):
        lifecycle.plain(path)
    proposal = profiles.plan_cached_profile(root, release, git)
    if proposal["profile_sha256"] != approved_profile:
        raise sources.VersionError("Approved profile changed; review again")
    stage = lifecycle.existing_directory(root / (".zew-python-profile-" + approved_profile))
    tools, inventories = verified_tools(stage, proposal)
    verify_source(root, workspace, git, proposal, tools["python"])
    if shutil.disk_usage(stage).free < 2 * 1024**3:
        raise sources.VersionError("Qualification requires at least 2 GiB free")
    attempt = stage / "build-qualification"
    if attempt.exists() or sources.is_link(attempt):
        raise sources.VersionError("Qualification attempt already exists; inspect retained evidence")
    attempt.mkdir()
    project, application = starter(attempt)
    build = attempt / "build"
    environment = build_environment(root, workspace, git, tools, attempt, os.environ)
    command = build_command(tools, project, build)
    lifecycle.write_once(attempt / "request.json", {"profile_sha256": approved_profile,
                         "board": BOARD, "application": application, "command": command})
    # Stream output to the invoking console; avoid unbounded in-memory logs.
    # Exercise direct script imports before CMake runs any of them.
    setup.run([str(tools["python"]), "-I", str(workspace / "zephyr/scripts/list_boards.py"),
               "--board", "qemu_x86", "--board-root", str(workspace / "zephyr"),
               "--soc-root", str(workspace / "zephyr"), "--cmakeformat", "{NAME};{QUALIFIERS}"],
              workspace, environment, timeout=120)
    setup.run(command, workspace, environment, timeout=1800)
    selected = verify_cmake_cache(build / "CMakeCache.txt", tools, workspace / "zephyr")
    firmware = firmware_evidence(build / "zephyr/zephyr.elf")
    verify_source(root, workspace, git, proposal, tools["python"])
    after_tools, after_inventories = verified_tools(stage, proposal)
    if after_tools != tools or after_inventories != inventories:
        raise sources.VersionError("Release profile changed during qualification")
    if {name: profiles.digest(project / name) for name in application} != application:
        raise sources.VersionError("Qualification application changed during build")
    receipt = {"schema": 1, "kind": "release-compile-qualification",
               "status": "STARTER_FIRMWARE_BUILT", "profile_sha256": approved_profile,
               "release": release, "zephyr_commit": proposal["zephyr_commit"],
               "manifest_sha256": proposal["manifest_sha256"], "board": BOARD,
               "application": application, "tool_inventories": inventories,
               "cmake_selection": selected, "firmware": firmware,
               "firmware_built": True, "build_ready": False,
               "ide_selected": False, "hardware_tested": False,
               "scope": "minimal x86 compile only; external modules disabled"}
    lifecycle.write_once(attempt / "receipt.json", receipt)
    return receipt


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--release", required=True)
    parser.add_argument("--git", type=Path, required=True)
    parser.add_argument("--approve-profile", required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(qualify(args.root, args.release, args.git, args.approve_profile),
                         sort_keys=True))
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
