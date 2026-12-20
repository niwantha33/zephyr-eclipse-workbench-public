# SPDX-License-Identifier: Apache-2.0
"""Bounded Linux inventory for qualification and reversible maintenance."""
import hashlib
import os
from pathlib import Path
import re
import stat
import sys

TOOLS = Path(__file__).resolve().parents[1] / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import installation_lifecycle as life

DIRECTORIES = {"python", "git", "cache", "workspace", "home", "tmp"}
FILES = {".zew-managed", ".zew-root-owner.json", "install-request.json",
         "bootstrap-requirements.txt", "profile-request.json", "profile-resolution.json"}
PROFILE = re.compile(r"\.zew-linux-profile-([0-9a-f]{64})")
SOURCE_STAGE = re.compile(r"\.zew-source-stage-[A-Za-z0-9_-]+")


def inventory(root, *, managed=False):
    """Inventory without following links; reject external links/mounts.

    For maintenance, refuse unexpected root members and embedded Eclipse
    projects. No claim of machine-wide project discovery is made.
    """
    root = life.existing_directory(root)
    device = root.stat().st_dev
    entries = []
    total = 0

    def walk_error(error):
        raise error

    for folder, dirs, files in os.walk(root, followlinks=False, onerror=walk_error):
        for name in sorted(dirs + files):
            path = Path(folder) / name
            info = path.lstat()
            relative = path.relative_to(root).as_posix()
            if info.st_dev != device or os.path.ismount(path):
                raise ValueError("Mounted installation member refused: " + relative)
            if managed:
                if name == ".project" or relative.startswith("projects/"):
                    raise ValueError("Embedded project must be relocated before maintenance")
                if path.parent == root:
                    is_dir = stat.S_ISDIR(info.st_mode)
                    if (is_dir and name not in DIRECTORIES
                            and not PROFILE.fullmatch(name) and not SOURCE_STAGE.fullmatch(name)):
                        raise ValueError("Unexpected installation directory: " + name)
                    if not is_dir and (name not in FILES or not stat.S_ISREG(info.st_mode)):
                        raise ValueError("Unexpected installation file: " + name)
            row = {"path": relative, "mode": stat.S_IMODE(info.st_mode)}
            if stat.S_ISLNK(info.st_mode):
                target = os.readlink(path)
                try:
                    actual = path.resolve(strict=True)
                except (OSError, RuntimeError) as error:
                    raise ValueError("Invalid installation link: " + relative) from error
                if os.path.isabs(target) or not actual.is_relative_to(root):
                    raise ValueError("External or invalid installation link: " + relative)
                row.update(kind="link", target=target)
            elif stat.S_ISDIR(info.st_mode):
                row["kind"] = "directory"
            elif stat.S_ISREG(info.st_mode) and info.st_nlink == 1:
                total += info.st_size
                if total > life.MAX_BYTES:
                    raise ValueError("Installation inventory exceeds byte limit")
                with path.open("rb") as stream:
                    checksum = hashlib.file_digest(stream, "sha256").hexdigest()
                row.update(kind="file", size=info.st_size, sha256=checksum)
                after = path.lstat()
                if (info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns, info.st_mode) != (
                        after.st_dev, after.st_ino, after.st_size, after.st_mtime_ns, after.st_mode):
                    raise ValueError("Installation changed during inventory")
            else:
                raise ValueError("Unsupported installation member: " + relative)
            entries.append(row)
            if len(entries) > life.MAX_ENTRIES:
                raise ValueError("Installation inventory exceeds bound")
    return {"bytes": total, "entries": sorted(entries, key=lambda row: row["path"])}


def snapshot(root):
    # Preserve the original compile-only matrix fingerprint format.
    return life.fingerprint(inventory(root)["entries"])
