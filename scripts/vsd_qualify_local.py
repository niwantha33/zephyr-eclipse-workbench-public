#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Run the actual VSD JUnit suite offline, independently of Tycho and GitHub Actions.

Requires JDK 21+ and locally available JUnit 4.13.2/Hamcrest 1.3 jars.
No dependency downloads, firmware builds, flash operations or CI gate changes.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CORE = "plugins/io.github.niwantha33.zew.core/src/io/github/niwantha33/zew/core"
TESTS = "tests/tycho/io.github.niwantha33.zew.core.tests/src/io/github/niwantha33/zew/core/tests"
PACKAGE = "io.github.niwantha33.zew.core.tests."
REQUIRED_CORE = {
    "VisualBehaviorModel", "VisualEngineeringReport", "VisualResourceAnalysis",
    "VisualRuntimeOverlay", "VisualSchedulingAnalysis", "VisualSourceImporter",
    "VisualSystemGenerator", "VisualSystemModel", "VisualSchedulingTimeline",
    "VisualSystemRegenerator",
}
REQUIRED_TESTS = {
    "VisualBehaviorModelTest", "VisualEngineeringReportTest", "VisualResourceAnalysisTest",
    "VisualResourceSettingsTest", "VisualRuntimeOverlayTest", "VisualSchedulingAnalysisTest",
    "VisualSourceImporterTest", "VisualSystemGeneratorTest", "VisualSystemModelTest",
    "VisualThreadSettingsTest", "VisualSystemIntegrationTest", "VisualSchedulingTimelineTest",
    "VisualSystemRegeneratorTest",
}
MIN_TESTS = 69


