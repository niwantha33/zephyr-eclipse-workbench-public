#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Compile the actual VSD generator output in the existing pinned Windows CI workspace.
No flashing, debugger, or physical target operations.
"""
from __future__ import annotations

import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import subprocess

from windows_firmware_matrix import run, select_target

REPO = Path(__file__).resolve().parents[1]
PIN = "684c9e8f32e4373a21098559f748f06915f950c9"


def sha(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def build(root: Path, output: Path) -> None:
    if os.name != "nt":
        raise ValueError("Use the existing native Windows managed CI workspace.")
    root = root.resolve(strict=True)
    workspace = root / "workspace"
    zephyr = workspace / "zephyr"
    git = root / "git/cmd/git.exe"
    python = root / "python/python.exe"
    if not (root / ".zew-ready").is_file():
        raise ValueError("Managed environment is not ready.")
    head = subprocess.check_output([str(git), "-C", str(zephyr), "rev-parse", "HEAD"],
                                   text=True, timeout=15).strip()
    if head != PIN:
        raise ValueError("Unexpected Zephyr revision: " + head)
    if subprocess.check_output([str(git), "-C", str(zephyr), "status", "--porcelain"],
                               text=True, timeout=30).strip():
        raise ValueError("Expected clean pinned Zephyr before trace patching.")
    spec = importlib.util.spec_from_file_location("zew_vsd_setup", root / "installer/setup.py")
    installer = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(installer)
    lock = json.loads((root / "installer/setup-lock.json").read_text(encoding="utf-8"))
    cmake = installer.installed_executable(root, lock, "cmake")
    ninja = installer.installed_executable(root, lock, "ninja")
    env = installer.managed_environment(root, cmake, ninja, git, dict(os.environ), root / "sdk")
    env.update(ZEPHYR_BASE=zephyr.as_posix(), ZEPHYR_TOOLCHAIN_VARIANT="zephyr",
               ZEPHYR_SDK_INSTALL_DIR=(root / "sdk").as_posix(), PYTHONUTF8="1",
               PYTHONIOENCODING="utf-8", GIT_TERMINAL_PROMPT="0")
    catalog = run([python, root / "installer/hardware_catalog.py", "--zephyr", zephyr],
                  root, env, capture=True)
    rows = [line.split("\t") for line in catalog.splitlines() if len(line.split("\t")) == 7]
    board = select_target(rows, "nucleo_f446re", "stm32f446xx")
    app = root / "vsd-ci-generated"
    java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe"
    run([java, "-cp", REPO / "build-core-tests", "VisualSystemFirmwareProbe", app], root, env, timeout=60)
    inputs = {name: sha(app / name) for name in ("CMakeLists.txt", "prj.conf", "main.c",
                                                 "zew_system.c", "zew_system.h", "design.zewsystem")}
    build_dir = app / "build"
    run([python, root / "installer/board_dependencies.py", "--root", root, "--sdk", root / "sdk",
         "--workspace", workspace, "--git", git, "--board", board, "--application", app], workspace, env)
    run([python, "-m", "west", "build", "--cmake-only", "-b", board, "-d", build_dir, app, "--",
         "-DCMAKE_EXPORT_COMPILE_COMMANDS=ON",
         "-DCMAKE_MAKE_PROGRAM:FILEPATH=" + ninja.as_posix(),
         "-DPython3_EXECUTABLE:FILEPATH=" + python.as_posix()], workspace, env, timeout=600)
    run([python, "-m", "west", "build", "-d", build_dir], workspace, env, timeout=900)
    for name, digest in inputs.items():
        if sha(app / name) != digest:
            raise ValueError("Generated input changed during build: " + name)
    config = build_dir / "zephyr/.config"
    config_text = config.read_text(encoding="utf-8")
    for expected in ("CONFIG_MULTITHREADING=y", "CONFIG_EVENTS=y",
                     "CONFIG_NUM_COOP_PRIORITIES=16", "CONFIG_NUM_PREEMPT_PRIORITIES=15"):
        if expected not in config_text.splitlines():
            raise ValueError("Missing generated Kconfig evidence: " + expected)
    elf = build_dir / "zephyr/zephyr.elf"
    if not elf.is_file() or elf.stat().st_size < 1024:
        raise ValueError("No linked Zephyr ELF.")
    commands = json.loads((build_dir / "compile_commands.json").read_text(encoding="utf-8"))
    if not any(Path(entry["file"]).name == "zew_system.c" for entry in commands):
        raise ValueError("Generator source missing from configured compile commands.")
    receipt = {"schema": "zew-vsd-generated-build-v1", "board": board, "zephyr_commit": head,
               "workbench_commit": os.environ.get("GITHUB_SHA", "local"),
               "inputs_sha256": inputs, "elf_sha256": sha(elf), "config_sha256": sha(config),
               "build": "PASS", "hardware_verified": False, "runtime_verified": False}
    output.write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print("VSD_GENERATED_BUILD_PASS:", board, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    build(args.root, args.output)
