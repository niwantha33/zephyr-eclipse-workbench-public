#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Collect read-only AI source dependency and licence review evidence."""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys
import tempfile

import ai_source_pins as pins

MAX_TREE = 32 * 1024**2
MAX_NOTICE = 1024**2
MAX_METADATA = 128 * 1024
MAX_NOTICES = 512
NOTICE = re.compile(r"(?:licen[cs]e|copying|notice|copyright|third[-_ ]party(?:[-_ ]notices?)?)(?:[._-].*)?", re.I)


def git_bytes(git, directory, env, args, limit):
    # Never run project scripts, filters or check out a different revision.
    # Temporary output avoids buffering an arbitrarily large tree in RAM.
    with tempfile.TemporaryFile() as output:
        subprocess.run([str(git), "--no-replace-objects", "-C", str(directory), *args],
                       stdin=subprocess.DEVNULL, stdout=output, stderr=subprocess.DEVNULL,
                       env=env, check=True, timeout=90, shell=False)
        if output.tell() > limit:
            raise ValueError("Git evidence exceeds inspection limit")
        output.seek(0)
        return output.read()


def parse_tree(raw):
    if raw and not raw.endswith(b"\0"):
        raise ValueError("Incomplete Git tree")
    entries = {}
    for item in raw.split(b"\0")[:-1]:
        header, name = item.split(b"\t", 1)
        mode, kind, sha = header.decode("ascii").split()
        path = name.decode("utf-8", errors="strict")
        parts = path.split("/")
        if (any(part in ("", ".", "..") for part in parts) or "\\" in path
                or any(ord(c) < 32 or ord(c) == 127 for c in path)
                or path in entries or not pins.SHA.fullmatch(sha)
                or (mode, kind) not in (("100644", "blob"), ("100755", "blob"),
                                        ("120000", "blob"), ("160000", "commit"))):
            raise ValueError("Invalid or unsupported Git tree entry")
        entries[path] = (mode, kind, sha)
    return entries


def read_blob(read, sha, limit):
    size = int(read(["cat-file", "-s", sha], 64))
    if not 0 <= size <= limit:
        raise ValueError("Source evidence blob exceeds inspection limit")
    data = read(["cat-file", "blob", sha], limit)
    if len(data) != size or hashlib.sha1(b"blob " + str(size).encode() + b"\0" + data).hexdigest() != sha:
        raise ValueError("Git blob identity mismatch")
    return {"git_blob": sha, "sha256": hashlib.sha256(data).hexdigest(), "size": size}, data


def module_dependencies(data):
    import yaml
    payload = yaml.load(data, Loader=yaml.BaseLoader)
    if not isinstance(payload, dict):
        raise ValueError("Invalid module metadata")
    build = payload.get("build", {})
    if not isinstance(build, dict):
        raise ValueError("Invalid module build metadata")
    depends = build.get("depends", [])
    if (not isinstance(depends, list) or len(depends) > 256
            or any(not isinstance(name, str) or not name or len(name) > 128 for name in depends)
            or len(set(depends)) != len(depends)):
        raise ValueError("Invalid declared module dependencies")
    name = payload.get("name")
    if name is not None and (not isinstance(name, str) or not name or len(name) > 128):
        raise ValueError("Invalid declared module name")
    return name, depends


def inspect_source(read, commit):
    if not pins.SHA.fullmatch(commit):
        raise ValueError("Exact commit required")
    entries = parse_tree(read(["ls-tree", "-r", "-z", "--full-tree", commit], MAX_TREE))
    notices, gitlinks, review_flags = [], [], []
    metadata = None
    declared_name, depends = None, []
    for path, (mode, kind, sha) in sorted(entries.items()):
        if kind == "commit":
            gitlinks.append({"path": path, "commit": sha, "review": "unresolved"})
            continue
        if (NOTICE.fullmatch(PurePosixPath(path).name)
                or any(part.lower() in ("licenses", "licences") for part in PurePosixPath(path).parts[:-1])):
            if len(notices) >= MAX_NOTICES:
                raise ValueError("Too many notice candidates for bounded review")
            if mode == "120000":
                notices.append({"path": path, "git_blob": sha, "state": "symlink-unreviewed"})
            else:
                identity, _ = read_blob(read, sha, MAX_NOTICE)
                notices.append(dict(identity, path=path, state="review-required"))
        if path == "zephyr/module.yml":
            if mode == "120000":
                raise ValueError("Module metadata must be a regular tracked file")
            metadata, data = read_blob(read, sha, MAX_METADATA)
            declared_name, depends = module_dependencies(data)
    if not any(n["state"] == "review-required" and n["size"] > 0 for n in notices):
        review_flags.append("no-readable-notice-candidate")
    if gitlinks:
        review_flags.append("submodule-source-not-inspected")
    return {"notices": notices, "gitlinks": gitlinks, "module_metadata": metadata,
            "declared_name": declared_name, "declared_dependencies": depends,
            "review_flags": review_flags, "licence_expression": None, "review": "pending"}


