#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Local read-only candidate checks with an independently installed Gitleaks.

No upload, publication, auto-installation, raw secret output or rights approval.
"""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile

from prepare_clean_source_repository import checked_oid, environment, git, source_objects


def run_scan(executable, repo):
    # Keep even redacted reports private and temporary; never print tool output.
    with tempfile.TemporaryDirectory(prefix="zew-secret-review-") as directory:
        report = Path(directory) / "findings.json"
        config = Path(directory) / "default.toml"
        config.write_text("[extend]\nuseDefault = true\n", encoding="utf-8")
        ignore = Path(directory) / "empty-ignore"
        ignore.write_bytes(b"")
        env = environment()
        for key in list(env):
            if key.upper().startswith("GITLEAKS_"):
                env.pop(key)
        result = subprocess.run([
            str(executable), "git", "--redact=100", "--no-banner",
            "--config", str(config), "--gitleaks-ignore-path", str(ignore),
            "--ignore-gitleaks-allow", "--log-opts=--all",
            "--report-format=json", "--report-path", str(report),
            "--exit-code=10", str(repo),
        ], cwd=directory, env=env, stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL, timeout=180)
        if result.returncode not in (0, 10) or not report.is_file():
            raise ValueError("Gitleaks execution incomplete; inspect locally without sharing secrets")
        if report.stat().st_size > 16 * 1024 * 1024:
            raise ValueError("Gitleaks report exceeds review bound")
        rows = json.loads(report.read_text(encoding="utf-8"))
        if not isinstance(rows, list) or any(not isinstance(row, dict) for row in rows):
            raise ValueError("Unexpected Gitleaks report structure")
        if (result.returncode == 0) != (len(rows) == 0):
            raise ValueError("Gitleaks result and report disagree")
        return len(rows)


def check(source, commit, candidate, executable, scanner=run_scan):
    source = source.resolve(strict=True)
    candidate = candidate.resolve(strict=True)
    executable = executable.resolve(strict=True)
    if not executable.is_file():
        raise ValueError("Select an independently installed Gitleaks executable")
    tree, objects, _, retired = source_objects(source, commit)
    if git(candidate, "rev-parse", "--is-bare-repository").strip() != b"true":
        raise ValueError("Expected isolated bare source candidate")
    head = checked_oid(git(candidate, "rev-parse", "refs/heads/main"))
    if git(candidate, "rev-list", "--parents", "--all").decode().splitlines() != [head]:
        raise ValueError("Candidate must have exactly one parentless commit")
    if checked_oid(git(candidate, "rev-parse", head + "^{tree}")) != tree:
        raise ValueError("Candidate tree differs from reviewed source")
    if git(candidate, "for-each-ref", "--format=%(refname)").decode().splitlines() != ["refs/heads/main"]:
        raise ValueError("Candidate has unexpected refs")
    if git(candidate, "remote").strip():
        raise ValueError("Candidate must have no remote")
    actual = set(git(candidate, "cat-file", "--batch-all-objects",
                     "--batch-check=%(objectname)").decode().splitlines())
    if actual != objects | {head}:
        raise ValueError("Unexpected candidate object store")
    git(candidate, "fsck", "--full", "--no-reflogs")
    version = subprocess.run([str(executable), "version"], env=environment(),
                             stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                             check=True, timeout=15).stdout.decode().strip()
    if version not in ("8.30.1", "v8.30.1"):
        raise ValueError("Use the reviewed Gitleaks 8.30.1 version")
    findings = scanner(executable, candidate)
    if type(findings) is not int or findings < 0:
        raise ValueError("Invalid scanner finding count")
    return {"source_commit": commit, "candidate_commit": head, "source_tree": tree,
            "known_retired_blobs_absent": retired, "gitleaks_version": version,
            "gitleaks_findings": findings, "gitleaks_check_passed": findings == 0,
            "source_rights_verified": False, "publication_approved": False,
            "limitations": "Known patterns only; no complete secret, rights, or publication clearance"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--candidate", type=Path, required=True)
    parser.add_argument("--gitleaks", type=Path, required=True)
    args = parser.parse_args()
    try:
        report = check(args.source, args.commit, args.candidate, args.gitleaks)
    except (ValueError, OSError, subprocess.SubprocessError):
        # Do not propagate tool output or raw findings.
        print("FAIL CLOSED: candidate review incomplete; inspect locally.")
        return 2
    print(json.dumps(report, indent=2))
    return 0 if report["gitleaks_check_passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
