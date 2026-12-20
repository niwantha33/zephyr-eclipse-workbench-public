#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Run the existing full core regression suite from a fresh local Git clone."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SHA = re.compile(r"[0-9a-f]{40}|[0-9a-f]{64}")


def digest(path):
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(65536), b""):
            result.update(block)
    return result.hexdigest()


def git_environment():
    env = {k: v for k, v in os.environ.items() if not k.upper().startswith("GIT_")}
    env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull,
               GIT_CONFIG_SYSTEM=os.devnull, GIT_ALLOW_PROTOCOL="file",
               GIT_TERMINAL_PROMPT="0", GIT_NO_LAZY_FETCH="1")
    return env


def qualify(source, output):
    source = source.resolve(strict=True)
    output = output.resolve()
    if output == source or source in output.parents:
        raise ValueError("Choose a new receipt directory outside the source checkout")
    git = shutil.which("git")
    if not git:
        raise ValueError("Git is required")
    git = str(Path(git).resolve(strict=True))
    output.mkdir(exist_ok=False)
    log = output / "regression.log"
    report = {"schema": "zew-eco-local-regression-v1", "commit": None,
              "host": platform.system(), "python": platform.python_version(),
              "core_suite": "NOT_RUN", "status": "BLOCKED",
              "ci": "NOT_RUN", "p2": "NOT_RUN", "installed_ui": "NOT_RUN",
              "native_firmware": "NOT_RUN", "hardware": "NOT_RUN"}
    env = git_environment()

    def query(repo, *args):
        return subprocess.run([git, "-C", str(repo), *args], env=env,
                              stdin=subprocess.DEVNULL, capture_output=True,
                              text=True, encoding="utf-8", timeout=30, check=True).stdout.strip()

    try:
        with log.open("xb") as stream:
            head = query(source, "rev-parse", "--verify", "HEAD^{commit}")
            if not SHA.fullmatch(head):
                raise ValueError("Invalid source commit")
            report["commit"] = head
            with tempfile.TemporaryDirectory(prefix="zew-eco-regression-") as temp:
                checkout = Path(temp) / "checkout"
                subprocess.run([git, "clone", "--no-local", "--no-checkout", "--",
                                str(source), str(checkout)], env=env, stdin=subprocess.DEVNULL,
                               stdout=stream, stderr=subprocess.STDOUT, timeout=180, check=True)
                subprocess.run([git, "-C", str(checkout), "-c", "core.autocrlf=false",
                                "checkout", "--detach", head], env=env, stdin=subprocess.DEVNULL,
                               stdout=stream, stderr=subprocess.STDOUT, timeout=180, check=True)
                if query(checkout, "rev-parse", "HEAD") != head or query(
                        checkout, "status", "--porcelain", "--untracked-files=no"):
                    raise ValueError("Fresh checkout identity differs")
                if (checkout / "build-core-tests").exists():
                    raise ValueError("Committed tree contains stale core output")
                test_env = dict(env)
                for key in list(test_env):
                    if key.upper() in {"PYTHONHOME", "PYTHONPATH", "CLASSPATH",
                                       "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS"}:
                        del test_env[key]
                test_env["PYTHONDONTWRITEBYTECODE"] = "1"
                result = subprocess.run([sys.executable, "-B", "scripts/test_core.py"],
                                        cwd=checkout, env=test_env, stdin=subprocess.DEVNULL,
                                        stdout=stream, stderr=subprocess.STDOUT, timeout=1800)
                report["core_exit_code"] = result.returncode
                report["core_suite"] = "PASS" if result.returncode == 0 else "FAIL"
                if query(checkout, "rev-parse", "HEAD") != head or query(
                        checkout, "status", "--porcelain", "--untracked-files=no"):
                    report["core_suite"] = "INVALIDATED"
                    raise ValueError("Tracked checkout changed during regression")
                report["status"] = "CORE_PASS_ONLY" if result.returncode == 0 else "CORE_FAILED"
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        report["error_type"] = type(error).__name__
        if report["status"] == "CORE_PASS_ONLY":
            report["status"] = "BLOCKED"
    report["log_sha256"] = digest(log)
    (output / "receipt.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n",
                                         encoding="utf-8")
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True,
                        help="New local receipt directory outside the checkout")
    args = parser.parse_args()
    try:
        report = qualify(ROOT, args.output)
    except (ValueError, OSError) as error:
        parser.exit(2, "Qualification blocked: " + str(error) + "\n")
    print(json.dumps(report, indent=2, sort_keys=True))
    return 0 if report["status"] == "CORE_PASS_ONLY" else 1


if __name__ == "__main__":
    raise SystemExit(main())
