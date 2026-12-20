#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Stage an explicitly approved exact-release Python package profile offline.

This does not activate the package directory, install an SDK, run firmware
builds or write .zew-ready. The selected managed Python/pip and packaged
catalogue are trusted. Interrupted directories are retained, not overwritten.
"""
import argparse
import importlib.metadata
import json
import os
from pathlib import Path
import shutil
import subprocess
import stat
import sys

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))

from packaging.utils import canonicalize_name
from packaging.version import Version
import installation_lifecycle as lifecycle
import release_profile_lock as profiles
import release_sources as sources



def package_inventory(target):
    """Bounded regular-file evidence; reject links and colon-containing paths."""
    entries, stack, seen, total = [], [target], set(), 0
    def plain(path):
        info = path.lstat()
        if stat.S_ISLNK(info.st_mode) or getattr(info, "st_file_attributes", 0) & 0x400:
            raise sources.VersionError("Linked package content refused")
        return info
    if not stat.S_ISDIR(plain(target).st_mode):
        raise sources.VersionError("Package target must be a regular directory")
    while stack:
        directory = stack.pop()
        for path in directory.iterdir():
            name = path.relative_to(target).as_posix()
            if len(entries) >= 100000 or name.casefold() in seen or ":" in name:
                raise sources.VersionError("Package inventory limit or path collision")
            seen.add(name.casefold())
            info = plain(path)
            if stat.S_ISDIR(info.st_mode):
                entries.append({"path": name, "kind": "directory"})
                stack.append(path)
            elif stat.S_ISREG(info.st_mode) and info.st_nlink == 1:
                total += info.st_size
                if total > 8 * 1024**3:
                    raise sources.VersionError("Installed packages exceed inventory limit")
                digest = profiles.digest(path)
                after = plain(path)
                if (info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns) != (
                        after.st_dev, after.st_ino, after.st_size, after.st_mtime_ns):
                    raise sources.VersionError("Package changed during inventory")
                entries.append({"path": name, "kind": "file", "size": info.st_size,
                                "sha256": digest})
            else:
                raise sources.VersionError("Non-regular or hard-linked package content refused")
    return sorted(entries, key=lambda item: item["path"])


def _install_reviewed(root, proposal, environment):
    """Internal only: caller must recompute and approve the trusted proposal."""
    fingerprint = proposal["profile_sha256"]
    if not profiles.HEX.fullmatch(fingerprint):
        raise sources.VersionError("Invalid profile identity")
    packages = proposal["packages"]
    if not isinstance(packages, list) or not 1 <= len(packages) <= 512:
        raise sources.VersionError("Invalid reviewed package closure")
    cache = root / "cache"
    if sources.is_link(cache) or not cache.is_dir():
        raise sources.VersionError("Invalid reviewed wheel cache")
    records = {}
    filenames = set()
    total = 0
    for item in packages:
        profiles.reviewed_artifact(item, "license_files")
        filename = item["file"]
        name = canonicalize_name(item["name"])
        if (not filename.endswith(".whl") or name in records
                or filename.casefold() in filenames):
            raise sources.VersionError("Duplicate or non-wheel package identity")
        path = cache / filename
        if (sources.is_link(path) or not path.is_file()
                or path.stat().st_size != item["size"]
                or profiles.digest(path) != item["sha256"]):
            raise sources.VersionError("Cached wheel differs from approved bytes: " + filename)
        total += item["size"]
        if total > profiles.MAX_TOTAL:
            raise sources.VersionError("Package closure exceeds byte limit")
        profiles.wheel_metadata(path, item)
        records[name] = item
        filenames.add(filename.casefold())

    # Never overwrite a directory even if an earlier install was interrupted.
    # mkdir(exist_ok=False) is the same-profile exclusive reservation.
    destination = root / (".zew-python-profile-" + fingerprint)
    if sources.is_link(destination) or destination.exists():
        raise sources.VersionError("Profile directory already exists; inspect retained evidence")
    destination.mkdir()
    lifecycle.write_once(destination / ".zew-profile-owner.json",
                         {"schema": 1, "kind": "profile-stage-reservation",
                          "release": proposal["release"], "profile_sha256": fingerprint})
    house = destination / "wheelhouse"
    house.mkdir()
    target = destination / "packages"
    target.mkdir()
    temp = destination / "tmp"
    temp.mkdir()
    requirements = []
    for item in records.values():
        original = cache / item["file"]
        copied = house / item["file"]
        if sources.is_link(original):
            raise sources.VersionError("Linked wheel cache entry refused")
        shutil.copyfile(original, copied)
        if (copied.stat().st_size != item["size"]
                or profiles.digest(copied) != item["sha256"]):
            raise sources.VersionError("Wheel changed during staging")
        profiles.wheel_metadata(copied, item)
        requirements.append(copied.as_uri() + " --hash=sha256:" + item["sha256"])
    request = destination / "requirements.txt"
    request.write_text("\n".join(requirements) + "\n", encoding="utf-8")
    env = {key: value for key, value in environment.items()
           if not key.upper().startswith(("PIP_", "PYTHON", "VIRTUAL_ENV", "CONDA_"))}
    env.update(PIP_CONFIG_FILE=os.devnull, TMP=str(temp), TEMP=str(temp), TMPDIR=str(temp))
    command = [sys.executable, "-I", "-X", "utf8", "-m", "pip", "--isolated",
               "install", "--disable-pip-version-check", "--no-cache-dir",
               "--no-index", "--no-deps", "--only-binary=:all:", "--require-hashes",
               "--ignore-installed", "--no-compile", "--no-warn-script-location",
               "--target", str(target), "-r", str(request)]
    result = subprocess.run(command, cwd=destination, env=env, stdin=subprocess.DEVNULL,
                            capture_output=True, text=True, errors="replace", timeout=600)
    if result.returncode:
        raise sources.VersionError("Offline profile installation failed; directory retained: "
                                   + result.stderr[-1000:])
    # Metadata only: do not import newly installed packages or execute .pth files.
    actual = {}
    for distribution in importlib.metadata.distributions(path=[str(target)]):
        name = canonicalize_name(distribution.metadata["Name"])
        if name in actual:
            raise sources.VersionError("Duplicate installed distribution identity")
        actual[name] = Version(distribution.version)
    expected = {name: Version(item["version"]) for name, item in records.items()}
    if actual != expected:
        raise sources.VersionError("Installed distribution identities differ from approved closure")
    receipt = {"schema": 1, "kind": "isolated-python-package-stage",
               "status": "PACKAGES_STAGED_ONLY", "profile": proposal,
               "package_directory": "packages",
               "package_inventory": package_inventory(target),
               "installed_distributions": {name: str(version) for name, version in sorted(actual.items())},
               "activated": False, "build_ready": False, "firmware_built": False}
    # Exclusive completion marker; no success receipt on a failed install.
    with (destination / "receipt.json").open("x", encoding="utf-8") as stream:
        json.dump(receipt, stream, sort_keys=True, indent=2)
        stream.write("\n")
    return receipt


def install_cached_profile(root, release, git, approved_profile):
    root = lifecycle.existing_directory(root)
    with lifecycle.lifecycle_lock(root):
        return _install_cached_profile(root, release, git, approved_profile)


def _install_cached_profile(root, release, git, approved_profile):
    """Explicit approval binds a fresh trusted proposal, not caller-supplied wheel URLs."""
    if not profiles.HEX.fullmatch(approved_profile):
        raise sources.VersionError("Provide the exact reviewed profile SHA-256")
    root, workspace = sources.fresh_root(root, release)
    python = root / "python/python.exe"
    if sources.is_link(python) or sources.is_link(python.parent):
        raise sources.VersionError("Linked managed Python refused")
    proposal = profiles.plan_cached_profile(root, release, git)
    if proposal["profile_sha256"] != approved_profile:
        raise sources.VersionError("Approved profile changed; review the fresh proposal")
    environment = sources.source_environment(root, workspace, python, git)
    sources.fresh_root(root, release)
    return _install_reviewed(root, proposal, environment)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--release", required=True)
    parser.add_argument("--git", type=Path, required=True)
    parser.add_argument("--approve-profile", required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(install_cached_profile(args.root, args.release, args.git,
                                                args.approve_profile), sort_keys=True))
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
