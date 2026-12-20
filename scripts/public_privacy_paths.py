# SPDX-License-Identifier: Apache-2.0
"""Read-only sensitive-path triage across locally reachable Git history.

Counts only: no paths, contents, author identities or secrets in stdout.
This complements content scanners; it is not public-release approval.
"""
import argparse
from collections import Counter
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
MAX_OUTPUT = 64 * 1024 * 1024
OID = re.compile(rb"[0-9a-f]{40}")
KEY_EXTENSIONS = (".pem", ".key", ".p12", ".pfx", ".jks", ".keystore")
CAPTURE_EXTENSIONS = (".log", ".dmp", ".pcap", ".pcapng", ".sqlite", ".sqlite3")
LOCAL_DIRS = {".ssh", ".aws", ".gnupg", ".kube", ".metadata", ".zew-build",
              ".venv", "__pycache__"}


def classify(path):
    """Return narrow review categories, not a determination of sensitivity."""
    parts = path.lower().split("/")
    name = parts[-1]
    rules = set()
    if any(part in LOCAL_DIRS for part in parts[:-1]):
        rules.add("machine-local-directory")
    if ((name == ".env" or name.startswith(".env."))
            and name != ".env.example"):
        rules.add("environment-file")
    if (name in {"id_rsa", "id_ed25519", "id_ecdsa", "id_dsa", ".netrc",
                 ".git-credentials", ".pypirc", "credentials", "secrets",
                 "credentials.json", "secrets.json", "credentials.ini",
                 "secrets.yaml", "secrets.yml", "local.properties"}
            or name.endswith(KEY_EXTENSIONS)):
        rules.add("credential-or-key-file")
    if name.endswith(CAPTURE_EXTENSIONS):
        rules.add("diagnostic-or-capture-file")
    return rules


def git(root, *args):
    env = dict(os.environ, GIT_NO_LAZY_FETCH="1", GIT_OPTIONAL_LOCKS="0",
               GIT_TERMINAL_PROMPT="0")
    result = subprocess.run(
        ["git", "--no-replace-objects", "-C", str(root), *args],
        check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        timeout=180, env=env)
    if len(result.stdout) > MAX_OUTPUT:
        raise ValueError("Git result exceeds review limit")
    return result.stdout


def ref_snapshot(root):
    refs = git(root, "for-each-ref", "--format=%(refname)%00%(objectname)")
    for row in refs.splitlines():
        name, oid = row.split(b"\0")
        if name.startswith(b"refs/replace/") or not OID.fullmatch(oid):
            raise ValueError("Unsupported or replacement ref")
    head = git(root, "rev-parse", "--verify", "HEAD^{commit}").strip()
    if not OID.fullmatch(head):
        raise ValueError("Invalid HEAD")
    return head, refs


def scan(root):
    if git(root, "rev-parse", "--is-shallow-repository").strip() != b"false":
        raise ValueError("Shallow repository")
    head, refs = ref_snapshot(root)
    objects = git(root, "rev-list", "--objects", "--all", "HEAD",
                  "--missing=print", "--no-object-names")
    if not objects or any(not OID.fullmatch(row) for row in objects.splitlines()):
        raise ValueError("Missing or invalid reachable object")
    raw = git(root, "log", "--all", "HEAD", "--full-history", "--format=",
              "--name-only", "-z", "--root", "-m", "--no-renames",
              "--no-show-signature", "--no-ext-diff")
    if raw and not raw.endswith(b"\0"):
        raise ValueError("Truncated history path inventory")
    paths = {os.fsdecode(p) for p in raw.split(b"\0") if p}
    counts = Counter()
    flagged = 0
    for path in paths:
        categories = classify(path)
        if categories:
            flagged += 1
            counts.update(categories)
    if ref_snapshot(root) != (head, refs):
        raise ValueError("Repository refs changed during review")
    return {
        "schema": 1, "head": head.decode("ascii"),
        "local_ref_count": len(refs.splitlines()),
        "distinct_historical_path_count": len(paths),
        "flagged_path_count": flagged,
        "category_counts": dict(sorted(counts.items())),
        "scope": "locally reachable refs and HEAD; filename triage only",
        "public_release_approved": False,
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    args = parser.parse_args(argv)
    try:
        report = scan(args.root)
    except (OSError, ValueError, subprocess.SubprocessError):
        # Git errors and paths may contain private information.
        print("Privacy path inventory unavailable or incomplete", file=sys.stderr)
        return 2
    print(json.dumps(report, sort_keys=True))
    return int(report["flagged_path_count"] != 0)


if __name__ == "__main__":
    raise SystemExit(main())
