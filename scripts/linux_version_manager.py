#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Native Linux x86-64 source/profile installation and compile qualification.

Requires a trusted host Python (3.12+, pip, packaging, PyYAML, venv),
distro Git and native utilities, plus explicitly reviewed Linux wheel records.
No system installation, global PATH edits, unreviewed wheel fallback or flash.
The existing Windows installer and Eclipse registration path are unchanged.
"""
import argparse
import json
import os
from pathlib import Path
import platform
import shutil
import stat
import subprocess
import sys
import venv
import uuid

import linux_sdk

REPO = Path(__file__).resolve().parents[1]
TOOLS = REPO / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import installation_lifecycle as life

RELEASES = {"v3.7.0": "0.16.8", "v4.3.0": "0.17.4", "v4.5.0": "1.0.1"}
BOARD = "qemu_x86/atom"


def plan(root, release, catalogue):
    if release not in RELEASES:
        raise ValueError("Select an exact supported Linux release")
    if not root.is_absolute() or ".." in root.parts or os.path.lexists(root):
        raise ValueError("Choose a new absolute installation root")
    root = life.existing_directory(root.parent) / root.name
    if life.overlap(root, REPO.resolve()):
        raise ValueError("Installation must be outside the checkout")
    if not catalogue.is_absolute() or life.overlap(root, catalogue.resolve()):
        raise ValueError("Catalogue must be external to the installation")
    info = life.plain(catalogue)
    if not stat.S_ISREG(info.st_mode) or not 0 < info.st_size <= 4 * 1024**2:
        raise ValueError("Invalid reviewed Linux catalogue")
    data = life.read_json(catalogue)
    if (not isinstance(data, dict) or data.get("schema") != 1
            or data.get("host") != "linux-x86_64"
            or not isinstance(data.get("packages"), list)
            or not 1 <= len(data["packages"]) <= 480):
        raise ValueError("Provide reviewed Linux wheel catalogue records")
    return {"schema": 1, "status": "PLAN_ONLY", "root": str(root), "release": release,
            "sdk": RELEASES[release], "board": BOARD, "catalogue": str(catalogue),
            "catalogue_sha256": linux_sdk.digest(catalogue),
            "hardware_tested": False, "firmware_built": False,
            "host_required": "linux-x86_64", "network_required": True}


def run(command, cwd, env, timeout=1800):
    subprocess.run(list(map(str, command)), cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                   check=True, timeout=timeout, shell=False)


def install_wheels(python, packages, cache, request, env):
    import release_profile_lock as profiles
    lines = []
    for item in packages:
        path = cache / item["file"]
        if path.is_symlink() or path.stat().st_size != item["size"] or profiles.digest(path) != item["sha256"]:
            raise ValueError("Reviewed package changed before installation")
        profiles.wheel_metadata(path, item)
        lines.append(path.as_uri() + " --hash=sha256:" + item["sha256"])
    with request.open("x", encoding="utf-8") as stream:
        stream.write("\n".join(lines) + "\n")
    run([python, "-I", "-B", "-m", "pip", "--isolated", "install", "--no-index",
         "--no-deps", "--only-binary=:all:", "--require-hashes", "--no-cache-dir",
         "--disable-pip-version-check", "--no-compile", "-r", request], request.parent, env)


def env_for(root, python, git):
    home = root / "home"
    temp = root / "tmp"
    for folder in (home, temp):
        folder.mkdir(exist_ok=True)
    return {"PATH": os.pathsep.join((str(python.parent), str(git.parent), "/usr/bin", "/bin")),
            "HOME": str(home), "TMPDIR": str(temp), "TMP": str(temp), "TEMP": str(temp),
            "LANG": "C.UTF-8", "PYTHONNOUSERSITE": "1", "PYTHONDONTWRITEBYTECODE": "1",
            "PIP_CONFIG_FILE": os.devnull, "PIP_NO_INDEX": "1",
            "GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": os.devnull,
            "GIT_TERMINAL_PROMPT": "0", "GIT_ALLOW_PROTOCOL": "file"}


def resolve_managed(python, root, profile, packages, env, name):
    """Resolve with the actual managed interpreter, not the host pip version."""
    request = root / (name + "-request.json")
    result = root / (name + "-resolution.json")
    life.write_once(request, {"profile": profile, "packages": packages})
    helper = ("import sys,json,pathlib\n"
              "sys.path.insert(0,sys.argv[1])\n"
              "import release_profile_lock as p\n"
              "import installation_lifecycle as l\n"
              "r=l.read_json(pathlib.Path(sys.argv[2]))\n"
              "l.write_once(pathlib.Path(sys.argv[3]),p.resolve_wheels(r['profile'],r['packages'],pathlib.Path(sys.argv[4])))\n")
    run([python, "-I", "-B", "-c", helper, TOOLS, request, result, root / "cache"], root, env, 300)
    return life.read_json(result)


def install(request, approved):
    if sys.platform != "linux" or platform.machine().lower() not in ("x86_64", "amd64") or sys.version_info < (3, 12):
        raise ValueError("Native Linux x86-64 with Python 3.12+ required")
    import release_profile_lock as profiles
    import release_acquisition as acquisition
    import release_sources as sources
    import release_qualification as qualification
    from packaging.utils import parse_wheel_filename
    from packaging.tags import sys_tags

    root = Path(request["root"])
    release = request["release"]
    catalogue = Path(request["catalogue"])
    if request != plan(root, release, catalogue) or request["catalogue_sha256"] != approved:
        raise ValueError("Review and approve exact Linux catalogue SHA-256")
    data = life.read_json(catalogue)
    if linux_sdk.digest(catalogue) != approved:
        raise ValueError("Reviewed catalogue changed")
    # Universal wheels and the reviewed Docopt source may be reused by value.
    base = life.read_json(TOOLS / "setup-lock.json")["packages"]
    compatible = set(sys_tags())
    packages = []
    seen = set()
    for item in base + data["packages"]:
        profiles.reviewed_artifact(item, "license_files")
        file = item["file"]
        if file.endswith(".whl"):
            if not parse_wheel_filename(file)[3].intersection(compatible):
                continue
        elif (item.get("name"), file) != ("docopt", "docopt-0.6.2.tar.gz"):
            raise ValueError("Unreviewed source build forbidden")
        if file.casefold() in seen:
            raise ValueError("Duplicate compatible wheel catalogue entry")
        seen.add(file.casefold())
        acquisition.validate_item(item)
        packages.append(item)
    if len(packages) > 512 or sum(item["size"] for item in packages) > profiles.MAX_TOTAL:
        raise ValueError("Linux candidate catalogue exceeds bounds")
    for name in ("pip", "packaging", "pyyaml", "west", "cmake", "ninja"):
        if not any(item["name"] == name for item in packages):
            raise ValueError("Missing compatible reviewed Linux wheel: " + name)

    root.mkdir(exist_ok=False)
    cache = root / "cache"
    cache.mkdir()
    (root / ".zew-managed").write_text("source-only-linux-x64-v1:" + release + "\n", encoding="ascii")
    life.write_once(root / "install-request.json", request)
    life.write_once(root / ".zew-root-owner.json", {
        "schema": 1, "kind": "linux-root-reservation", "root": str(root), "release": release,
        "reservation": str(uuid.uuid4()), "request_sha256": life.fingerprint(request)})
    with life.lifecycle_lock(root):
        python_dir = root / "python"
        venv.EnvBuilder(with_pip=True, symlinks=False).create(python_dir)
        python = python_dir / "bin/python"
        git = root / "git/bin/git"
        git.parent.mkdir(parents=True)
        host_git = Path("/usr/bin/git").resolve(strict=True)
        shutil.copy2(host_git, git)
        env = env_for(root, python, git)
        for item in packages:
            acquisition.download(root, acquisition.validate_item(item))
        for item in packages:
            if item["file"].endswith(".tar.gz"):
                profiles.materialize_docopt_wheel(item, cache)

        # Resolve only the bootstrap closure first, using the trusted host
        # interpreter (same Python version); runtime resolution is managed.
        bootstrap_request = {"status": "requirements-identified", "blockers": [],
                             "python_minimum": "3.12", "cmake_minimum": "3.20",
                             "requirements": [{"kind": "requirement", "text": name}
                                              for name in ("pip", "packaging", "pyyaml", "west")]}
        bootstrap = profiles.resolve_wheels(bootstrap_request, packages, cache)
        install_wheels(python, bootstrap["packages"], cache, root / "bootstrap-requirements.txt", env)
        sources.prepare_fresh(root, release, python, git)
        workspace = root / "workspace"
        record = sources.verify_candidate(workspace, python, git, tool_root=root)
        metadata = sources.release_profile_metadata(workspace / "zephyr", record["zephyr_commit"], git,
                    sources.source_environment(root, workspace, python, git, host=env))
        if record["release"] != release or metadata["sdk_recommended"] != request["sdk"]:
            raise ValueError("Source SDK recommendation differs from exact matrix release")
        pip_version = next(item["version"] for item in bootstrap["packages"] if item["name"] == "pip")
        runtime_request = {**metadata, "requirements": [*metadata["requirements"],
                           {"kind": "requirement", "text": "pip==" + pip_version}]}
        closure = resolve_managed(python, root, runtime_request, packages, env, "profile")
        sdk_cache = cache / ("sdk-v" + request["sdk"])
        sdk_cache.mkdir()
        assets = linux_sdk.records(request["sdk"], sdk_cache)
        identity = {"schema": 1, "host": "linux-x86_64", "release": release,
                    "zephyr_commit": record["zephyr_commit"],
                    "manifest_sha256": record["west_manifest_sha256"],
                    "requirements_signature": metadata["requirements_signature"],
                    "catalogue_sha256": approved, "base_catalogue_sha256": profiles.digest(TOOLS / "setup-lock.json"),
                    "python": platform.python_version(), "python_sha256": profiles.digest(python),
                    "git_sha256": profiles.digest(git), "sdk": request["sdk"], "sdk_artifacts": assets,
                    "packages": closure["packages"], "resolver_version": closure["resolver_version"]}
        profile = life.fingerprint(identity)
        stage = root / (".zew-linux-profile-" + profile)
        stage.mkdir()
        life.write_once(stage / "profile.json", identity)
        # Native venv shares the explicitly recorded host standard library
        # and system dynamic loader; dependencies are not shared.
        runtime = stage / "runtime"
        venv.EnvBuilder(with_pip=True, symlinks=False).create(runtime)
        selected_python = runtime / "bin/python"
        build_env = env_for(root, selected_python, git)
        install_wheels(selected_python, closure["packages"], cache, stage / "requirements.txt", build_env)
        run([selected_python, "-I", "-B", "-m", "pip", "check"], stage, build_env, 120)
        sdk, compiler = linux_sdk.install(request["sdk"], sdk_cache, stage / "sdk-preparation", assets)
        # The reviewed native wheel entry points are in the new environment.
        purelib = runtime / "lib" / ("python" + str(sys.version_info.major) + "." + str(sys.version_info.minor)) / "site-packages"
        tools = {"python": selected_python, "cmake": purelib / "cmake/data/bin/cmake",
                 "ninja": purelib / "ninja/data/bin/ninja", "sdk": sdk, "compiler": compiler}
        for key in ("python", "cmake", "ninja", "compiler"):
            if not tools[key].is_file() or not os.access(tools[key], os.X_OK):
                raise ValueError("Native profile tool missing: " + key)
        attempt = stage / "build-qualification"
        attempt.mkdir()
        project, inputs = qualification.starter(attempt)
        build = attempt / "build"
        build_env.update(ZEPHYR_BASE=str(workspace / "zephyr"), ZEPHYR_SDK_INSTALL_DIR=str(sdk),
                         ZEPHYR_TOOLCHAIN_VARIANT="zephyr", WEST_CONFIG_LOCAL=str(workspace / ".west/config"),
                         WEST_CONFIG_GLOBAL=os.devnull, WEST_CONFIG_SYSTEM=os.devnull,
                         GIT_OPTIONAL_LOCKS="0", GIT_NO_LAZY_FETCH="1")
        build_env["PATH"] = os.pathsep.join([str(tools["cmake"].parent), str(tools["ninja"].parent),
                                              str(sdk / "hosttools/bin"), build_env["PATH"]])
        run(qualification.build_command(tools, project, build), workspace, build_env)
        selected = qualification.verify_cmake_cache(build / "CMakeCache.txt", tools, workspace / "zephyr")
        firmware = qualification.firmware_evidence(build / "zephyr/zephyr.elf")
        after = sources.verify_candidate(workspace, python, git, tool_root=root)
        if after != record or any(profiles.digest(project / name) != sha for name, sha in inputs.items()):
            raise ValueError("Source or application changed during build")
        receipt = {"schema": 1, "status": "LINUX_PROFILE_COMPILE_VERIFIED", "release": release,
                   "host": "linux-x86_64", "profile_sha256": profile, "sdk": request["sdk"],
                   "board": BOARD, "firmware_built": True, "hardware_tested": False,
                   "ide_selected": False, "build_ready": False,
                   "cmake_cache": selected, "firmware": firmware, "application": inputs,
                   "tools": {key: str(value) for key, value in tools.items()},
                   "limitations": ["Native host standard library and system utilities are trusted dependencies.",
                                   "Linux IDE build activation requires separate native qualification."]}
        life.write_once(stage / "compile-receipt.json", receipt)
        return receipt


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", required=True, type=Path)
    parser.add_argument("--release", required=True, choices=tuple(RELEASES))
    parser.add_argument("--catalogue", required=True, type=Path)
    parser.add_argument("--approve-catalogue")
    parser.add_argument("--execute", action="store_true")
    args = parser.parse_args(argv)
    request = plan(args.root, args.release, args.catalogue)
    result = install(request, args.approve_catalogue) if args.execute else request
    print(json.dumps(result, sort_keys=True))
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
