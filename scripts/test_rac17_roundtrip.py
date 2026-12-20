#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Exercise real Git -> Java rule engine -> Python CLI -> Studio report adapter.

Synthetic source only. No target execution, merge, credentials, hardware or
new downloads. Run after compiling the normal core test classes.
"""
import argparse
import json
from pathlib import Path
import subprocess
import sys
import tempfile

import code_assurance as assurance

ROOT = Path(__file__).resolve().parents[1]


def check(value, label):
    if not value:
        raise AssertionError(label)


def run(classes):
    with tempfile.TemporaryDirectory(prefix="zew-rac17-") as directory:
        root = Path(directory)

        def git(*args):
            return subprocess.run(["git", "-C", str(root), *args], check=True,
                                  capture_output=True, timeout=30).stdout.decode("utf-8").strip()

        git("init", "-q")
        git("config", "user.name", "Synthetic RAC fixture")
        git("config", "user.email", "fixture@example.invalid")
        git("config", "commit.gpgsign", "false")
        git("config", "core.autocrlf", "false")
        (root / "src").mkdir()
        (root / "docs").mkdir()
        (root / "docs/source-provenance-ledger.json").write_bytes(b'{"schema":1,"records":[]}\n')
        (root / "src/main.c").write_bytes(b"int main(void) { return 0; }\n")
        git("add", ".")
        git("commit", "-qm", "base")
        base = git("rev-parse", "HEAD")
        (root / "src/main.c").write_bytes(b"#if CONFIG_GPIO\nvoid tick(void) { step(); }\n#endif\n")
        (root / "src/unsafe.cpp").write_bytes(b"void process() { std::sprintf(dst, fmt); }\n")
        (root / "src/oversize.c").write_bytes(b" " * (assurance.MAX_FILE + 1))
        (root / ".zew-rules").write_bytes(b"off:\n  - R-03\nseverity:\n  REL-01: advisory\n")
        git("add", ".")
        git("commit", "-qm", "candidate")
        head = git("rev-parse", "HEAD")
        # A dirty working copy must not replace the committed unsafe fixture.
        (root / "src/unsafe.cpp").write_bytes(b"void process() {}\n")
        (root / "src/untracked.c").write_bytes(b"void untracked(void) {}\n")

        def cli(profile, expected):
            result = subprocess.run(
                [sys.executable, str(ROOT / "scripts/code_assurance.py"), "--root", str(root),
                 "--classes", str(classes), "--profile", profile, "--base-commit", base,
                 "--expected-head", expected],
                capture_output=True, timeout=150, check=False)
            check(result.returncode == (1 if profile == "strict" else 0), "CLI exit contract")
            report = json.loads(result.stdout)
            check(report["commit"] == head and report["base_commit"] == base, "exact Git identity")
            check(report["merge_authorized"] is False and report["flash_authorized"] is False,
                  "no operation authorization")
            return report, result.stdout

        strict, raw = cli("strict", head)
        states = {row["path"]: row["state"] for row in strict["sources"]}
        check(states["src/main.c"] == "partial-observation", "conditional C coverage")
        check(states["src/oversize.c"] == "unassessed", "oversize input coverage")
        check("src/untracked.c" not in states, "committed scope")
        check(any(f["rule"] == "R-03" and f["severity"] == "REQUIRED"
                  and f["path"] == "src/unsafe.cpp" for f in strict["findings"]),
              "real C++ scanner and strict floor")
        check("rules-disabled" in strict["deviations"], "suppression recorded")
        check("required-severity-downgrade" in strict["deviations"], "downgrade recorded")
        for blocker in ("source-input-unassessed-or-truncated", "origin-declarations-incomplete",
                        "trusted-build-evidence-missing", "independent-signoff-not-authenticated"):
            check(blocker in strict["blockers"], blocker)
        check(b"std::sprintf" not in raw, "source redaction")
        advisory, _ = cli("advisory", head)
        check(advisory["verdict"] == "REVIEW_REQUIRED", "advisory does not pass")
        check(not any(f["rule"] == "R-03" for f in advisory["findings"]), "advisory config retained")
        stale, _ = cli("strict", base)
        check("unexpected-head" in stale["blockers"], "stale head rejected")
        output = root / "strict.json"
        output.write_bytes(raw)
        subprocess.run([assurance.java_tool(), "-cp", str(classes),
                        "CodeAssuranceReportRoundTrip", str(output), head],
                       check=True, timeout=30)
        print("RAC17 real Git/CLI/Studio round trip PASS")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classes", required=True, type=Path)
    args = parser.parse_args()
    run(args.classes.resolve())
