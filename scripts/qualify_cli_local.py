# SPDX-License-Identifier: Apache-2.0
"""Exercise the real CLI distribution without modifying the candidate checkout.

Install only the local package into a temporary target using an already
provisioned build backend. No index, dependency resolution or global install.
"""
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def qualify(root):
    with tempfile.TemporaryDirectory(prefix="zew-cli-contract-") as tmp:
        work = Path(tmp)
        source = work / "source"
        source.mkdir()
        for name in ("pyproject.toml", "README.md", "LICENSE"):
            shutil.copyfile(root / name, source / name)
        shutil.copytree(root / "zew_evidence", source / "zew_evidence",
                        ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
        target = work / "installed"
        # Build the package from candidate bytes outside its Git worktree.
        command = [sys.executable, "-I", "-m", "pip", "--isolated", "install",
                   "--no-index", "--no-deps", "--no-build-isolation",
                   "--disable-pip-version-check", "--no-cache-dir",
                   "--target", str(target), str(source)]
        result = subprocess.run(command, cwd=work, stdin=subprocess.DEVNULL,
                                timeout=180)
        if result.returncode:
            return result.returncode
        env = dict(os.environ, PYTHONPATH=str(target), PYTHONUTF8="1")
        return subprocess.run([sys.executable, "-m", "pytest", "-q", "tests/pytest"],
                              cwd=root, env=env, stdin=subprocess.DEVNULL,
                              timeout=300).returncode


if __name__ == "__main__":
    raise SystemExit(qualify(ROOT))
