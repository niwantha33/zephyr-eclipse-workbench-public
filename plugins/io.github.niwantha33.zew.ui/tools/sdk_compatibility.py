# SPDX-License-Identifier: Apache-2.0
"""Exact legacy/current Windows x64 SDK layout contracts.

Only a reviewed pair or an explicitly supported upstream direct-use pair
with exact checksum evidence may enter the resolver. Never execute setup.cmd or register
a global CMake package. Unsupported SDK generations remain blocked.
"""
import hashlib
import json
import stat
import re
from pathlib import Path, PurePosixPath

LEGACY = re.compile(r"0\.(?:16|17)\.\d+")
TARGET = "x86_64-zephyr-elf"
HOST = "windows-x86_64"
CURRENT = "1.0.1"
CATALOG = "legacy-sdk-catalog.json"
DIRECT_USE = "upstream-download-local-use-only"
MANIFEST = "sha256.sum"
HEX = re.compile(r"[0-9a-f]{64}")


def layout(version):
    if version == CURRENT:
        directory = "gnu/" + TARGET
        archive = "toolchain_gnu_windows-x86_64_" + TARGET + ".7z"
    elif isinstance(version, str) and LEGACY.fullmatch(version):
        directory = TARGET
        archive = "toolchain_windows-x86_64_" + TARGET + ".7z"
    else:
        raise ValueError("No reviewed SDK extraction layout for " + str(version))
    return {"minimal": "zephyr-sdk-" + version + "_windows-x86_64_minimal.7z",
            "toolchain": archive, "sdk_root": "zephyr-sdk-" + version,
            "compiler": directory + "/bin/" + TARGET + "-gcc.exe",
            "toolchain_directory": directory}


def read_catalog(path, root=None, recommended=None):
    if not path.is_file() or path.is_symlink() or path.stat().st_size > 2 * 1024**2:
        raise ValueError("Missing or oversized packaged legacy SDK catalogue")
    data = json.loads(path.read_text(encoding="utf-8"))
    if (not isinstance(data, dict) or data.get("schema") != 1
            or not isinstance(data.get("reviewed_profiles"), list)
            or not isinstance(data.get("review_candidates"), list)
            or len(data["reviewed_profiles"]) > 32):
        raise ValueError("Unsupported legacy SDK catalogue")
    seen = set()
    for record in data["reviewed_profiles"]:
        version = record["version"]
        if not isinstance(version, str) or not LEGACY.fullmatch(version):
            raise ValueError("Invalid legacy SDK catalogue version")
        validate_legacy(record)
        if version in seen:
            raise ValueError("Duplicate reviewed legacy SDK version")
        seen.add(version)
    result = list(data["reviewed_profiles"])
    if recommended is not None:
        candidates = [row for row in data["review_candidates"]
                      if row.get("version") == recommended and row.get("use_policy") == DIRECT_USE]
        if len(candidates) > 1 or (candidates and recommended in seen):
            raise ValueError("Ambiguous direct-use SDK catalogue")
        if candidates:
            result.append(direct_profile(candidates[0], root))
    return result


def validate_legacy(record):
    version = record["version"]
    if not isinstance(version, str) or not LEGACY.fullmatch(version):
        raise ValueError("No reviewed SDK extraction layout for " + str(version))
    contract = layout(version)
    if (record.get("host"), record.get("toolchain")) != (HOST, TARGET):
        raise ValueError("Unsupported legacy SDK host or toolchain")
    artifacts = record["artifacts"]
    if (not isinstance(artifacts, list) or len(artifacts) != 2
            or [item.get("file") for item in artifacts] != [contract["minimal"], contract["toolchain"]]):
        raise ValueError("Legacy SDK archive pair differs from extraction layout")
    base = "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/v" + version + "/"
    if any(item.get("url") != base + item["file"] for item in artifacts):
        raise ValueError("Legacy SDK artifact origin differs from exact version")
    return artifacts


def archive_members(entries):
    """Bound and validate Windows paths before extracting an approved archive."""
    seen = {}
    size = 0
    for count, entry in enumerate(entries, 1):
        name = entry.filename
        path = PurePosixPath(name)
        if (count > 100000 or not name or not path.parts or path.as_posix() != name or path.is_absolute()
                or any(part in ("", ".", "..") or part.endswith((".", " "))
                       or re.search(r'[\\:<>|?*"\x00-\x1f]', part)
                       or re.fullmatch(r"(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?", part, re.I)
                       for part in path.parts)
                or any(getattr(entry, key, False) for key in ("is_symlink", "is_junction"))):
            raise ValueError("Unsafe SDK archive member: " + name)
        key = name.casefold()
        if key in seen:
            raise ValueError("Duplicate SDK archive member: " + name)
        seen[key] = bool(entry.is_directory)
        expanded = entry.uncompressed
        if expanded is None and entry.is_directory:
            expanded = 0
        if type(expanded) is not int or expanded < 0:
            raise ValueError("Invalid SDK archive expansion size")
        size += expanded
        if size > 8 * 1024**3:
            raise ValueError("SDK archive expansion exceeds limit")
    for name in seen:
        for parent in PurePosixPath(name).parents:
            if parent.as_posix() in seen and not seen[parent.as_posix()]:
                raise ValueError("SDK archive file is also a parent directory")
    return seen


