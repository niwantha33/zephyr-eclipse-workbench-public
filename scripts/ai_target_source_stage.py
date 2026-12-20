#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Stage explicitly reviewed target runtime source archives without extraction."""
import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import stat
import sys
import tarfile
import time
import uuid

import ai_source_pins as pins
import linux_wheel_catalogue as network

life = network.life
REPO = Path(__file__).resolve().parents[1]
ORIGINS = {"executorch": "pytorch/executorch", "cmsis-nn": "ARM-software/CMSIS-NN",
           "cmsis-dsp": "ARM-software/CMSIS-DSP", "tflite-micro": "tensorflow/tflite-micro"}
MAX_ARCHIVE = 512 * 1024**2
MAX_EXPANDED = 4 * 1024**3
MAX_NOTICE = 2 * 1024**2


def validate(manifest, source):
    release = manifest.get("release")
    pins.collect(source, release)
    if (manifest.get("schema") != 1 or manifest.get("kind") != "ai-reviewed-target-manifest"
            or manifest.get("zephyr_commit") != source["zephyr_commit"]
            or manifest.get("manifest_sha256") != source["west_manifest_sha256"]
            or manifest.get("sdk_candidate") != pins.RELEASES[release]
            or manifest.get("scope") != "local-cpu-build-use"):
        raise ValueError("Manifest must match the selected source identity")
    for key in ("reviewer", "review_date"):
        if not isinstance(manifest.get(key), str) or not manifest[key].strip():
            raise ValueError("Independent review identity required")
    rows = manifest["archives"]
    if not isinstance(rows, list) or not 1 <= len(rows) <= len(ORIGINS):
        raise ValueError("Invalid target archive list")
    seen = set()
    for row in rows:
        name, commit = row["name"], row["commit"]
        if (name not in ORIGINS or name in seen or not pins.SHA.fullmatch(commit)
                or row.get("review") != "approved-build-use"
                or row.get("mandatory_fees") is not False
                or row.get("cpu_only_reviewed") is not True
                or not isinstance(row.get("rationale"), str) or not row["rationale"].strip()
                or type(row["size"]) is not int or not 0 < row["size"] <= MAX_ARCHIVE
                or not pins.DIGEST.fullmatch(row["sha256"])):
            raise ValueError("Exact independently reviewed target archive required")
        expected = "https://codeload.github.com/" + ORIGINS[name] + "/tar.gz/" + commit
        if row.get("url") != expected:
            raise ValueError("Unexpected target source origin")
        notices = row["license_files"]
        if not isinstance(notices, list) or not 1 <= len(notices) <= 256:
            raise ValueError("Record applicable licence evidence")
        paths = set()
        for n in notices:
            path = n["path"]
            safe_member(path)
            if path in paths or not pins.DIGEST.fullmatch(n["sha256"]):
                raise ValueError("Invalid reviewed licence identity")
            paths.add(path)
        seen.add(name)
    return release


def safe_member(value):
    p = PurePosixPath(value)
    if (not p.parts or p.is_absolute() or p.as_posix() != value
            or ".." in p.parts or "\\" in value or ":" in value
            or any(ord(c) < 32 or ord(c) == 127 for c in value)):
        raise ValueError("Unsafe archive member")
    return p


def inspect(path, row):
    info = life.plain(path)
    if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or info.st_size != row["size"]:
        raise ValueError("Target archive size differs")
    with path.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != row["sha256"]:
            raise ValueError("Target archive hash differs")
    wanted = {n["path"]: n["sha256"] for n in row["license_files"]}
    found, seen, total, prefix = {}, set(), 0, None
    with tarfile.open(path, "r:gz") as archive:
        for member in archive:
            name = safe_member(member.name)
            if prefix is None:
                prefix = name.parts[0]
            if (name.parts[0] != prefix or member.name.casefold() in seen
                    or len(seen) >= 200000 or not (member.isdir() or member.isfile())
                    or member.sparse is not None or member.size < 0):
                raise ValueError("Unsupported or ambiguous archive member")
            seen.add(member.name.casefold())
            total += member.size
            if total > MAX_EXPANDED:
                raise ValueError("Target archive expansion exceeds review bound")
            relative = "/".join(name.parts[1:])
            if relative in wanted:
                if not member.isfile() or not 0 < member.size <= MAX_NOTICE:
                    raise ValueError("Invalid applicable notice")
                stream = archive.extractfile(member)
                with stream:
                    data = stream.read(MAX_NOTICE + 1)
                if len(data) != member.size:
                    raise ValueError("Incomplete applicable notice")
                found[relative] = hashlib.sha256(data).hexdigest()
    if found != wanted:
        raise ValueError("Applicable notice missing or changed")
    with path.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != row["sha256"]:
            raise ValueError("Target archive changed during inspection")
    return {"name": row["name"], "commit": row["commit"], "sha256": row["sha256"],
            "size": row["size"], "members": len(seen), "expanded_bytes": total,
            "license_files": row["license_files"]}


