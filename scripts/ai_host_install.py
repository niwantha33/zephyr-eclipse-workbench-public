#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""AI01-P04: explicitly reviewed host wheel acquisition and isolated install."""
import argparse
from datetime import date
import hashlib
from importlib import metadata
import json
import os
from pathlib import Path
import platform
import re
import stat
import subprocess
import sys
import time
import uuid
import zipfile

from packaging.markers import default_environment
from packaging.tags import sys_tags
from packaging.utils import canonicalize_name, parse_wheel_filename
from packaging.version import Version

import ai_host_wheel_evidence as host
import ai_source_pins as pins
import linux_wheel_catalogue as wheels

life = wheels.life
REPO = Path(__file__).resolve().parents[1]


def statement(value):
    if not isinstance(value, str) or not value.strip() or len(value) > 2048:
        raise ValueError("Provide a nonempty independent review statement")
    return value


def validate_manifest(manifest, source, tags):
    release = manifest.get("release")
    pins.collect(source, release)
    if (manifest.get("schema") != 1 or manifest.get("kind") != "ai-reviewed-host-manifest"
            or manifest.get("zephyr_commit") != source["zephyr_commit"]
            or manifest.get("manifest_sha256") != source["west_manifest_sha256"]
            or manifest.get("sdk_candidate") != pins.RELEASES[release]
            or not pins.DIGEST.fullmatch(str(manifest.get("host_evidence_sha256", "")))):
        raise ValueError("Reviewed manifest differs from selected source identity")
    statement(manifest.get("reviewer"))
    date.fromisoformat(manifest["review_date"])
    if manifest.get("scope") != "local-cpu-build-use":
        raise ValueError("Only independently reviewed local CPU build use is supported")
    roots, items = manifest["roots"], manifest["wheels"]
    if (not isinstance(roots, list) or not 1 <= len(roots) <= 32
            or any(not isinstance(r, str) or len(r) > 512 for r in roots)
            or not isinstance(items, list) or not 1 <= len(items) <= host.MAX_ROWS):
        raise ValueError("Invalid reviewed wheel manifest")
    seen, total = set(), 0
    for item in items:
        filename = item["file"]
        if not re.fullmatch(r"[A-Za-z0-9_.+-]+\.whl", filename):
            raise ValueError("Unsafe wheel filename")
        name, version, _, wheel_tags = parse_wheel_filename(filename)
        if (item["name"] != name or Version(item["version"]) != version
                or name in seen or name == "pip" or not wheel_tags.intersection(tags)
                or type(item["size"]) is not int or not 0 < item["size"] <= wheels.MAX_WHEEL
                or not pins.DIGEST.fullmatch(item["sha256"])):
            raise ValueError("Invalid, duplicate or incompatible reviewed wheel")
        url = wheels.origin(item["url"], "files.pythonhosted.org")
        if url.path.rsplit("/", 1)[-1] != filename:
            raise ValueError("Wheel URL does not match exact filename")
        if (item.get("review") != "approved-build-use"
                or item.get("mandatory_fees") is not False
                or item.get("cpu_only_reviewed") is not True):
            raise ValueError("Independent local CPU build-use review required")
        statement(item.get("rationale"))
        notices = item.get("license_files")
        if not isinstance(notices, list) or not 1 <= len(notices) <= 256:
            raise ValueError("Record reviewed licence notice identities")
        paths = set()
        for notice in notices:
            path = notice["path"]
            if (not isinstance(path, str) or not path or path in paths
                    or not pins.DIGEST.fullmatch(notice["sha256"])):
                raise ValueError("Invalid reviewed notice identity")
            paths.add(path)
        total += item["size"]
        if total > host.MAX_TOTAL:
            raise ValueError("Reviewed wheel set exceeds total size bound")
        seen.add(name)
    return release


