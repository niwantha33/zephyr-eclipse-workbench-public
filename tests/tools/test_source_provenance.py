# SPDX-License-Identifier: Apache-2.0
import json
from pathlib import Path
import subprocess
import tempfile
import unittest

from scripts import source_provenance as audit


class SourceProvenanceTests(unittest.TestCase):
    @staticmethod
    def record(path, blob="a" * 40):
        return {"path": path, "blob": blob, "origin": "fixture",
                "source": "synthetic test source", "declared_license": "BSD-3-Clause",
                "status": "documented-test-only", "scope": "test only"}

    @staticmethod
    def entry(path, blob="a" * 40, mode="100644"):
        return {"path": path, "object": blob, "mode": mode,
                "type": "blob", "bytes": 1}

    def test_tree_parser_preserves_paths_and_object_identity(self):
        raw = (b"100644 blob " + b"a" * 40 + b" 12\tfile with space\n.py\0"
               + b"160000 commit " + b"b" * 40 + b" -\tsubmodule\0")
        rows = audit.parse_tree(raw)
        self.assertEqual(rows[0]["path"], "file with space\n.py")
        self.assertEqual(rows[0]["bytes"], 12)
        self.assertEqual(rows[1]["type"], "commit")
        self.assertIsNone(rows[1]["bytes"])
        for bad in (raw[:-1], raw + raw, b"broken\0"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                audit.parse_tree(bad)

    def test_device_data_policy_and_unknown_status(self):
        former = "tests/fixtures/svd-vendors/nrf52840_trimmed.svd"
        old = "tests/fixtures/vendor-svd/removed.svd"
        ledger = {"schema": 1, "records": [self.record(former), self.record(old)]}
        clean = audit.inventory("c" * 40, [self.entry("new.py")], ledger)
        self.assertEqual(clean["counts"], {"unreviewed": 1})
        self.assertEqual(clean["device_data_policy_violations"], [])
        self.assertEqual(len(clean["absent_ledger_records"]), 2)
        self.assertFalse(clean["ownership_verified"])
        self.assertFalse(clean["redistribution_approved"])
        for entry in (self.entry(former), self.entry(former, "b" * 40),
                      self.entry(former, mode="120000"), self.entry(old),
                      self.entry("vendor/unknown.SVD.XML"),
                      self.entry("vendor/unknown.pack"), self.entry("vendor/unknown.pdsc"),
                      self.entry("vendor/new.atpack")):
            with self.subTest(entry=entry):
                report = audit.inventory("c" * 40, [entry], ledger)
                self.assertEqual(report["device_data_policy_violations"], [entry["path"]])
        changed = audit.inventory("c" * 40, [self.entry(former, "b" * 40)], ledger)
        self.assertEqual(changed["entries"][0]["status"], "changed-review-pending")
        self.assertNotIn("record", changed["entries"][0])

    def test_spdx_header_is_observation_only(self):
        header = audit.declarations(b"// SPDX-License-Identifier: Apache-2.0\n")
        self.assertEqual(header["declared_spdx"], ["Apache-2.0"])
        self.assertEqual(header["header_state"], "declaration-only")
        self.assertEqual(audit.declarations(b"<!-- SPDX-License-Identifier: BSD-3-Clause -->")[
            "declared_spdx"], ["BSD-3-Clause"])
        self.assertEqual(audit.declarations(b"\0binary")["header_state"], "binary")
        self.assertEqual(audit.declarations(b"no licence declaration")["declared_spdx"], [])
        self.assertEqual(audit.declarations(b"private content")["copyright_marker"], False)

    def test_historical_notice_does_not_allow_device_file(self):
        rp = "tests/fixtures/svd-vendors/rp2040_trimmed.svd"
        notice = "tests/fixtures/svd-vendors/LICENSE-RP2040.txt"
        ledger = {"schema": 1, "records": [self.record(rp),
                  dict(self.record(notice), status="documented-notice")]}
        self.assertEqual(audit.inventory("c" * 40, [self.entry(notice)], ledger)[
            "device_data_policy_violations"], [])
        self.assertEqual(audit.inventory("c" * 40, [self.entry(rp), self.entry(notice)], ledger)[
            "device_data_policy_violations"], [rp])

    def test_duplicate_and_incomplete_ledger_rejected(self):
        record = self.record("a.svd")
        for records in ([record, record], [dict(record, origin="")]):
            with self.subTest(records=records), self.assertRaises(ValueError):
                audit.inventory("c" * 40, [], {"schema": 1, "records": records})

    def test_real_git_snapshot_excludes_dirty_and_untracked_files(self):
        with tempfile.TemporaryDirectory(prefix="zew-provenance-") as tmp:
            root = Path(tmp)

            def git(*args):
                return subprocess.run(["git", "-C", str(root), *args], check=True,
                                      capture_output=True, text=True, timeout=20).stdout.strip()

            git("init", "-q")
            git("config", "user.name", "Synthetic fixture")
            git("config", "user.email", "fixture@example.invalid")
            git("config", "commit.gpgsign", "false")
            (root / "docs").mkdir()
            (root / audit.LEDGER).write_text(json.dumps({"schema": 1, "records": []}),
                                             encoding="utf-8")
            (root / "source.py").write_bytes(b"original\n")
            git("add", ".")
            git("commit", "-qm", "synthetic baseline")
            expected = git("rev-parse", "HEAD")
            first = audit.scan(root)
            self.assertEqual(first["commit"], expected)
            self.assertEqual(first["entry_count"], 2)
            import hashlib
            source = next(row for row in first['entries'] if row['path'] == 'source.py')
            self.assertEqual(source['sha256'], hashlib.sha256(b'original\n').hexdigest())
            (root / "source.py").write_text("changed\n", encoding="utf-8")
            (root / "private-untracked.svd").write_text("not committed", encoding="utf-8")
            self.assertEqual(audit.scan(root), first)
            git("add", "private-untracked.svd")
            git("commit", "-qm", "synthetic device data")
            self.assertEqual(audit.scan(root)["device_data_policy_violations"],
                             ["private-untracked.svd"])


    @staticmethod
    def reviewed(path, blob="a" * 40, decision="evidence-recorded"):
        return dict(SourceProvenanceTests.record(path, blob),
                    rights_review={"reviewer": "Synthetic reviewer", "date": "2026-12-07",
                                   "decision": decision, "evidence": ["NOTICE:fixture"]})

    def test_rights_evidence_states_do_not_imply_approval(self):
        rows = [self.entry("recorded.c"), self.entry("unresolved.c"), self.entry("stale.c", "b" * 40),
                self.entry("legacy.c"), self.entry("unknown.c"), self.entry("link.c", mode="120000")]
        ledger = {"schema": 1, "records": [
            self.reviewed("recorded.c"), self.reviewed("unresolved.c", decision="unresolved"),
            self.reviewed("stale.c"), self.record("legacy.c"), self.reviewed("link.c")]}
        report = audit.inventory("c" * 40, rows, ledger)
        self.assertEqual({row["path"]: row["rights_evidence"] for row in report["entries"]}, {
            "recorded.c": "review-evidence-recorded", "unresolved.c": "review-unresolved",
            "stale.c": "stale-record", "legacy.c": "review-evidence-missing",
            "unknown.c": "missing-record", "link.c": "unsupported-object"})
        self.assertFalse(report["r01_review_authenticated"])
        self.assertFalse(report["ownership_verified"])
        self.assertFalse(report["redistribution_approved"])
        self.assertEqual(sum(report["r01_evidence_counts"].values()), len(rows))

    def test_invalid_rights_metadata_is_rejected(self):
        record = self.reviewed("app.c")
        review = record["rights_review"]
        for invalid in (None, {}, dict(review, decision="approved"),
                        dict(review, date="2026-02-30"), dict(review, date="20261207"),
                        dict(review, reviewer=" "), dict(review, reviewer="a\nb"),
                        dict(review, evidence=[]), dict(review, evidence="notice"),
                        dict(review, evidence=["x"] * 17), dict(review, evidence=["x" * 513]),
                        dict(review, evidence=["\x1b"]), dict(review, unexpected=True)):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                audit.inventory("c" * 40, [self.entry("app.c")],
                                {"schema": 1, "records": [dict(record, rights_review=invalid)]})

    def test_change_review_includes_mode_and_removal_without_rename_inference(self):
        before = [self.entry("same.c"), self.entry("removed.c"), self.entry("changed.c"),
                  self.entry("mode.c")]
        after = [self.entry("same.c"), self.entry("added.c"), self.entry("changed.c", "b" * 40),
                 self.entry("mode.c", mode="100755")]
        report = audit.inventory("c" * 40, after,
                                 {"schema": 1, "records": [self.reviewed("added.c"),
                                                           self.reviewed("changed.c")]})
        diff = audit.change_review("d" * 40, before, report["entries"])
        by_path = {row["path"]: row for row in diff["changes"]}
        self.assertEqual(diff["base_commit"], "d" * 40)
        self.assertEqual(diff["change_count"], 4)
        self.assertNotIn("same.c", by_path)
        self.assertEqual(by_path["removed.c"]["rights_evidence"], "removed-not-reviewed")
        self.assertEqual(by_path["added.c"]["rights_evidence"], "review-evidence-recorded")
        self.assertEqual(by_path["changed.c"]["rights_evidence"], "stale-record")
        self.assertEqual(by_path["mode.c"]["head_mode"], "100755")
        self.assertTrue(all(not row["review_authenticated"] for row in diff["changes"]))

    def test_exact_base_change_review_real_git(self):
        with tempfile.TemporaryDirectory(prefix="zew-r01-") as tmp:
            root = Path(tmp)

            def git(*args):
                return subprocess.run(["git", "-C", str(root), *args], check=True,
                                      capture_output=True, text=True, timeout=20).stdout.strip()

            git("init", "-q")
            git("config", "user.name", "Synthetic fixture")
            git("config", "user.email", "fixture@example.invalid")
            git("config", "commit.gpgsign", "false")
            (root / "docs").mkdir()
            (root / audit.LEDGER).write_text(json.dumps({"schema": 1, "records": []}), encoding="utf-8")
            (root / "old.c").write_text("int original;\n", encoding="utf-8")
            git("add", ".")
            git("commit", "-qm", "base")
            base = git("rev-parse", "HEAD")
            (root / "old.c").unlink()
            (root / "new.c").write_text("int replacement;\n", encoding="utf-8")
            git("add", "-A")
            git("commit", "-qm", "head")
            head = git("rev-parse", "HEAD")
            (root / "new.c").write_text("dirty content", encoding="utf-8")
            report = audit.scan(root, base)
            self.assertEqual(report["commit"], head)
            changes = report["r01_change_review"]["changes"]
            self.assertEqual([(r["path"], r["change"]) for r in changes],
                             [("new.c", "added"), ("old.c", "removed")])
            self.assertEqual(audit.scan(root, head)["r01_change_review"]["change_count"], 0)
            for invalid in ("HEAD", base[:12], "--help", base + "^"):
                with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                    audit.scan(root, invalid)


if __name__ == "__main__":
    unittest.main()