def cache_relative(version):
    """Preserve current cache names, isolate same-named legacy toolchains."""
    layout(version)
    return Path("cache") if version == CURRENT else Path("cache") / ("sdk-v" + version)


def manifest_hashes(data, names):
    """Parse official sha256sum text; exact filenames, no ambiguous matches."""
    if not isinstance(data, bytes) or not 0 < len(data) <= 128 * 1024:
        raise ValueError("Invalid official SDK checksum manifest size")
    found = {}
    for line in data.decode("ascii").splitlines():
        match = re.fullmatch(r"([0-9A-Fa-f]{64}) [ *](\S+)", line)
        if not match:
            raise ValueError("Invalid official SDK checksum manifest line")
        digest, name = match.groups()
        if name in names:
            if name in found:
                raise ValueError("Duplicate official SDK checksum: " + name)
            found[name] = digest.lower()
    if set(found) != set(names):
        raise ValueError("Official SDK manifest is missing an exact archive checksum")
    return found


def validate_direct_artifact(item, version):
    contract = layout(version)
    if (not LEGACY.fullmatch(version) or item.get("use_policy") != DIRECT_USE
            or item.get("redistribution") != "not-authorized-by-this-record"
            or item.get("notice_policy") != "preserve-all-upstream-files"
            or item.get("file") not in (contract["minimal"], contract["toolchain"])
            or type(item.get("size")) is not int or not 0 < item["size"] <= 512 * 1024**2
            or not HEX.fullmatch(str(item.get("sha256", "")))
            or item.get("url") != "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/v" + version + "/" + item["file"]):
        raise ValueError("Invalid upstream direct-use SDK artifact")
    proof = item.get("checksum_source")
    if proof == "official-release-api":
        if "manifest_sha256" in item:
            raise ValueError("Conflicting checksum evidence")
    elif proof == "official-release-manifest":
        if not HEX.fullmatch(str(item.get("manifest_sha256", ""))):
            raise ValueError("Missing official manifest identity")
    else:
        raise ValueError("Missing upstream checksum provenance")
    return item


def direct_profile(candidate, root):
    """Construct an exact direct-use record; never claim redistribution clearance."""
    if candidate.get("use_policy") != DIRECT_USE:
        raise ValueError("SDK is not an enabled upstream direct-use candidate")
    artifacts = validate_legacy(candidate)
    version = candidate["version"]
    proof = "official-release-api"
    manifest_digest = None
    hashes = {item["file"]: item.get("sha256") for item in artifacts}
    if any(not HEX.fullmatch(str(value)) for value in hashes.values()):
        if root is None:
            raise ValueError("Retrieve official SDK checksums before reviewing downloads")
        from installation_lifecycle import existing_directory, plain
        folder = Path(root) / cache_relative(version)
        manifest = folder / MANIFEST
        if not manifest.exists():
            raise ValueError("Retrieve official SDK checksums before reviewing downloads")
        existing_directory(folder)
        info = plain(manifest)
        if (not stat.S_ISREG(info.st_mode) or info.st_nlink != 1
                or info.st_size != candidate.get("manifest_size")):
            raise ValueError("Invalid cached official SDK checksum manifest")
        data = manifest.read_bytes()
        verified = manifest_hashes(data, hashes)
        if any(value is not None and value != verified[name] for name, value in hashes.items()):
            raise ValueError("Official manifest conflicts with pinned archive checksum")
        hashes = verified
        manifest_digest = hashlib.sha256(data).hexdigest()
        proof = "official-release-manifest"
    records = []
    for artifact in artifacts:
        item = {**artifact, "sha256": hashes[artifact["file"]],
                "use_policy": DIRECT_USE, "redistribution": "not-authorized-by-this-record",
                "notice_policy": "preserve-all-upstream-files", "checksum_source": proof}
        if manifest_digest is not None:
            item["manifest_sha256"] = manifest_digest
        records.append(validate_direct_artifact(item, version))
    return {"version": version, "host": HOST, "toolchain": TARGET,
            "use_policy": DIRECT_USE, "artifacts": records}
