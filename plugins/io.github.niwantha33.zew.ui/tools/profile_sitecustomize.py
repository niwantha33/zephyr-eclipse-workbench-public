# SPDX-License-Identifier: Apache-2.0
"""Trusted startup policy for a profile-owned embedded Python.

Loaded from a dedicated ZIP on the explicit ._pth, not from package .pth
files. Keep the runtime byte-stable and permit only direct Zephyr scripts
to import siblings in their own managed script directory.
"""
import sys

# Set before importing anything else. Zip imports don't write a .pyc for
# sitecustomize itself, including invocations without -B.
sys.dont_write_bytecode = True

from pathlib import Path
import re


def plain_chain(path, root):
    for member in (path, *path.parents):
        if member == root:
            return True
        if member.is_symlink() or getattr(member, "is_junction", lambda: False)():
            return False
    return False


def configure():
    runtime = Path(sys.executable).absolute().parent
    stage = runtime.parent
    if (runtime.name != "runtime"
            or not re.fullmatch(r"\.zew-python-profile-[0-9a-f]{64}", stage.name)):
        raise RuntimeError("Not a profile-owned interpreter")
    root = stage.parent
    if not plain_chain(runtime, root):
        raise RuntimeError("Linked profile runtime refused")
    scripts = root / "workspace/zephyr/scripts"
    if sys.argv and sys.argv[0] not in ("", "-c", "-m", "-"):
        script = Path(sys.argv[0]).absolute()
        if (script.suffix == ".py" and script.is_file()
                and script.is_relative_to(scripts)
                and plain_chain(script, root)
                and script.resolve().is_relative_to(scripts.resolve())):
            # Preserve the reviewed runtime/stdlib paths ahead of sibling
            # imports so the source directory cannot shadow startup policy.
            directory = str(script.parent)
            if directory not in sys.path:
                sys.path.append(directory)
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="backslashreplace")
    sys._zew_profile_startup_policy = 1


configure()
