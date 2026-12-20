# SPDX-License-Identifier: Apache-2.0
"""Local host regression orchestration; never a public-release approval.

Run in a fresh disposable checkout with dependencies already installed.
The CLI stage installs only the local package in a temporary directory.
No firmware flash, publication or dependency acquisition is invoked.
Existing regression scripts retain their normal behavior.
"""
import argparse
import json
from pathlib import Path
import platform
import re
import subprocess
import sys
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]


def git(root, *args):
    return subprocess.check_output(
        ["git", "--no-replace-objects", "-C", str(root), *args],
        stderr=subprocess.PIPE, timeout=30)


def head(root):
    value = git(root, "rev-parse", "--verify", "HEAD^{commit}").decode().strip()
    if not re.fullmatch(r"[0-9a-f]{40}", value):
        raise ValueError("Invalid source commit")
    return value


def plan(package):
    return [
        ("ci-policy", [("scripts/ci_evidence.py", "audit")], 120),
        ("ci-regressions", [("-m", "unittest", "discover", "-s", "tests/ci")], 120),
        ("python-contracts", [("scripts/qualify_cli_local.py",)], 600),
        ("core-and-tools", [("scripts/test_core.py",)], 2400),
        ("smart-completion", [("scripts/test_smart_completion.py",)], 120),
        ("live-trace-guard", [("scripts/test_live_trace_stub.py",)], 60),
        ("workflow-definition", [("scripts/test_workflow_definition.py",)], 120),
        ("cli-package", [("scripts/package_cli.py", "--output", str(package)),
                         (str(package), "--version")], 120),
    ]


def execute_stage(root, name, commands, timeout):
    start = time.monotonic()
    result = {"stage": name, "status": "PASS", "exit_code": 0}
    for args in commands:
        try:
            child = subprocess.run([sys.executable, *args], cwd=root,
                                   stdin=subprocess.DEVNULL, timeout=timeout)
            if child.returncode:
                result.update(status="FAIL", exit_code=child.returncode)
                break
        except subprocess.TimeoutExpired:
            result.update(status="TIMEOUT", exit_code=None)
            break
        except OSError:
            result.update(status="NOT_RUN", exit_code=None)
            break
    result["elapsed_seconds"] = round(time.monotonic() - start, 3)
    return result


def preflight():
    if sys.version_info < (3, 12):
        raise ValueError("Host qualification requires Python 3.12 or newer")
    try:
        with Path(sys.executable).open("rb") as stream:
            if not stream.read(1):
                raise OSError("empty executable")
    except OSError as error:
        raise ValueError("Python executable is unreadable; use a native python.org Python "
                         "installation or its external virtual environment, not a Store alias") from error
    check = subprocess.run([sys.executable, "-I", "-c",
                            "import pip, setuptools, wheel, pytest, yaml, west, kconfiglib, jsonschema, packaging"],
                           stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=30)
    if check.returncode:
        raise ValueError("Isolated Python prerequisites missing: install pip, setuptools, wheel, "
                         "pytest, PyYAML, west, kconfiglib, jsonschema and packaging in an external venv")
    

def qualify(root, output):
    root = root.resolve()
    output = output.resolve()
    if output.is_relative_to(root) or output.exists():
        raise ValueError("Choose a new receipt outside the checkout")
    commit = head(root)
    if git(root, "status", "--porcelain", "--untracked-files=all", "--ignored=matching"):
        raise ValueError("Use a fresh checkout, without generated or modified files")
    if git(root, "for-each-ref", "refs/replace/"):
        raise ValueError("Replacement refs not supported")
    preflight()
    with tempfile.TemporaryDirectory(prefix="zew-host-qualification-") as tmp:
        stages = [execute_stage(root, *stage)
                  for stage in plan(Path(tmp) / "zew.pyz")]
    unchanged = (head(root) == commit and not git(
        root, "status", "--porcelain", "--untracked-files=no"))
    passed = unchanged and all(s["status"] == "PASS" for s in stages)
    report = {
        "schema": "zew-local-host-qualification-v1",
        "commit": commit,
        "python": platform.python_version(),
        "os": platform.system(),
        "tracked_source_unchanged": unchanged,
        "host_regression": "PASS" if passed else "INCOMPLETE_OR_FAILED",
        "stages": stages,
        "tycho_p2": "NOT_RUN",
        "installed_eclipse": "NOT_RUN",
        "native_linker_matrix": "NOT_RUN",
        "firmware_matrix": "NOT_RUN",
        "security_scans": "NOT_RUN",
        "physical_hardware": "NOT_RUN",
        "release_qualification": "NOT_QUALIFIED",
    }
    with output.open("x", encoding="utf-8") as stream:
        json.dump(report, stream, indent=2)
        stream.write("\n")
    print("Local host regression:", report["host_regression"])
    return 0 if passed else 1


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        return qualify(ROOT, args.output)
    except ValueError as error:
        print("Local qualification unavailable: " + str(error), file=sys.stderr)
        return 2
    except (OSError, subprocess.SubprocessError) as error:
        print("Local qualification unavailable: " + type(error).__name__ +
              "; inspect local filesystem, Git and Python prerequisites", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
