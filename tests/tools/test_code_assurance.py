# SPDX-License-Identifier: Apache-2.0
"""Synthetic protocol and committed-source assurance regression fixtures."""
import importlib.util
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from scripts import source_provenance

# The command is a standalone scripts/ entry point.
sys.modules.setdefault("source_provenance", source_provenance)
from scripts import code_assurance as audit


class AssuranceTests(unittest.TestCase):
    @staticmethod
    def output(count=1, finding=True):
        lines = [f"P\t{rule}\t{'REQUIRED' if rule in audit.REQUIRED else 'ADVISORY'}\ton"
                 for rule in sorted(audit.RULES)]
        lines.append("L\t40\t10\t3")
        if finding and count:
            lines.append("F\t0\tR-03\tREQUIRED\t1")
        lines.extend(f"S\t{i}\tlexical-observation" for i in range(count))
        lines.append("END")
        return ("\n".join(lines) + "\n").encode("ascii")

    def test_complete_protocol_and_strict_floor(self):
        policy, limits, deviations, states, findings = audit.parse_engine_output(
            self.output(), 1, "strict")
        self.assertEqual(set(policy), audit.RULES)
        self.assertEqual(limits, [40, 10, 3])
        self.assertEqual(states, {0: "lexical-observation"})
        self.assertEqual(findings, [{"index": 0, "rule": "R-03", "severity": "REQUIRED", "line": 1}])
        self.assertEqual(deviations, [])
        partial = self.output().replace(b"lexical-observation", b"partial-observation")
        self.assertEqual(audit.parse_engine_output(partial, 1, "strict")[3], {0: "partial-observation"})

    def test_invalid_engine_results_fail_closed(self):
        good = self.output()
        for bad in (good[:-4], good.replace(b"P\tR-03\tREQUIRED\ton", b"P\tR-03\tADVISORY\ton"),
                    good.replace(b"P\tR-03\tREQUIRED\ton", b"P\tR-03\tREQUIRED\toff"),
                    good.replace(b"L\t40\t10\t3", b"L\t41\t10\t3"),
                    good.replace(b"F\t0\t", b"F\t1\t"),
                    good.replace(b"\tREQUIRED\t1", b"\tREQUIRED\t0"),
                    good.replace(b"S\t0\tlexical-observation\n", b""),
                    good.replace(b"END", b"END\nEND")):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                audit.parse_engine_output(bad, 1, "strict")

    def test_digest_changes_with_policy(self):
        self.assertNotEqual(audit.digest({"limit": 3}), audit.digest({"limit": 4}))
        self.assertEqual(audit.digest({"b": 1, "a": 2}), audit.digest({"a": 2, "b": 1}))

    def test_committed_snapshot_and_missing_evidence_block(self):
        with tempfile.TemporaryDirectory(prefix="zew-rac14-") as tmp:
            root = Path(tmp)

            def git(*args):
                return subprocess.run(["git", "-C", str(root), *args], check=True,
                                      capture_output=True, text=True, timeout=20).stdout.strip()

            git("init", "-q")
            git("config", "user.name", "Synthetic fixture")
            git("config", "user.email", "fixture@example.invalid")
            git("config", "commit.gpgsign", "false")
            ledger = root / source_provenance.LEDGER
            ledger.parent.mkdir(parents=True)
            ledger.write_text(json.dumps({"schema": 1, "records": []}), encoding="utf-8")
            source = root / "app.c"
            source.write_bytes(b"int original;\n")
            git("add", ".")
            git("commit", "-qm", "base")
            base = git("rev-parse", "HEAD")
            source.write_bytes(b"void process(void) { strcpy(dst, src); }\n")
            git("add", "app.c")
            git("commit", "-qm", "head")
            head = git("rev-parse", "HEAD")
            source.write_bytes(b"dirty working copy")

            def runner(classes, profile, config, files):
                self.assertEqual(files, [("app.c", b"void process(void) { strcpy(dst, src); }\n")])
                self.assertEqual(config, b"")
                return audit.parse_engine_output(self.output(), len(files), profile), {
                    "java": "fixture", "core_classes_sha256": "a" * 64}

            report = audit.assess(root, root, "strict", base, head, runner)
            self.assertEqual(report["verdict"], "BLOCKED")
            self.assertFalse(report["merge_authorized"])
            self.assertEqual(report["commit"], head)
            self.assertIn("required-source-findings", report["blockers"])
            self.assertIn("trusted-build-evidence-missing", report["blockers"])
            self.assertIn("independent-signoff-not-authenticated", report["blockers"])
            self.assertIn("origin-declarations-incomplete", report["blockers"])
            self.assertEqual(report["findings"][0]["path"], "app.c")
            self.assertNotIn("strcpy", json.dumps(report))
            stale = audit.assess(root, root, "strict", base, base, runner)
            self.assertIn("unexpected-head", stale["blockers"])

            def impossible_location(classes, profile, config, files):
                output = self.output().replace(b"REQUIRED\t1\n", b"REQUIRED\t3\n")
                return audit.parse_engine_output(output, len(files), profile), {
                    "java": "fixture", "core_classes_sha256": "a" * 64}

            invalid = audit.assess(root, root, "strict", base, head, impossible_location)
            self.assertEqual(invalid["verdict"], "ERROR")
            self.assertFalse(invalid["merge_authorized"])
            self.assertFalse(invalid["flash_authorized"])
            self.assertEqual(invalid["findings"], [])
            self.assertIn("evidence-collection-failed", invalid["blockers"])

            def broken(*args):
                raise ValueError("untrusted detail")

            failed = audit.assess(root, root, "strict", base, head, broken)
            self.assertEqual(failed["verdict"], "ERROR")
            self.assertNotIn("untrusted detail", json.dumps(failed))


if __name__ == "__main__":
    unittest.main()