def plan(destination, source_root, source, manifest):
    source_root = life.existing_directory(source_root)
    if not destination.is_absolute() or ".." in destination.parts or os.path.lexists(destination):
        raise ValueError("Choose a fresh absolute target staging directory")
    destination = life.existing_directory(destination.parent) / destination.name
    if any(life.overlap(destination, p) for p in (source_root, REPO.resolve(),
                                                  Path(sys.prefix).resolve())):
        raise ValueError("Target staging must be separate from Zephyr and tooling")
    release = validate(manifest, source)
    return {"schema": 1, "status": "PLAN_ONLY", "kind": "ai-target-stage-plan",
            "destination": str(destination), "source_root": str(source_root), "release": release,
            "zephyr_commit": source["zephyr_commit"], "manifest_sha256": source["west_manifest_sha256"],
            "review_manifest_sha256": life.fingerprint(manifest), "runtime_qualified": False}


def download(row, path):
    count, digest = 0, hashlib.sha256()
    deadline = time.monotonic() + 900
    with network.open_exact(row["url"], "codeload.github.com") as response, path.open("xb") as stream:
        while block := response.read(262144):
            count += len(block)
            if count > row["size"] or time.monotonic() > deadline:
                raise ValueError("Target download exceeds reviewed bounds")
            digest.update(block)
            stream.write(block)
    if count != row["size"] or digest.hexdigest() != row["sha256"]:
        raise ValueError("Target download differs from reviewed identity")


def stage(proposed, approval, manifest, source_root, source_check):
    root = Path(proposed["destination"])
    if (life.fingerprint(proposed) != approval
            or plan(root, source_root, source_check(), manifest) != proposed):
        raise ValueError("Review and approve exact current target plan")
    root.mkdir()
    life.write_once(root / "reservation.json", {"schema": 1, "kind": "ai-target-reservation",
                    "root": str(root), "reservation": str(uuid.uuid4()), "plan_sha256": approval})
    life.write_once(root / "plan.json", proposed)
    life.write_once(root / "review-manifest.json", manifest)
    cache = root / "archives"
    cache.mkdir()
    results = []
    for row in manifest["archives"]:
        path = cache / (row["name"] + "-" + row["commit"] + ".tar.gz")
        download(row, path)
        results.append(inspect(path, row))
    validate(manifest, source_check())
    receipt = {"schema": 1, "kind": "ai-target-source-stage", "status": "SOURCE_ARCHIVES_STAGED_ONLY",
               "plan_sha256": approval, "release": proposed["release"], "archives": results,
               "submodules_qualified": False, "runtime_qualified": False,
               "firmware_built": False, "hardware_tested": False, "distribution_approved": False}
    life.write_once(root / "receipt.json", receipt)
    return receipt


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("source-root", "python", "git", "destination", "manifest"):
        parser.add_argument("--" + arg, required=True, type=Path)
    parser.add_argument("--execute", action="store_true")
    parser.add_argument("--approve-plan")
    args = parser.parse_args(argv)
    root = life.existing_directory(args.source_root)
    workspace = life.existing_directory(root / "workspace")
    sys.path.insert(0, str(pins.TOOLS))
    import release_sources as sources
    def source_check():
        return sources.verify_candidate(workspace, args.python, args.git, tool_root=root)
    manifest = life.read_json(args.manifest)
    proposed = plan(args.destination, root, source_check(), manifest)
    if args.execute:
        return stage(proposed, args.approve_plan, manifest, root, source_check)
    if args.approve_plan:
        raise ValueError("--approve-plan requires --execute")
    return dict(proposed, plan_sha256=life.fingerprint(proposed))


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True, indent=2))
    except (ValueError, OSError, KeyError, TypeError, tarfile.TarError) as error:
        print("ERROR:", error, file=sys.stderr)
        sys.exit(2)
