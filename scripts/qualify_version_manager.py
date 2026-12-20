#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Explicit native Windows qualification of independently provisioned releases.

Never select existing user installations. Every root is exclusively reserved
beneath a NEW scratch directory. Run with --execute to authorize official
upstream downloads and real x86 firmware builds. No hardware or publish step.
"""
import argparse
import json
import os
from pathlib import Path
import platform
import subprocess
import sys
import uuid

REPO = Path(__file__).resolve().parents[1]
TOOLS = REPO / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import installation_lifecycle as life

RELEASES = {"v3.7.0": "0.16.8", "v4.3.0": "0.17.4", "v4.5.0": "1.0.1"}
BOARD = "qemu_x86/atom"
PREFIX = b"ZEW_PROFILE_RESULT\t"


def plan(output, releases, *, lifecycle=False, single=False):
    if (len(releases) < (1 if single else 2) or (single and len(releases) != 1)
            or len(releases) != len(set(releases)) or any(r not in RELEASES for r in releases)):
        raise ValueError("Select two or more distinct supported releases, or one with --single")
    if not output.is_absolute() or ".." in output.parts or os.path.lexists(output):
        raise ValueError("Choose a new absolute scratch directory")
    parent = life.existing_directory(output.parent)
    output = parent / output.name
    if life.overlap(output, REPO.resolve()):
        raise ValueError("Scratch directory must be separate from repository")
    return {"schema": 1, "status": "PLAN_ONLY", "host_required": "windows-x86_64",
            "output": str(output), "board": BOARD,
            "releases": [{"release": tag, "sdk": RELEASES[tag],
                          "root": str(output / ("zephyr-" + tag[1:]))} for tag in releases],
            "network_required": True, "hardware_tested": False,
            "lifecycle_requested": lifecycle, "single_release": single}


def result_from_log(path, expected, release):
    matches = []
    with path.open("rb") as stream:
        # Do not parse unbounded build lines or treat partial output as success.
        while line := stream.readline(1024 * 1024 + 1):
            if len(line) > 1024 * 1024:
                raise ValueError("Qualification log line exceeds limit")
            if line.startswith(PREFIX):
                matches.append(json.loads(line[len(PREFIX):]))
                if len(matches) > 1:
                    raise ValueError("Ambiguous backend result")
    if len(matches) != 1:
        raise ValueError("Missing backend result")
    result = matches[0]
    if (not isinstance(result, dict) or result.get("schema") != 1
            or result.get("status") != expected or result.get("release") != release):
        raise ValueError("Unexpected backend result")
    return result


def run_step(command, cwd, environment, log, timeout, expected=None, release=None):
    print("Qualification phase:", log.stem, flush=True)
    with log.open("xb") as stream:
        subprocess.run(list(map(str, command)), cwd=cwd, env=environment, check=True,
                       timeout=timeout, stdin=subprocess.DEVNULL,
                       stdout=stream, stderr=subprocess.STDOUT, shell=False)
    if expected is not None:
        return result_from_log(log, expected, release)


def private_environment(output):
    # Retain only OS essentials; no credentials, host tool paths or user config.
    allowed = {"SYSTEMROOT", "WINDIR", "SYSTEMDRIVE", "COMSPEC", "PATHEXT",
               "NUMBER_OF_PROCESSORS", "PROCESSOR_ARCHITECTURE", "OS"}
    env = {key: value for key, value in os.environ.items() if key.upper() in allowed}
    system = Path(env.get("SYSTEMROOT", ""))
    if not system.is_absolute() or not system.is_dir():
        raise ValueError("Windows SystemRoot required")
    home = output / "home"
    home.mkdir()
    tmp = output / "tmp"
    tmp.mkdir()
    appdata = home / "appdata"
    appdata.mkdir()
    env.update(HOME=str(home), USERPROFILE=str(home), APPDATA=str(appdata),
               LOCALAPPDATA=str(appdata), TEMP=str(tmp), TMP=str(tmp),
               PATH=os.pathsep.join((str(system / "System32"), str(system))),
               PYTHONUTF8="1", GIT_TERMINAL_PROMPT="0",
               GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull)
    return env


def qualify_one(spec, evidence, row):
    from windows_firmware_matrix import bootstrap

    release, expected_sdk = spec["release"], spec["sdk"]
    root = Path(spec["root"])
    evidence.mkdir()
    environment = private_environment(evidence)
    row["phase"] = "bootstrap"
    python = bootstrap(root, source_release=release)
    row["reservation"] = str(uuid.uuid4())
    life.write_once(root / ".zew-root-owner.json", {
        "schema": 1, "kind": "managed-root-reservation", "release": release,
        "reservation": row["reservation"]})
    (root / ".zew-install.lock").touch(exist_ok=False)
    git = root / "git/cmd/git.exe"
    installer = root / "installer"
    env = dict(environment, PATH=os.pathsep.join((str(python.parent), str(git.parent), environment["PATH"])))
    row["phase"] = "source-install"
    run_step([python, "-I", "-B", "-X", "utf8", installer / "setup.py",
              "--root", root, "--lock", installer / "setup-lock.json", "--source-release", release],
             evidence, env, evidence / "01-source-install.log", 14400)
    source = life.read_json(root / "workspace/.zew/source-lock.json")
    if (source.get("release") != release or source.get("recommended_sdk_version") != expected_sdk
            or source.get("status") != "SOURCE_VERIFIED_ONLY"):
        raise ValueError("Installed source differs from exact matrix release/SDK")
    row["zephyr_commit"] = source["zephyr_commit"]
    row["manifest_sha256"] = source["west_manifest_sha256"]

    def action(name, expected, phase, digest=None):
        row["phase"] = phase
        command = [python, "-I", "-B", "-X", "utf8", installer / "version_manager.py", name,
                   "--root", root, "--release", release, "--git", git]
        if digest is not None:
            command.extend(("--approve-profile", digest))
        return run_step(command, evidence, env, evidence / (phase + ".log"), 7200, expected, release)

    review = action("install-plan", "ACQUISITION_REVIEW_ONLY", "02-install-plan")
    digest = review.get("acquisition_sha256")
    if (review.get("sdk") != expected_sdk or not isinstance(digest, str) or not life.HEX.fullmatch(digest)
            or not life.HEX.fullmatch(str(review.get("checksum_sha256", "")))):
        raise ValueError("Invalid guided acquisition review identity")
    row["checksum_sha256"] = review["checksum_sha256"]
    proposal = action("install-resolve", "PROFILE_REVIEW_ONLY", "03-install-resolve", digest)
    profile = proposal.get("profile_sha256")
    if (proposal.get("acquisition_sha256") != digest or proposal.get("sdk") != expected_sdk
            or not isinstance(profile, str) or not life.HEX.fullmatch(profile)):
        raise ValueError("Profile differs from approved acquisition and expected release SDK")
    row["profile_sha256"] = profile
    registered = action("install-finish", "PROFILE_REGISTERED", "04-install-finish", profile)
    verified = action("verify", "PROFILE_COMPILE_VERIFIED", "05-reverify", profile)
    firmware = registered.get("firmware_sha256")
    if (not isinstance(firmware, str) or not life.HEX.fullmatch(firmware)
            or any(result.get("profile_sha256") != profile or result.get("board") != BOARD
                   or result.get("firmware_built") is not True or result.get("firmware_sha256") != firmware
                   or result.get("hardware_tested") is not False
                   for result in (verified, registered))):
        raise ValueError("Guided installation and independent verification evidence disagrees")
    row.update(firmware_sha256=firmware, sdk=expected_sdk, firmware_built=True,
               registration_verified=True, phase="09-inventory")
    return profile


def qualify_lifecycle(spec, evidence, row):
    from qualify_version_lifecycle import exercise

    root = Path(spec["root"])
    release = spec["release"]
    python = root / "python/python.exe"
    git = root / "git/cmd/git.exe"
    installer = root / "installer"
    directory = evidence / "lifecycle-commands"
    directory.mkdir()
    environment = private_environment(directory)
    env = dict(environment, PATH=os.pathsep.join((str(python.parent), str(git.parent), environment["PATH"])))

    def action(name, expected, phase, digest):
        command = [python, "-I", "-B", "-X", "utf8", installer / "version_manager.py", name,
                   "--root", root, "--release", release, "--git", git, "--approve-profile", digest]
        return run_step(command, directory, env, directory / (phase + ".log"), 7200, expected, release)

    def verify(profile, phase, *, reject=False):
        if reject:
            try:
                action("verify", "PROFILE_COMPILE_VERIFIED", phase, profile)
            except subprocess.CalledProcessError as error:
                if error.returncode != 2:
                    raise
                log = directory / (phase + ".log")
                if log.stat().st_size > 8 * 1024**2:
                    raise ValueError("Corruption verification log exceeds bound")
                if "ERROR: Qualification artifact or selected tools changed" not in log.read_text(
                        encoding="utf-8", errors="replace").splitlines():
                    raise ValueError("Corruption not rejected by expected artifact check") from error
                return
            raise ValueError("Corrupted firmware unexpectedly verified")
        result = action("verify", "PROFILE_COMPILE_VERIFIED", phase, profile)
        if (result.get("profile_sha256") != profile or result.get("board") != BOARD
                or result.get("firmware_built") is not True or result.get("hardware_tested") is not False):
            raise ValueError("Lifecycle verification returned inconsistent evidence")
        return result

    def rebuild(profile):
        result = action("prepare-all", "PROFILE_COMPILE_VERIFIED", "12-rebuild", profile)
        registered = action("register", "PROFILE_REGISTERED", "12-register-repaired", profile)
        if (registered.get("profile_sha256") != profile or result.get("profile_sha256") != profile
                or result.get("firmware_sha256") != registered.get("firmware_sha256")
                or result.get("firmware_built") is not True or registered.get("firmware_built") is not True
                or result.get("board") != BOARD or registered.get("board") != BOARD):
            raise ValueError("Repair build and registration evidence disagrees")
        return result

    def reinstall():
        fresh = {}
        qualify_one(spec, evidence / "reinstallation", fresh)
        return fresh

    return exercise(spec, evidence, row, verify=verify, rebuild=rebuild, reinstall=reinstall)


def execute(request):
    if sys.platform != "win32" or platform.machine().lower() not in ("amd64", "x86_64"):
        raise ValueError("Native Windows x64 is required; Linux acceptance is not implemented")
    output = Path(request["output"])
    if request != plan(output, [row["release"] for row in request["releases"]],
                       lifecycle=request.get("lifecycle_requested", False),
                       single=request.get("single_release", False)):
        raise ValueError("Qualification plan changed")
    output.mkdir(exist_ok=False)
    report = {"schema": 1, "status": "INCOMPLETE", "host": "windows-x86_64",
              "board": BOARD, "hardware_tested": False, "rows": [],
              "cross_release_isolation_verified": False,
              "lifecycle_requested": request["lifecycle_requested"], "lifecycle_verified": False}
    snapshots = {}
    identities = set()
    retained = []
    try:
        for spec in request["releases"]:
            root = Path(spec["root"])
            row = {"release": spec["release"], "sdk": spec["sdk"], "phase": "reserved",
                   "status": "INCOMPLETE", "firmware_built": False}
            report["rows"].append(row)
            try:
                identity = qualify_one(spec, output / ("evidence-" + spec["release"][1:]), row)
                if identity in identities:
                    raise ValueError("Distinct releases share a profile identity")
                identities.add(identity)
                if request["lifecycle_requested"]:
                    retained.extend(qualify_lifecycle(spec, output / ("evidence-" + spec["release"][1:]), row))
                # Hash all recognized installation files, not just marker/receipt.
                snapshots[root] = life.fingerprint(life.inventory(root))
                row["installation_inventory_sha256"] = snapshots[root]
                row["status"] = ("LIFECYCLE_VERIFIED" if request["lifecycle_requested"]
                                 else "COMPILE_AND_REGISTRATION_VERIFIED")
            except subprocess.TimeoutExpired as error:
                row["error"] = str(error)[:2000]
                raise ValueError("Qualification timed out; stop and inspect possible remaining processes") from error
            except Exception as error:
                row["error"] = str(error)[:2000]
            # Always check earlier successes even if a later release failed.
            for prior, expected in snapshots.items():
                if life.fingerprint(life.inventory(prior)) != expected:
                    raise ValueError("Completed installation changed: " + str(prior))
            for payload, expected, *identity in retained:
                inventory = (life.profile_inventory(payload, identity[0], expected=identity[1])
                             if identity else life.inventory(payload))
                if life.fingerprint(inventory) != expected:
                    raise ValueError("Retained recovery payload changed: " + str(payload))
        if len(snapshots) == len(request["releases"]):
            report["cross_release_isolation_verified"] = not request["single_release"]
            report["lifecycle_verified"] = request["lifecycle_requested"]
            prefix = "SINGLE_RELEASE_" if request["single_release"] else "MULTI_RELEASE_"
            report["status"] = prefix + ("LIFECYCLE_VERIFIED" if request["lifecycle_requested"] else "COMPILE_VERIFIED")
    except Exception as error:
        report["error"] = str(error)[:2000]
    finally:
        life.write_once(output / "qualification.json", report)
    return report


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--release", action="append", choices=tuple(RELEASES))
    parser.add_argument("--execute", action="store_true", help="Authorize actual downloads and native builds in fresh scratch roots")
    parser.add_argument("--lifecycle", action="store_true", help="Also run scratch-only fault injection, reversible maintenance and reinstall")
    parser.add_argument("--single", action="store_true", help="Qualify exactly one release without claiming cross-release isolation")
    args = parser.parse_args(argv)
    request = plan(args.output, args.release or list(RELEASES), lifecycle=args.lifecycle, single=args.single)
    result = execute(request) if args.execute else request
    print(json.dumps(result, sort_keys=True))
    return 0 if result["status"] in ("PLAN_ONLY", "MULTI_RELEASE_COMPILE_VERIFIED", "MULTI_RELEASE_LIFECYCLE_VERIFIED",
                                    "SINGLE_RELEASE_COMPILE_VERIFIED", "SINGLE_RELEASE_LIFECYCLE_VERIFIED") else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, KeyError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
