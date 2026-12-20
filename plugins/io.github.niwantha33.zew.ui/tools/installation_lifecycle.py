#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Offline maintenance backend: review, quarantine, restore. No permanent purge.

The reference inventory is an explicit owner/IDE input, not a machine-wide scan.
Only use mutations with Eclipse, builds and external tools stopped. The sibling
lock serializes this backend, not older IDEs or other programs. A reviewed full
inventory is required in addition to a legacy managed marker. Never run this
helper or its interpreter from the installation being moved.
"""
import argparse
from contextlib import contextmanager
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import sys
import tempfile

MAX_ENTRIES = 500_000
MAX_BYTES = 128 * 1024**3
MAX_JSON = 128 * 1024**2
HEX = re.compile(r"[0-9a-f]{64}")
DIRECTORIES = {"workspace", "python", "git", "sdk", "cache", "installer", "board-python", "projects"}
FILES = {".zew-managed", ".zew-root-owner.json", ".zew-install.lock", ".zew-build-session.lock", ".zew-ready", "environment.properties",
         "bootstrap-requirements.txt", "build-requirements.txt"}


def canonical(value):
    return json.dumps(value, ensure_ascii=True, sort_keys=True, separators=(",", ":")).encode("ascii")


def fingerprint(value):
    return hashlib.sha256(canonical(value)).hexdigest()


def plain(path):
    info = path.lstat()
    if stat.S_ISLNK(info.st_mode) or getattr(info, "st_file_attributes", 0) & 0x400:
        raise ValueError("Link or reparse point refused: " + str(path))
    return info


def existing_directory(path):
    if not path.is_absolute() or ".." in path.parts or path == path.parent:
        raise ValueError("Select an absolute non-root installation path")
    for member in (path, *path.parents):
        if not stat.S_ISDIR(plain(member).st_mode):
            raise ValueError("Not a regular directory: " + str(member))
    return path.resolve(strict=True)


def read_json(path):
    info = plain(path)
    if not stat.S_ISREG(info.st_mode) or info.st_size > MAX_JSON:
        raise ValueError("Invalid or oversized maintenance record: " + str(path))
    return json.loads(path.read_text(encoding="utf-8"))


def write_once(path, value):
    data = canonical(value)
    if len(data) + 1 > MAX_JSON:
        raise ValueError("Maintenance record exceeds size limit")
    with path.open("x", encoding="utf-8", newline="\n") as out:
        out.write(data.decode("ascii") + "\n")
        out.flush()
        os.fsync(out.fileno())


def marker(root):
    path = root / ".zew-managed"
    info = plain(path)
    if not stat.S_ISREG(info.st_mode) or info.st_size > 128:
        raise ValueError("Invalid managed installation marker")
    value = path.read_text(encoding="utf-8")
    if value == "first-build-win-x64-v1\n":
        return value, "v4.4.0"
    match = re.fullmatch(r"source-only-win-x64-v1:(v(?:0|[1-9]\d*)\.\d+\.\d+)\n", value)
    if not match:
        raise ValueError("Unknown managed installation profile")
    if (root / ".zew-ready").exists() or (root / "environment.properties").exists():
        raise ValueError("Source-only root has conflicting build-ready metadata")
    return value, match.group(1)


PROFILE_NAME = re.compile(r"\.zew-python-profile-([0-9a-f]{64})")
PROFILE_DIRECTORIES = {"wheelhouse", "packages", "tmp", "runtime", "sdk-preparation",
                       "sdk", "build-qualification"}
PROFILE_FILES = {".zew-profile-owner.json", "requirements.txt", "receipt.json",
                 "runtime-receipt.json", "sdk-receipt.json", "registration.json"}


def profile_identity(stage, release, expected=None):
    """Recorded ownership only, not a signed attestation. Never accept names alone."""
    match = PROFILE_NAME.fullmatch(stage.name)
    identity = expected if expected is not None else (match.group(1) if match else None)
    if not isinstance(identity, str) or not HEX.fullmatch(identity):
        raise ValueError("Invalid profile directory identity")
    if expected is None and match is None:
        raise ValueError("Invalid profile directory name")
    owner = stage / ".zew-profile-owner.json"
    receipt = stage / "receipt.json"
    if os.path.lexists(owner):
        record = read_json(owner)
        if record != {"schema": 1, "kind": "profile-stage-reservation",
                      "release": release, "profile_sha256": identity}:
            raise ValueError("Profile reservation identity mismatch")
    elif not os.path.lexists(receipt):
        raise ValueError("Profile has no ownership record; preserve for manual review")
    if os.path.lexists(receipt):
        record = read_json(receipt)
        if (record.get("schema") != 1 or record.get("kind") != "isolated-python-package-stage"
                or record.get("status") != "PACKAGES_STAGED_ONLY"
                or record.get("profile", {}).get("profile_sha256") != identity
                or record.get("profile", {}).get("release") != release):
            raise ValueError("Profile completion identity mismatch")
    return identity


def profile_inventory(stage, release, expected=None):
    stage = existing_directory(stage)
    identity = profile_identity(stage, release, expected)
    entries, total = tree_inventory(stage, PROFILE_DIRECTORIES, PROFILE_FILES)
    return {"profile_sha256": identity, "release": release, "bytes": total, "entries": entries}


def inventory(root):
    """Full content inventory, including empty directories; refuse unknown roots."""
    root = existing_directory(root)
    ownership, release = marker(root)
    owner = root / ".zew-root-owner.json"
    if os.path.lexists(owner):
        receipt = read_json(owner)
        if (receipt.get("schema") != 1 or receipt.get("kind") != "managed-root-reservation"
                or receipt.get("release") != release
                or not re.fullmatch(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
                                    str(receipt.get("reservation", "")))):
            raise ValueError("Installation reservation identity mismatch")
    entries, total = tree_inventory(root, DIRECTORIES, FILES, release=release)
    return {"marker": ownership, "release": release, "bytes": total, "entries": entries}


def tree_inventory(root, directories, files, *, release=None):
    entries, stack, total, seen = [], [root], 0, set()
    profiles = set()
    while stack:
        directory = stack.pop()
        for path in directory.iterdir():
            relative = path.relative_to(root).as_posix()
            if len(entries) >= MAX_ENTRIES or relative.casefold() in seen or ":" in relative:
                raise ValueError("Installation inventory limit or path collision")
            seen.add(relative.casefold())
            info = plain(path)
            is_dir = stat.S_ISDIR(info.st_mode)
            if directory == root:
                if release is not None and is_dir and PROFILE_NAME.fullmatch(path.name):
                    profile_identity(path, release)
                    profiles.add(path)
                elif path.name not in (directories if is_dir else files):
                    raise ValueError("Unexpected top-level installation content: " + relative)
            elif directory in profiles and path.name not in (PROFILE_DIRECTORIES if is_dir else PROFILE_FILES):
                raise ValueError("Unexpected profile content: " + relative)
            if relative.startswith("projects/") or path.name == ".project":
                raise ValueError("Project files inside installation; relocate and rebind first: " + relative)
            if is_dir:
                entries.append({"path": relative, "kind": "directory"})
                stack.append(path)
                continue
            if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1:
                raise ValueError("Non-regular or hard-linked installation file: " + relative)
            total += info.st_size
            if total > MAX_BYTES:
                raise ValueError("Installation inventory exceeds byte limit")
            digest = hashlib.sha256()
            count = 0
            with path.open("rb") as stream:
                while block := stream.read(1024 * 1024):
                    count += len(block)
                    if count > info.st_size:
                        raise ValueError("Installation file grew during inventory: " + relative)
                    digest.update(block)
            if count != info.st_size:
                raise ValueError("Installation file shrank during inventory: " + relative)
            after = plain(path)
            if (info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns) != (
                    after.st_dev, after.st_ino, after.st_size, after.st_mtime_ns):
                raise ValueError("Installation changed during inventory: " + relative)
            entries.append({"path": relative, "kind": "file", "size": info.st_size,
                            "sha256": digest.hexdigest()})
    return sorted(entries, key=lambda item: item["path"]), total


def overlap(left, right):
    return left.is_relative_to(right) or right.is_relative_to(left)


def references(root, path):
    if not path.is_absolute() or overlap(root, path.resolve()):
        raise ValueError("Reference inventory must be outside the installation")
    data = read_json(path)
    if (not isinstance(data, dict) or data.get("schema") != 1
            or data.get("complete_known_inventory") is not True
            or data.get("unresolved") != [] or data.get("active_jobs") != []
            or not isinstance(data.get("scope"), list) or not data["scope"]
            or not all(isinstance(s, str) and s.strip() for s in data["scope"])
            or not isinstance(data.get("references"), list)):
        raise ValueError("Known project/reference inventory is incomplete or has active jobs")
    for row in data["references"]:
        if (not isinstance(row, dict) or not isinstance(row.get("project"), str) or not row["project"].strip()
                or not isinstance(row.get("paths"), list) or not row["paths"]):
            raise ValueError("Unresolved project reference")
        for value in row["paths"]:
            if not isinstance(value, str) or not Path(value).is_absolute():
                raise ValueError("Unresolved project reference path")
            lexical = Path(os.path.abspath(value))
            if overlap(root, lexical) or overlap(root, lexical.resolve()):
                raise ValueError("Installation is referenced by project: " + row["project"])
    return {"path": str(path.resolve()), "sha256": fingerprint(data), "scope": data["scope"]}


def plan(root, reference_file):
    root = existing_directory(root)
    if root.name.startswith((".zew-quarantine-", ".zew-lifecycle-")):
        raise ValueError("Select an active installation, not a maintenance folder")
    refs = references(root, reference_file)
    return {"schema": 1, "kind": "quarantine-plan", "root": str(root),
            "references": refs, "inventory": inventory(root),
            "scope": "explicit known references only; owner review and offline maintenance required"}


def approve(value, expected):
    if not HEX.fullmatch(expected) or fingerprint(value) != expected:
        raise ValueError("Reviewed plan digest does not match")
    if not isinstance(value, dict) or value.get("schema") != 1 or value.get("kind") != "quarantine-plan":
        raise ValueError("Unsupported quarantine plan")


def outside(root):
    for path in (Path.cwd(), Path(sys.executable), Path(__file__)):
        if Path(os.path.abspath(path)).is_relative_to(root) or path.resolve().is_relative_to(root):
            raise ValueError("Run maintenance from outside the selected installation")


@contextmanager
def lifecycle_lock(root):
    # External to the root so Windows need not rename an open lock handle.
    identity = hashlib.sha256(os.path.normcase(str(root)).encode("utf-8")).hexdigest()[:24]
    lock = root.parent / (".zew-lifecycle-" + identity + ".lock")
    lock.mkdir()  # Existing lock is a blocker; never remove another caller's lock.
    try:
        yield
    finally:
        lock.rmdir()


def quarantine(value, expected, offline_maintenance=False):
    approve(value, expected)
    if not offline_maintenance:
        raise ValueError("Explicit offline maintenance confirmation required")
    root = existing_directory(Path(value["root"]))
    outside(root)
    with lifecycle_lock(root):
        if plan(root, Path(value["references"]["path"])) != value:
            raise ValueError("Installation or reference inventory changed; review a new plan")
        folder = Path(tempfile.mkdtemp(prefix=".zew-quarantine-", dir=root.parent))
        receipt = folder / "receipt.json"
        write_once(receipt, value)
        payload = folder / "installation"
        # A private, freshly created sibling directory keeps the move on the same volume.
        # If the rename fails, the original is preserved and the receipt remains for inspection.
        if os.path.lexists(payload):
            raise ValueError("Quarantine destination unexpectedly exists")
        try:
            root.rename(payload)
        except OSError as error:
            raise ValueError("Quarantine rename failed; original retained, receipt: " + str(receipt)) from error
        return receipt


def restore(receipt, expected, offline_maintenance=False):
    if not offline_maintenance:
        raise ValueError("Explicit offline maintenance confirmation required")
    folder = existing_directory(receipt.parent)
    if receipt.name != "receipt.json" or not folder.name.startswith(".zew-quarantine-"):
        raise ValueError("Select the exact quarantine receipt")
    value = read_json(folder / receipt.name)
    approve(value, expected)
    root = Path(value["root"])
    if (not root.is_absolute() or ".." in root.parts or root.parent != folder.parent
            or root == folder or root.name.startswith(".zew-quarantine-")):
        raise ValueError("Receipt does not identify an original sibling installation")
    payload = existing_directory(folder / "installation")
    outside(payload)
    with lifecycle_lock(root):
        if os.path.lexists(root):
            raise ValueError("Original installation path already exists; never overwrite")
        if references(root, Path(value["references"]["path"])) != value["references"]:
            raise ValueError("Reference inventory changed; restore refused")
        if inventory(payload) != value["inventory"]:
            raise ValueError("Quarantined content changed; restore refused")
        payload.rename(root)
    return root


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    actions = parser.add_subparsers(dest="action", required=True)
    review = actions.add_parser("plan")
    review.add_argument("--root", type=Path, required=True)
    review.add_argument("--references", type=Path, required=True)
    review.add_argument("--output", type=Path, required=True)
    for action in ("quarantine", "restore"):
        command = actions.add_parser(action)
        command.add_argument("--record", type=Path, required=True)
        command.add_argument("--confirm-plan", required=True)
        command.add_argument("--offline-maintenance", action="store_true")
    args = parser.parse_args(argv)
    if args.action == "plan":
        value = plan(args.root, args.references)
        if overlap(Path(value["root"]), args.output.resolve()):
            raise ValueError("Plan output must be outside installation")
        write_once(args.output, value)
        return {"status": "review-required", "plan_sha256": fingerprint(value),
                "release": value["inventory"]["release"], "bytes": value["inventory"]["bytes"]}
    if args.action == "quarantine":
        return {"status": "quarantined", "receipt": str(quarantine(read_json(args.record), args.confirm_plan,
                                                                   args.offline_maintenance))}
    return {"status": "restored", "root": str(restore(args.record, args.confirm_plan, args.offline_maintenance))}


if __name__ == "__main__":
    try:
        print(json.dumps(main(), sort_keys=True))
    except (OSError, ValueError, KeyError, TypeError) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
