#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Stage a community installer from the exact activated immutable p2 content."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import urllib.request
import zipfile

from site_tree_digest import digest_site

SHA = re.compile(r"[a-f0-9]{40}\Z")
HASH = re.compile(r"[a-f0-9]{64}\Z")
VERSION = re.compile(r"[0-9]+\.[0-9]+\.[0-9]+\.[0-9]{8,14}\Z")
MEMBER = re.compile(r"(?:p2\.index|(?:content|artifacts)\.(?:jar|xml|xml\.xz)|(?:plugins|features)/[A-Za-z0-9_.-]+\.jar)\Z")
URL = "https://niwantha33.github.io/zephyr-eclipse-workbench-community/updates/"


def git(repo, *args):
    return subprocess.run(["git", "--no-replace-objects", "-C", str(repo), *args],
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                          check=True, timeout=60).stdout


def sha(data):
    return hashlib.sha256(data).hexdigest()


def properties(data):
    result = {}
    for row in data.decode("utf-8").splitlines():
        key, sep, value = row.partition("=")
        if not sep or not key or key in result:
            raise ValueError("Invalid channel properties")
        result[key] = value
    return result


def stage(repo, source, output):
    if not SHA.fullmatch(source):
        raise ValueError("Require exact source commit")
    if output.exists() or output.is_symlink():
        raise ValueError("Output must be new")
    activation = git(repo, "rev-parse", "HEAD").decode().strip()
    channel = properties(git(repo, "show", activation + ":channel.properties"))
    record = json.loads(git(repo, "show", activation + ":community-source.json"))
    version, revision = channel["version"], channel["revision"]
    if not VERSION.fullmatch(version) or not SHA.fullmatch(revision):
        raise ValueError("Invalid channel version or immutable revision")
    if channel["schema"] != "1" or channel["feature"] != "io.github.niwantha33.zew.feature.feature.group":
        raise ValueError("Unexpected channel identity")
    if channel["directory"] != "releases/" + version:
        raise ValueError("Invalid immutable release directory")
    if git(repo, "rev-list", "--parents", "-n", "1", activation).decode().split() != [activation, revision]:
        raise ValueError("Activation does not directly follow immutable package")
    if (set(record) != {"source_commit", "site_sha256", "revision", "version"}
            or record["source_commit"] != source or record["revision"] != revision
            or record["version"] != version or not HASH.fullmatch(record["site_sha256"])):
        raise ValueError("Channel provenance does not match exact source")
    count = int(channel["files"])
    if not 3 <= count <= 100:
        raise ValueError("Invalid channel file count")
    prefix = channel["directory"] + "/"
    files = {}
    total = 0
    for i in range(count):
        field = f"file.{i}."
        name = channel[field + "path"]
        size = int(channel[field + "size"])
        digest = channel[field + "sha256"]
        if (not MEMBER.fullmatch(name) or name in files or not 1 <= size <= 8_388_608
                or not HASH.fullmatch(digest)):
            raise ValueError("Invalid or repeated package member")
        total += size
        if total > 67_108_864:
            raise ValueError("Package exceeds bounded size")
        files[name] = (size, digest)
    if not {"p2.index", "content.jar", "artifacts.jar"}.issubset(files):
        raise ValueError("Missing required p2 metadata")
    # Check both committed trees, not unchecked files in the worktree.
    for commit in (revision, activation):
        rows = git(repo, "ls-tree", "-r", "-z", "--full-tree", commit, "--", prefix)
        seen = set()
        for row in rows.split(b"\0"):
            if not row:
                continue
            meta, path = row.split(b"\t", 1)
            mode, kind, _ = meta.decode("ascii").split()
            name = path.decode("utf-8")
            if not name.startswith(prefix) or mode != "100644" or kind != "blob":
                raise ValueError("Unsafe committed p2 member")
            name = name[len(prefix):]
            if name in seen:
                raise ValueError("Repeated committed member")
            seen.add(name)
        if seen != set(files):
            raise ValueError("Committed package differs from manifest")
    output.mkdir()
    site = output / "updates"
    site.mkdir()
    for name, (size, digest) in files.items():
        data = git(repo, "show", revision + ":" + prefix + name)
        if len(data) != size or sha(data) != digest:
            raise ValueError("Immutable package checksum mismatch")
        if data != git(repo, "show", activation + ":" + prefix + name):
            raise ValueError("Activation changed immutable package")
        destination = site / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(data)
    if digest_site(site) != record["site_sha256"]:
        raise ValueError("Package differs from qualified site digest")
    assets = output / "downloads"
    assets.mkdir()
    archive = assets / f"Zephyr_Eclipse_Workbench_Community_{version}_p2.zip"
    with zipfile.ZipFile(archive, "x", compression=zipfile.ZIP_DEFLATED) as z:
        for name in sorted(files):
            z.write(site / name, name)
    with zipfile.ZipFile(archive) as z:
        if len(z.namelist()) != count or set(z.namelist()) != set(files) or z.testzip():
            raise ValueError("Invalid installer archive")
        for name, (size, digest) in files.items():
            data = z.read(name)
            if len(data) != size or sha(data) != digest:
                raise ValueError("Installer archive differs from qualified bytes")
    (assets / "START_HERE.md").write_text(
        "# Zephyr Eclipse Workbench community preview\n\n"
        "Requires a compatible Eclipse Embedded C/C++ IDE and Java 21.\n"
        "Use Help > Install New Software > Add > Archive; select the p2 ZIP.\n"
        "Review Eclipse's normal licence and trust prompts; restart when asked.\n"
        "This is an unsigned development preview, not a standalone installer.\n"
        "Physical hardware qualification is not asserted.\n", encoding="utf-8")
    (assets / "release-provenance.json").write_text(
        json.dumps({**record, "activation_commit": activation,
                    "archive": archive.name, "archive_sha256": sha(archive.read_bytes())},
                   indent=2) + "\n", encoding="utf-8")
    (assets / "SHA256SUMS.txt").write_text(
        "".join(f"{sha(p.read_bytes())}  {p.name}\n" for p in sorted(assets.iterdir())),
        encoding="utf-8")
    return archive


def verify_https(site):
    # Compare public anonymous bytes to the qualified local site; no credentials.
    digest_site(site)
    for path in sorted(site.rglob("*")):
        if not path.is_file():
            continue
        name = path.relative_to(site).as_posix()
        if not MEMBER.fullmatch(name):
            raise ValueError("Unexpected HTTPS site member")
        url = URL + name
        expected = path.read_bytes()
        with urllib.request.urlopen(url, timeout=30) as response:
            if response.geturl() != url or response.read(len(expected) + 1) != expected:
                raise ValueError("Hosted p2 bytes differ: " + name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    prepare = sub.add_parser("stage")
    prepare.add_argument("--repo", type=Path, required=True)
    prepare.add_argument("--source", required=True)
    prepare.add_argument("--output", type=Path, required=True)
    hosted = sub.add_parser("verify-https")
    hosted.add_argument("--site", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "stage":
        print(stage(args.repo, args.source, args.output))
    else:
        verify_https(args.site)


if __name__ == "__main__":
    main()
