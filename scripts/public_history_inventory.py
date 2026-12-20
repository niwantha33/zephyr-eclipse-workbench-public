# SPDX-License-Identifier: Apache-2.0
"""Read-only exact-blob exposure check for a locally fetched Git repository."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess

SHA = re.compile(r"[0-9a-f]{40}\Z")
REGISTER = Path(__file__).resolve().parents[1] / "docs/public-history-review.json"


def git(root, *args):
    env = dict(os.environ, GIT_NO_LAZY_FETCH="1", GIT_OPTIONAL_LOCKS="0",
               GIT_TERMINAL_PROMPT="0")
    result = subprocess.run(["git", "--no-replace-objects", "-C", str(root), *args],
                            check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                            env=env, timeout=180)
    if len(result.stdout) > 128 * 1024 * 1024:
        raise ValueError("Git observation exceeds report bound")
    return result.stdout


def observe(root, register, candidate="refs/heads/main"):
    if git(root, "rev-parse", "--is-shallow-repository").strip() != b"false":
        raise ValueError("A shallow clone cannot support history review")
    if not candidate.startswith("refs/heads/"):
        raise ValueError("Use an explicit local branch ref")
    commit = git(root, "rev-parse", "--verify", candidate + "^{commit}").decode().strip()
    if not SHA.fullmatch(commit):
        raise ValueError("Expected a SHA-1 candidate commit")
    refs = []
    for row in git(root, "for-each-ref", "--format=%(refname)%00%(objectname)").decode().splitlines():
        name, oid = row.split("\0")
        if not SHA.fullmatch(oid) or name.startswith("refs/replace/"):
            raise ValueError("Unexpected ref or replacement object")
        refs.append({"ref": name, "object": oid})
    objects = set()
    for row in git(root, "rev-list", "--objects", "--all", "--missing=print",
                   "--no-object-names").decode().splitlines():
        if not SHA.fullmatch(row):
            raise ValueError("Missing or invalid reachable object; fetch complete history")
        objects.add(row)
    candidate_objects = set()
    for row in git(root, "ls-tree", "-r", "--full-tree", "-z", commit).split(b"\0"):
        if row:
            meta, _ = row.split(b"\t", 1)
            mode, kind, oid = meta.decode().split()
            if kind == "blob":
                candidate_objects.add(oid)
    findings = []
    seen = set()
    for row in register["historical_objects"]:
        oid = row["blob"]
        if not SHA.fullmatch(oid) or oid in seen:
            raise ValueError("Invalid or duplicate reviewed blob")
        seen.add(oid)
        findings.append({"historical_path": row["path"], "blob": oid,
                         "reachable_from_local_refs": oid in objects,
                         "present_in_candidate_tree": oid in candidate_objects})
    return {"schema": 1, "candidate_commit": commit, "refs": refs,
            "reachable_object_count": len(objects), "findings": findings,
            "known_historical_objects_reachable": sum(x["reachable_from_local_refs"] for x in findings),
            "limitations": ["Local refs only; not a complete GitHub surface inventory",
                            "Exact known blobs only, not variants, embedded copies or secret scanning",
                            "Absence is not proof of rights or a publication decision"]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, required=True)
    parser.add_argument("--candidate", default="refs/heads/main")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = observe(args.repo, json.loads(REGISTER.read_text(encoding="utf-8")), args.candidate)
    with args.output.open("x", encoding="utf-8") as stream:
        json.dump(result, stream, indent=2)
        stream.write("\n")
    print("Known historical objects reachable:", result["known_historical_objects_reachable"])


if __name__ == "__main__":
    main()
