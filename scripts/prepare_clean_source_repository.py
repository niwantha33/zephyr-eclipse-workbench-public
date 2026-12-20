#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Prepare a local, history-free source candidate. Never push or publish."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess

OID = re.compile(r"[0-9a-f]{40}\Z")
REGISTER = "docs/public-history-review.json"
MAX_BYTES = 128 * 1024 * 1024
MAX_OBJECTS = 10000


def environment():
    # No inherited alternate object stores, remote/auth overrides or Git dirs.
    env = {k: v for k, v in os.environ.items() if not k.upper().startswith("GIT_")}
    env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull,
               GIT_NO_LAZY_FETCH="1", GIT_OPTIONAL_LOCKS="0", GIT_ALLOW_PROTOCOL="",
               GIT_TERMINAL_PROMPT="0")
    return env


def git(repo, *args, data=None, identity=None):
    env = environment()
    if identity:
        name, email = identity
        env.update(GIT_AUTHOR_NAME=name, GIT_AUTHOR_EMAIL=email,
                   GIT_COMMITTER_NAME=name, GIT_COMMITTER_EMAIL=email)
    return subprocess.run(["git", "--no-replace-objects", "-C", str(repo), *args],
                          input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                          env=env, check=True, timeout=180).stdout


def checked_oid(raw):
    value = raw.decode("ascii").strip()
    if not OID.fullmatch(value):
        raise ValueError("Expected exact SHA-1 Git object identity")
    return value


def source_objects(source, commit):
    if not OID.fullmatch(commit):
        raise ValueError("Use an exact 40-character source commit, not a moving ref")
    if checked_oid(git(source, "rev-parse", "--verify", commit + "^{commit}")) != commit:
        raise ValueError("Source commit differs")
    tree = checked_oid(git(source, "rev-parse", commit + "^{tree}"))
    raw = git(source, "ls-tree", "-r", "-t", "-l", "-z", "--full-tree", commit)
    if not raw or len(raw) > 4 * 1024 * 1024 or not raw.endswith(b"\0"):
        raise ValueError("Invalid or oversized source tree")
    objects, paths, blobs = {tree}, set(), set()
    total = 0
    for row in raw[:-1].split(b"\0"):
        metadata, path = row.split(b"\t", 1)
        mode, kind, oid, size = metadata.decode("ascii").split()
        if not OID.fullmatch(oid) or path in paths:
            raise ValueError("Invalid or duplicate source tree entry")
        paths.add(path)
        if kind == "tree" and mode == "040000" and size == "-":
            pass
        elif kind == "blob" and mode in ("100644", "100755") and size.isdecimal():
            total += int(size)
            blobs.add(oid)
        else:
            raise ValueError("Symlink, submodule or unsupported tree entry")
        objects.add(oid)
    if len(paths) > MAX_OBJECTS or total > MAX_BYTES:
        raise ValueError("Source candidate exceeds object/byte bounds")
    for required in (b"LICENSE", b"NOTICE", b"THIRD_PARTY_NOTICES.md",
                     REGISTER.encode("ascii")):
        if required not in paths:
            raise ValueError("Missing required licence or history-review record")
    register = json.loads(git(source, "show", commit + ":" + REGISTER))
    if register.get("schema") != 1 or not isinstance(register.get("historical_objects"), list):
        raise ValueError("Invalid historical object register")
    retired = [row["blob"] for row in register["historical_objects"]]
    if (not retired or len(set(retired)) != len(retired)
            or any(not OID.fullmatch(oid) for oid in retired)):
        raise ValueError("Invalid historical object identities")
    if blobs.intersection(retired):
        raise ValueError("Known retired source blob still present in candidate")
    return tree, objects, len(blobs), len(retired)


def prepare(source, commit, destination, name, email):
    source = source.resolve(strict=True)
    destination = destination.absolute()
    if destination.exists() or destination.is_symlink():
        raise ValueError("Destination must not exist")
    destination = destination.resolve()
    if destination == source or source in destination.parents:
        raise ValueError("Destination must be outside the existing source repository")
    if any(not value.strip() or any(c in value for c in "\r\n\0<>")
           for value in (name, email)):
        raise ValueError("Supply an explicit valid Git author name and email")
    tree, objects, blob_count, retired_count = source_objects(source, commit)

    # Pack only explicitly selected tree/blob IDs. Do not use --revs or fetch:
    # those would include parent commits or unrelated history.
    pack = git(source, "pack-objects", "--stdout", "--no-reuse-delta", "--no-reuse-object",
               data=("\n".join(sorted(objects)) + "\n").encode("ascii"))
    if not pack.startswith(b"PACK") or len(pack) > MAX_BYTES + 4 * 1024 * 1024:
        raise ValueError("Invalid or oversized source object pack")

    # Exclusive mkdir: never replace a previous repository. If a later check
    # fails, leave this local incomplete candidate for inspection; never push.
    destination.mkdir()
    git(destination, "init", "--bare", "--template=", "--initial-branch=main")
    git(destination, "index-pack", "--stdin", data=pack)
    imported = set(git(destination, "cat-file", "--batch-all-objects",
                       "--batch-check=%(objectname)").decode("ascii").splitlines())
    if imported != objects:
        raise ValueError("Unexpected object imported into candidate")
    message = ("Initial Workbench source snapshot\n\n"
               "Source snapshot: " + commit + "\n"
               "Original licences and attribution retained. Local review candidate only.\n")
    initial = checked_oid(git(destination, "-c", "commit.gpgSign=false", "commit-tree",
                              tree, data=message.encode("utf-8"), identity=(name, email)))
    git(destination, "update-ref", "refs/heads/main", initial, "0" * 40)
    if git(destination, "rev-list", "--all", "--count").strip() != b"1":
        raise ValueError("Unexpected candidate history")
    if git(destination, "rev-list", "--parents", "-n", "1", initial).decode().strip() != initial:
        raise ValueError("Candidate commit unexpectedly has parents")
    if checked_oid(git(destination, "rev-parse", initial + "^{tree}")) != tree:
        raise ValueError("Candidate source tree differs")
    refs = git(destination, "for-each-ref", "--format=%(refname)").decode().splitlines()
    if refs != ["refs/heads/main"] or git(destination, "remote").strip():
        raise ValueError("Unexpected candidate refs or remotes")
    final_objects = set(git(destination, "cat-file", "--batch-all-objects",
                            "--batch-check=%(objectname)").decode("ascii").splitlines())
    if final_objects != objects | {initial}:
        raise ValueError("Unexpected candidate objects")
    git(destination, "fsck", "--full", "--no-reflogs")
    return {"source_commit": commit, "source_tree": tree, "candidate_commit": initial,
            "unique_source_blobs": blob_count, "known_retired_blobs_absent": retired_count,
            "commit_count": 1, "refs": refs, "remotes": [],
            "publication_approved": False, "secret_scan_complete": False,
            "source_rights_verified": False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--destination", type=Path, required=True)
    parser.add_argument("--author-name", required=True)
    parser.add_argument("--author-email", required=True)
    args = parser.parse_args()
    print(json.dumps(prepare(args.source, args.commit, args.destination,
                             args.author_name, args.author_email), indent=2))


if __name__ == "__main__":
    main()