def plan(destination, source_root, source, manifest, tags, environment):
    source_root = life.existing_directory(source_root)
    if not destination.is_absolute() or ".." in destination.parts or os.path.lexists(destination):
        raise ValueError("Choose a new absolute AI installation directory")
    destination = life.existing_directory(destination.parent) / destination.name
    if any(life.overlap(destination, p) for p in (source_root, REPO.resolve(),
                                                   Path(sys.executable).absolute().parent,
                                                   Path(sys.executable).resolve().parent,
                                                   Path(sys.prefix).resolve())):
        raise ValueError("AI environment must be separate from Zephyr and trusted tooling")
    release = validate_manifest(manifest, source, tags)
    try:
        with Path(sys.executable).open("rb") as stream:
            interpreter = hashlib.file_digest(stream, "sha256").hexdigest()
    except OSError as error:
        raise ValueError("Cannot hash the selected Python executable; use a readable native "
                         "Python 3.12+ installation, not a Windows Store execution alias") from error
    return {"schema": 1, "status": "PLAN_ONLY", "destination": str(destination),
            "source_root": str(source_root), "release": release,
            "zephyr_commit": source["zephyr_commit"],
            "manifest_sha256": source["west_manifest_sha256"],
            "sdk_candidate": pins.RELEASES[release],
            "review_manifest_sha256": life.fingerprint(manifest),
            "host_evidence_sha256": manifest["host_evidence_sha256"],
            "marker_environment": environment, "interpreter_sha256": interpreter,
            "wheel_count": len(manifest["wheels"]), "network_required": True,
            "distribution_approved": False, "runtime_qualified": False}


def download(item, destination):
    count = 0
    digest = hashlib.sha256()
    deadline = time.monotonic() + 900
    with wheels.open_exact(item["url"], "files.pythonhosted.org") as response, destination.open("xb") as stream:
        while block := response.read(262144):
            count += len(block)
            if count > item["size"] or time.monotonic() > deadline:
                raise ValueError("Wheel download exceeded reviewed bounds")
            digest.update(block)
            stream.write(block)
    if count != item["size"] or digest.hexdigest() != item["sha256"]:
        raise ValueError("Wheel download differs from independently reviewed identity")


def verify_evidence(manifest, cache, tags, environment):
    request = {"schema": 1, "release": manifest["release"], "roots": manifest["roots"],
               "wheels": manifest["wheels"]}
    report = host.collect(request, cache, tags, environment)
    if life.fingerprint(report) != manifest["host_evidence_sha256"]:
        raise ValueError("Downloaded wheel evidence differs from reviewed evidence")
    graph = report["dependency_graph"]
    if not graph["declared_metadata_closure"] or graph["unused_wheels"]:
        raise ValueError("Require exact closed wheel set without unused candidates")
    by_name = {row["artifact"]["name"]: row for row in report["rows"]}
    for item in manifest["wheels"]:
        row = by_name[item["name"]]
        actual = {(n["path"], n["sha256"]) for n in row["notices"]}
        reviewed = {(n["path"], n["sha256"]) for n in item["license_files"]}
        if (not reviewed.issubset(actual) or row["missing_license_files"]
                or not {(n["path"], n["sha256"]) for n in row["declared_license_files"]}.issubset(reviewed)):
            raise ValueError("Applicable reviewed licence evidence missing")
    return report


def private_environment(root):
    home, temp = root / "home", root / "tmp"
    home.mkdir()
    temp.mkdir()
    env = {"HOME": str(home), "USERPROFILE": str(home), "TMPDIR": str(temp),
           "TMP": str(temp), "TEMP": str(temp), "PIP_CONFIG_FILE": os.devnull,
           "PIP_NO_INDEX": "1", "PYTHONNOUSERSITE": "1", "PYTHONDONTWRITEBYTECODE": "1"}
    if os.name == "nt":
        system = Path(os.environ["SystemRoot"]).resolve(strict=True)
        env.update(SystemRoot=str(system), WINDIR=str(system),
                   PATH=os.pathsep.join((str(system / "System32"), str(system))))
    else:
        env.update(PATH="/usr/bin:/bin", LANG="C.UTF-8")
    return env


def run(argv, cwd, env):
    subprocess.run(list(map(str, argv)), cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                   check=True, timeout=1800, shell=False)


def installed_versions(site):
    # Static metadata only. Do not start the installed interpreter: reviewed
    # wheel .pth files or import hooks could execute at interpreter startup.
    result = {}
    for dist in metadata.distributions(path=[str(site)]):
        name = canonicalize_name(dist.metadata["Name"])
        if name in result:
            raise ValueError("Duplicate installed distribution")
        result[name] = Version(dist.version)
    return result


