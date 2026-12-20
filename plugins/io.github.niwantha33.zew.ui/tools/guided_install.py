# SPDX-License-Identifier: Apache-2.0
"""Guided install using the existing reviewed backend actions.

Each approval remains bound to an exact plan. No new dependency approval,
automatic deletion, project rebinding or general board support is implied.
The caller serializes operations and supplies the existing action dispatcher.
"""
import re

HEX = re.compile(r"[0-9a-f]{64}")
BOARD = "qemu_x86/atom"


def digest(value):
    if not isinstance(value, str) or not HEX.fullmatch(value):
        raise ValueError("Missing or invalid exact approval/evidence digest")
    return value


def checked(result, status, release):
    if (not isinstance(result, dict) or result.get("schema") != 1
            or result.get("status") != status or result.get("release") != release
            or result.get("build_ready") is not False):
        raise ValueError("Unexpected installation stage result: " + status)
    return result


def plan(dispatch, root, release, git):
    print("Checking source and dependency coverage...", flush=True)
    audit = checked(dispatch("audit", root, release, git, None),
                    "SOURCE_DEPENDENCY_AUDIT", release)
    if audit.get("direct_requirements_covered") is not True or audit.get("missing") != []:
        missing = "; ".join(", ".join(row["requirements"]) for row in audit.get("missing", []))
        raise ValueError("Installation blocked by incomplete reviewed dependency catalogue: "
                         + (missing or "unresolved requirements")
                         + ". Existing installation retained; no artifacts downloaded.")
    print("Checking SDK identity...", flush=True)
    checksums = checked(dispatch("sdk-checksums", root, release, git, None),
                        "SDK_CHECKSUMS_AVAILABLE", release)
    checksum = digest(checksums.get("checksum_sha256"))
    if not isinstance(audit.get("sdk"), str) or checksums.get("sdk") != audit["sdk"]:
        raise ValueError("SDK selection changed during installation review")
    result = checked(dispatch("acquire-review", root, release, git, None),
                     "ACQUISITION_REVIEW_ONLY", release)
    digest(result.get("acquisition_sha256"))
    if result.get("sdk") != audit["sdk"]:
        raise ValueError("Acquisition selects a different SDK")
    return {**result, "checksum_sha256": checksum}


def resolve(dispatch, root, release, git, approved):
    digest(approved)
    print("Downloading and verifying approved artifacts (reusing verified cache)...", flush=True)
    acquired = checked(dispatch("acquire", root, release, git, approved),
                       "ARTIFACT_CACHE_VERIFIED", release)
    if acquired.get("acquisition_sha256") != approved or acquired.get("download_bytes") != 0:
        raise ValueError("Approved acquisition is not complete")
    print("Resolving exact release dependencies offline...", flush=True)
    profile = checked(dispatch("review", root, release, git, None),
                      "PROFILE_REVIEW_ONLY", release)
    digest(profile.get("profile_sha256"))
    if not isinstance(acquired.get("sdk"), str) or profile.get("sdk") != acquired["sdk"]:
        raise ValueError("Resolved profile selects a different SDK")
    return {**profile, "acquisition_sha256": approved}


def firmware(result, status, release, approved):
    result = checked(result, status, release)
    if (result.get("profile_sha256") != approved or result.get("board") != BOARD
            or result.get("firmware_built") is not True or result.get("hardware_tested") is not False):
        raise ValueError("Firmware qualification differs from approved starter profile")
    return digest(result.get("firmware_sha256"))


def finish(dispatch, root, release, git, approved):
    digest(approved)
    print("Preparing isolated packages, Python, SDK and starter firmware...", flush=True)
    built = dispatch("prepare-all", root, release, git, approved)
    expected = firmware(built, "PROFILE_COMPILE_VERIFIED", release, approved)
    print("Reverifying starter firmware before registration...", flush=True)
    verified = dispatch("verify", root, release, git, approved)
    if firmware(verified, "PROFILE_COMPILE_VERIFIED", release, approved) != expected:
        raise ValueError("Firmware changed before registration")
    print("Registering the exact qualified starter profile...", flush=True)
    registered = dispatch("register", root, release, git, approved)
    if firmware(registered, "PROFILE_REGISTERED", release, approved) != expected:
        raise ValueError("Registration does not match verified firmware")
    return registered