def build_report(record, release, inspect):
    base = pins.collect(record, release)
    # West membership is not an actual compile/link dependency.
    nodes = [{"id": "zephyr", "commit": base["zephyr_commit"], "scope": "zephyr-source",
              "evidence": inspect("zephyr", base["zephyr_commit"])}]
    edges = []
    for module in sorted(record["modules"], key=lambda m: m["name"]):
        name = module["name"]
        node = {"id": "west:" + name, "commit": module["commit"],
                "scope": "west-membership", "origin": pins.public_origin(module.get("url")),
                "evidence": None}
        if name in pins.CANDIDATES:
            node["evidence"] = inspect(module["path"], module["commit"])
        nodes.append(node)
        edges.append({"from": "zephyr", "to": node["id"], "kind": "west-membership"})
    aliases = {}
    for node in nodes:
        if node["id"].startswith("west:"):
            aliases.setdefault(node["id"][5:], set()).add(node["id"])
            evidence = node["evidence"]
            if evidence and evidence["declared_name"]:
                aliases.setdefault(evidence["declared_name"], set()).add(node["id"])
    for node in nodes:
        evidence = node["evidence"]
        if evidence is None:
            continue
        for name in evidence["declared_dependencies"]:
            targets = aliases.get(name, set())
            # An uninspected module may declare an alias that changes resolution.
            # Record candidates only, never an authoritative resolved edge.
            edges.append({"from": node["id"], "kind": "declared-module-dependency",
                          "name": name, "candidate_targets": sorted(targets),
                          "state": "review-required"})
    return dict(base, kind="ai-source-licence-evidence", status="PARTIAL_SOURCE_GRAPH",
                nodes=nodes, edges=edges, complete_dependency_graph=False,
                linked_firmware_graph=False, host_wheel_graph=False,
                notice_review_complete=False)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--release", choices=sorted(pins.RELEASES), required=True)
    parser.add_argument("--python", type=Path, required=True)
    parser.add_argument("--git", type=Path, required=True)
    args = parser.parse_args(argv)
    root = args.root.resolve(strict=True)
    workspace = (root / "workspace").resolve(strict=True)
    if not workspace.is_relative_to(root):
        raise ValueError("Workspace escapes managed installation")
    python, git = args.python.resolve(strict=True), args.git.resolve(strict=True)
    sys.path.insert(0, str(pins.TOOLS))
    import release_sources as sources
    env = sources.source_environment(root, workspace, python, git)
    env.update(GIT_NO_REPLACE_OBJECTS="1", GIT_NO_LAZY_FETCH="1", GIT_ALLOW_PROTOCOL="")
    record = sources.verify_candidate(workspace, python, git, tool_root=root)

    def inspect(relative, commit):
        directory = (workspace / relative).resolve(strict=True)
        if not directory.is_relative_to(workspace):
            raise ValueError("Source directory escapes selected workspace")
        def read(args, limit):
            return git_bytes(git, directory, env, args, limit)
        if read(["rev-parse", "HEAD"], 128).decode().strip() != commit:
            raise ValueError("Source commit changed during inspection")
        return inspect_source(read, commit)

    report = build_report(record, args.release, inspect)
    if sources.verify_candidate(workspace, python, git, tool_root=root) != record:
        raise ValueError("Source identity changed during inspection")
    return report


if __name__ == "__main__":
    try:
        print(json.dumps(main(), indent=2, sort_keys=True))
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError) as error:
        print("ERROR: " + str(error), file=sys.stderr)
        sys.exit(2)