def install(reviewed_plan, approved, manifest, source_root, source_check, tags, environment):
    root = Path(reviewed_plan["destination"])
    if (life.fingerprint(reviewed_plan) != approved
            or plan(root, source_root, source_check(), manifest, tags, environment) != reviewed_plan):
        raise ValueError("Review and approve the exact current installation plan")
    root.mkdir(exist_ok=False)
    life.write_once(root / "reservation.json", {"schema": 1, "kind": "ai-host-reservation",
                    "reservation": str(uuid.uuid4()), "root": str(root), "plan_sha256": approved})
    life.write_once(root / "plan.json", reviewed_plan)
    life.write_once(root / "review-manifest.json", manifest)
    cache = root / "wheels"
    cache.mkdir()
    for item in manifest["wheels"]:
        download(item, cache / item["file"])
    report = verify_evidence(manifest, cache, tags, environment)
    life.write_once(root / "host-evidence.json", report)
    env = private_environment(root)
    venv = root / "venv"
    run([sys.executable, "-I", "-m", "venv", "--copies", venv], root, env)
    python = venv / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
    site = venv / ("Lib/site-packages" if os.name == "nt" else
                   "lib/python%d.%d/site-packages" % sys.version_info[:2])
    site = life.existing_directory(site)
    if not site.is_relative_to(venv.resolve()) or not stat.S_ISREG(life.plain(python).st_mode):
        raise ValueError("Unexpected virtual environment layout")
    baseline = installed_versions(site)
    if set(baseline) != {"pip"}:
        raise ValueError("Unexpected virtual environment bootstrap distributions")
    # Rehash/reinspect after venv creation and before handing wheels to pip.
    verify_evidence(manifest, cache, tags, environment)
    requirements = root / "requirements.txt"
    with requirements.open("x", encoding="utf-8") as stream:
        for item in manifest["wheels"]:
            stream.write((cache / item["file"]).as_uri() + " --hash=sha256:" + item["sha256"] + "\n")
    run([python, "-I", "-m", "pip", "--isolated", "install", "--no-index",
         "--no-deps", "--only-binary=:all:", "--require-hashes", "--no-cache-dir",
         "--disable-pip-version-check", "--no-compile", "-r", requirements], root, env)
    expected = dict(baseline)
    expected.update({item["name"]: Version(item["version"]) for item in manifest["wheels"]})
    if installed_versions(site) != expected:
        raise ValueError("Installed metadata differs from reviewed wheel set")
    verify_evidence(manifest, cache, tags, environment)
    source = source_check()
    validate_manifest(manifest, source, tags)
    if (source["zephyr_commit"] != reviewed_plan["zephyr_commit"]
            or source["west_manifest_sha256"] != reviewed_plan["manifest_sha256"]):
        raise ValueError("Zephyr source identity changed during installation")
    receipt = {"schema": 1, "kind": "ai-host-installation", "status": "HOST_PACKAGES_INSTALLED_ONLY",
               "plan_sha256": approved, "release": reviewed_plan["release"],
               "host_evidence_sha256": life.fingerprint(report),
               "installed_versions": {k: str(v) for k, v in sorted(expected.items())},
               "host_runtime_tested": False, "runtime_qualified": False,
               "distribution_approved": False, "firmware_built": False, "hardware_tested": False}
    life.write_once(root / "receipt.json", receipt)
    return receipt


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", required=True, type=Path)
    parser.add_argument("--python", required=True, type=Path, help="Selected Zephyr managed Python")
    parser.add_argument("--git", required=True, type=Path)
    parser.add_argument("--destination", required=True, type=Path)
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--approve-plan")
    parser.add_argument("--execute", action="store_true")
    args = parser.parse_args(argv)
    if (sys.platform not in ("win32", "linux") or platform.machine().lower() not in ("x86_64", "amd64")
            or sys.version_info < (3, 12)):
        raise ValueError("Use a trusted Windows/Linux x86-64 Python 3.12+ review interpreter")
    root = life.existing_directory(args.source_root)
    workspace = life.existing_directory(root / "workspace")
    if any(p.is_relative_to(root) for p in (Path(sys.executable).absolute(),
                                            Path(sys.executable).resolve(), Path(sys.prefix).resolve())):
        raise ValueError("Run from independent trusted review Python, not Zephyr Python")
    manifest = host.read_input(args.manifest)
    sys.path.insert(0, str(pins.TOOLS))
    import release_sources as sources

    def source_check():
        return sources.verify_candidate(workspace, args.python, args.git, tool_root=root)

    tags, environment = set(sys_tags()), default_environment()
    proposed = plan(args.destination, root, source_check(), manifest, tags, environment)
    if args.execute:
        return install(proposed, args.approve_plan, manifest, root, source_check, tags, environment)
    if args.approve_plan:
        raise ValueError("--approve-plan requires --execute")
    return dict(proposed, plan_sha256=life.fingerprint(proposed))


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True, indent=2))
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError, zipfile.BadZipFile) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