def digest(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def discover(root: Path) -> tuple[list[Path], list[Path]]:
    core = sorted((root / CORE).glob("Visual*.java"))
    tests = sorted((root / TESTS).glob("Visual*Test.java"))
    for paths, required in ((core, REQUIRED_CORE), (tests, REQUIRED_TESTS)):
        missing = required - {p.stem for p in paths}
        if missing:
            raise ValueError("Missing qualification sources: " + ", ".join(sorted(missing)))
    return core, tests


def java_tool(name: str, home: Path | None) -> Path:
    if home:
        path = home / "bin" / (name + (".exe" if os.name == "nt" else ""))
    else:
        found = shutil.which(name)
        if not found:
            raise ValueError("JDK tool not found: " + name)
        path = Path(found)
    if not path.is_file():
        raise ValueError("JDK tool not found: " + str(path))
    return path.resolve()


def local_jar(explicit: Path | None, default: Path) -> Path:
    path = (explicit or default).expanduser().resolve()
    if not path.is_file():
        raise ValueError("Local JUnit dependency not found: " + str(path)
                         + "; supply the corresponding --junit-jar or --hamcrest-jar path.")
    return path


def check_junit_result(code: int, output: str) -> int:
    # Standard JUnitCore text summary, not a guessed success from exit status alone.
    matches = re.findall(r"(?m)^OK \((\d+) tests?\)\s*$", output)
    if code != 0 or len(matches) != 1 or int(matches[0]) < MIN_TESTS:
        raise ValueError("JUnit failed or did not execute the required VSD regression suite.")
    return int(matches[0])


def run(command: list[str], cwd: Path, timeout: int) -> subprocess.CompletedProcess:
    result = subprocess.run(command, cwd=cwd, stdin=subprocess.DEVNULL,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            encoding="utf-8", errors="replace", timeout=timeout)
    print(result.stdout, end="" if result.stdout.endswith("\n") else "\n", flush=True)
    return result


def qualify(root: Path, output: Path, home: Path | None, junit: Path, hamcrest: Path) -> None:
    if output.exists():
        raise ValueError("Receipt already exists; choose a new output path.")
    core, tests = discover(root)
    inputs = {str(p.relative_to(root)).replace(os.sep, "/"): digest(p) for p in core + tests}
    deps = {"junit": digest(junit), "hamcrest": digest(hamcrest)}
    javac = java_tool("javac", home)
    java = java_tool("java", home)
    revision = run(["git", "rev-parse", "HEAD"], root, 15)
    if revision.returncode or not re.fullmatch(r"[0-9a-f]{40,64}", revision.stdout.strip()):
        raise ValueError("Cannot establish local source commit.")
    status = run(["git", "status", "--porcelain", "--untracked-files=no"], root, 15)
    if status.returncode:
        raise ValueError("Cannot inspect tracked worktree status.")
    version = run([str(java), "-version"], root, 15)
    compiler_version = run([str(javac), "-version"], root, 15)
    if version.returncode or compiler_version.returncode:
        raise ValueError("Cannot establish JDK versions.")
    with tempfile.TemporaryDirectory(prefix="zew-vsd-local-") as directory:
        classes = Path(directory)
        cp = os.pathsep.join((str(junit), str(hamcrest)))
        compiled = run([str(javac), "--release", "21", "-encoding", "UTF-8",
                        "-cp", cp, "-d", str(classes), *map(str, core + tests)], root, 120)
        if compiled.returncode:
            raise ValueError("VSD core or test compilation failed.")
        executed = run([str(java), "-Dfile.encoding=UTF-8", "-cp", os.pathsep.join((str(classes), cp)),
                        "org.junit.runner.JUnitCore", *[PACKAGE + p.stem for p in tests]], root, 120)
        count = check_junit_result(executed.returncode, executed.stdout)
    if discover(root) != (core, tests) or any(digest(root / name) != sha for name, sha in inputs.items()):
        raise ValueError("VSD input files changed during qualification.")
    if deps != {"junit": digest(junit), "hamcrest": digest(hamcrest)}:
        raise ValueError("JUnit dependency changed during qualification.")
    final_head = run(["git", "rev-parse", "HEAD"], root, 15)
    if final_head.returncode or final_head.stdout.strip() != revision.stdout.strip():
        raise ValueError("Checkout changed during qualification.")
    receipt = {
        "schema": "zew-vsd-local-core-qualification-v1",
        "commit": revision.stdout.strip(),
        "tracked_worktree_dirty_at_start": bool(status.stdout.strip()),
        "java_version": version.stdout.strip(),
        "javac_version": compiler_version.stdout.strip(),
        "source_sha256": inputs,
        "dependency_sha256": deps,
        "test_classes": [p.stem for p in tests],
        "tests_executed": count,
        "core_result": "PASS",
        "tycho_qualification": "NOT_RUN",
        "installed_ui": "NOT_RUN",
        "zephyr_firmware_build": "NOT_RUN",
        "physical_hardware": "NOT_RUN",
        "release_qualification": "NOT_QUALIFIED",
    }
    # Exclusive creation: no old success receipt can be silently replaced.
    with output.open("x", encoding="utf-8") as stream:
        json.dump(receipt, stream, indent=2)
        stream.write("\n")
    print(f"VSD_LOCAL_CORE_PASS: {count} tests; receipt: {output}", flush=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path,
                        default=Path(os.environ["JAVA_HOME"]) if os.environ.get("JAVA_HOME") else None)
    parser.add_argument("--junit-jar", type=Path)
    parser.add_argument("--hamcrest-jar", type=Path)
    parser.add_argument("--maven-cache", type=Path, default=Path.home() / ".m2/repository")
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    try:
        junit = local_jar(args.junit_jar, args.maven_cache / "junit/junit/4.13.2/junit-4.13.2.jar")
        hamcrest = local_jar(args.hamcrest_jar, args.maven_cache / "org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar")
        qualify(ROOT, args.output.resolve(), args.java_home, junit, hamcrest)
    except (OSError, ValueError, subprocess.TimeoutExpired) as exc:
        parser.exit(1, f"VSD_LOCAL_CORE_FAILED: {exc}\n")


if __name__ == "__main__":
    main()
