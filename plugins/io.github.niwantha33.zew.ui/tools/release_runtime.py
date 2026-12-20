#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Materialize a release-specific embedded Python from its reviewed archive.

Offline, explicit approval only. Does not change bootstrap Python, select an
Eclipse runtime, install SDKs, or claim Zephyr build readiness.
"""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import zipfile

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))

import installation_lifecycle as lifecycle
import release_profile_install as staged
import release_profile_lock as profiles
import release_sources as sources

MAX_ZIP = 64 * 1024**2
MAX_UNPACKED = 256 * 1024**2


def extract_runtime(archive_bytes, expected_hash, expected_exe_hash, version, destination):
    """Extract only flat regular embedded-distribution files into a new directory."""
    if (len(archive_bytes) > MAX_ZIP or hashlib.sha256(archive_bytes).hexdigest() != expected_hash
            or not re.fullmatch(r"\d+\.\d+\.\d+", version)):
        raise sources.VersionError("Embedded Python archive identity differs from review")
    stem = "python" + "".join(version.split(".")[:2])
    required = {"python.exe", stem + ".zip", stem + ".dll", stem + "._pth", "LICENSE.txt"}
    with zipfile.ZipFile(io.BytesIO(archive_bytes)) as archive:
        entries = archive.infolist()
        if not 1 <= len(entries) <= 256 or sum(e.file_size for e in entries) > MAX_UNPACKED:
            raise sources.VersionError("Embedded Python archive exceeds limits")
        seen = set()
        for entry in entries:
            name = entry.filename
            mode = stat.S_IFMT(entry.external_attr >> 16)
            if (not re.fullmatch(r"[A-Za-z0-9_-]+(?:\.[A-Za-z0-9_-]+)*", name)
                    or entry.is_dir() or mode not in (0, stat.S_IFREG)
                    or entry.flag_bits & 1 or name.casefold() in seen
                    or name.split(".")[0].upper() in
                    {"CON", "PRN", "AUX", "NUL", *("COM" + str(i) for i in range(1, 10)),
                     *("LPT" + str(i) for i in range(1, 10))}):
                raise sources.VersionError("Unsafe embedded Python archive member")
            seen.add(name.casefold())
        if not required.issubset({entry.filename for entry in entries}):
            raise sources.VersionError("Incomplete embedded Python archive")
        if hashlib.sha256(archive.read("python.exe")).hexdigest() != expected_exe_hash:
            raise sources.VersionError("Embedded interpreter differs from approved proposal")
        destination.mkdir()
        for entry in entries:
            with (destination / entry.filename).open("xb") as out:
                out.write(archive.read(entry))
    # The ZIP startup hook cannot create its own __pycache__. The explicit
    # ._pth keeps environment, registry and user site disabled. Packages
    # are a direct search path, not a site directory processing .pth files.
    hook = Path(__file__).with_name("profile_sitecustomize.py").read_bytes()
    with zipfile.ZipFile(destination / "zew-startup.zip", "x") as archive:
        archive.writestr("sitecustomize.py", hook)
    (destination / (stem + "._pth")).write_text(
        stem + ".zip\n.\nzew-startup.zip\n../packages\nimport site\n", encoding="ascii")
    return destination / "python.exe"


def same_profile(recorded, current):
    """Compare all identity and state fields except advisory cache availability."""
    if not isinstance(recorded, dict) or not isinstance(current, dict):
        return False
    for value in (recorded, current):
        if "uncached_candidates" in value:
            advisory = value["uncached_candidates"]
            if not isinstance(advisory, list) or any(not isinstance(item, str) for item in advisory):
                return False
    if ("uncached_candidates" in recorded) != ("uncached_candidates" in current):
        return False
    return ({key: value for key, value in recorded.items() if key != "uncached_candidates"}
            == {key: value for key, value in current.items() if key != "uncached_candidates"})


def verify_stage(stage, proposal):
    stage = lifecycle.existing_directory(stage)
    receipt = lifecycle.read_json(stage / "receipt.json")
    if (receipt.get("schema") != 1 or receipt.get("kind") != "isolated-python-package-stage"
            or receipt.get("status") != "PACKAGES_STAGED_ONLY"
            or not same_profile(receipt.get("profile"), proposal) or receipt.get("package_directory") != "packages"
            or not isinstance(receipt.get("package_inventory"), list)):
        raise sources.VersionError("Missing exact staged-package inventory; legacy stages need reviewed recovery")
    if staged.package_inventory(stage / "packages") != receipt["package_inventory"]:
        raise sources.VersionError("Staged package files differ from recorded inventory")
    return receipt


def prepare_runtime(root, release, git, approved_profile):
    root = lifecycle.existing_directory(root)
    with lifecycle.lifecycle_lock(root):
        return _prepare_runtime(root, release, git, approved_profile)


def _prepare_runtime(root, release, git, approved_profile):
    if not profiles.HEX.fullmatch(approved_profile):
        raise sources.VersionError("Provide the exact approved profile SHA-256")
    root = lifecycle.existing_directory(root)
    root, workspace = sources.fresh_root(root, release)
    bootstrap = root / "python/python.exe"
    for path in (bootstrap.parent, bootstrap, root / "cache"):
        lifecycle.plain(path)
    proposal = profiles.plan_cached_profile(root, release, git)
    if proposal["profile_sha256"] != approved_profile:
        raise sources.VersionError("Approved profile changed; review again")
    stage = root / (".zew-python-profile-" + approved_profile)
    receipt = verify_stage(stage, proposal)
    catalogue = lifecycle.read_json(Path(__file__).resolve().with_name("setup-lock.json"))
    version = catalogue["python"]
    if version != proposal["python"]:
        raise sources.VersionError("No independently reviewed embedded Python for selected version")
    filename = "python-" + version + "-embed-amd64.zip"
    reviews = [r for r in catalogue["external_artifact_reviews"] if r["artifact"] == filename]
    if (len(reviews) != 1 or reviews[0].get("review") != "approved-build-use"
            or reviews[0].get("mandatory_fees") is not False):
        raise sources.VersionError("No exact reviewed embedded Python archive")
    review = reviews[0]
    # SetupWizard stores this exact reviewed archive under its bootstrap cache name.
    archive = root / "cache/python.zip"
    info = lifecycle.plain(archive)
    if not stat.S_ISREG(info.st_mode) or not 0 < info.st_size <= MAX_ZIP:
        raise sources.VersionError("Invalid cached embedded Python archive")
    with archive.open("rb") as stream:
        data = stream.read(MAX_ZIP + 1)
    if hashlib.sha256(data).hexdigest() != review["sha256"]:
        raise sources.VersionError("Cached embedded Python archive differs from review")
    with zipfile.ZipFile(io.BytesIO(data)) as zipped:
        for notice in review["licence_files"]:
            entry = zipped.getinfo(notice["path"])
            if entry.file_size > 2 * 1024**2 or hashlib.sha256(zipped.read(entry)).hexdigest() != notice["sha256"]:
                raise sources.VersionError("Embedded Python licence differs from review")
    destination = stage / "runtime"
    # No overwrites; failures retain the partial runtime, never publish readiness.
    if destination.exists() or sources.is_link(destination):
        raise sources.VersionError("Runtime already exists; inspect retained evidence")
    python = extract_runtime(data, review["sha256"], proposal["python_sha256"], version, destination)
    stem = "python" + "".join(version.split(".")[:2])
    environment = sources.source_environment(root, workspace, python, git)
    probe = ("import json,sys;print(json.dumps({'path':sys.path,'executable':sys.executable,"
             "'version':'.'.join(map(str,sys.version_info[:3])),'isolated':sys.flags.isolated,"
             "'site_loaded':'site' in sys.modules,'no_bytecode':sys.dont_write_bytecode,"
             "'policy':getattr(sys,'_zew_profile_startup_policy',None),"
             "'no_user_site':sys.flags.no_user_site}))")
    result = subprocess.run([str(python), "-I", "-X", "utf8", "-c", probe],
                            cwd=destination, env=environment, stdin=subprocess.DEVNULL,
                            capture_output=True, text=True, errors="replace", timeout=60)
    if result.returncode or len(result.stdout) > 16384:
        raise sources.VersionError("Isolated interpreter probe failed; runtime retained")
    observed = json.loads(result.stdout)
    expected = [destination / (stem + ".zip"), destination, destination / "zew-startup.zip", stage / "packages"]
    if (list(map(lambda p: Path(p).resolve(), observed["path"])) != [p.resolve() for p in expected]
            or Path(observed["executable"]).resolve() != python.resolve()
            or observed["version"] != version or observed["isolated"] != 1
            or observed["site_loaded"] is not True or observed["no_bytecode"] is not True
            or observed["policy"] != 1 or observed["no_user_site"] != 1):
        raise sources.VersionError("Interpreter isolation probe differs from approved runtime")
    if staged.package_inventory(stage / "packages") != receipt["package_inventory"]:
        raise sources.VersionError("Packages changed during runtime preparation")
    result = {"schema": 1, "kind": "isolated-release-runtime", "status": "RUNTIME_VERIFIED_ONLY",
              "profile_sha256": approved_profile, "python": "runtime/python.exe",
              "python_archive_sha256": review["sha256"], "startup_policy": 1, "runtime_inventory": staged.package_inventory(destination),
              "package_inventory_sha256": lifecycle.fingerprint(receipt["package_inventory"]),
              "build_ready": False, "firmware_built": False, "ide_selected": False}
    lifecycle.write_once(stage / "runtime-receipt.json", result)
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--release", required=True)
    parser.add_argument("--git", type=Path, required=True)
    parser.add_argument("--approve-profile", required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(prepare_runtime(args.root, args.release, args.git, args.approve_profile),
                         sort_keys=True))
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError, zipfile.BadZipFile) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
