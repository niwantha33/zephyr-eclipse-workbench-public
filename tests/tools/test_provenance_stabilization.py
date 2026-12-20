# SPDX-License-Identifier: Apache-2.0
"""Malformed ledger regression tests using real committed Git snapshots."""
import contextlib
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from scripts import source_provenance as audit


class ProvenanceStabilizationTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="zew-ledger-regression-")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.git("init", "-q")
        self.git("config", "user.name", "Synthetic fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.git("config", "commit.gpgsign", "false")
        self.git("config", "core.autocrlf", "false")
        self.ledger = self.root / audit.LEDGER
        self.ledger.parent.mkdir()
        (self.root / "app.c").write_bytes(b"int x;\n")
        self.commit_ledger(b'{"schema":1,"records":[]}')
        self.base = self.git("rev-parse", "HEAD")

    def git(self, *args):
        return subprocess.run(["git", "-C", str(self.root), *args], check=True,
                              capture_output=True, timeout=30).stdout.decode("ascii").strip()

    def commit_ledger(self, data):
        self.ledger.write_bytes(data)
        self.git("add", ".")
        self.git("commit", "-qm", "fixture ledger")

    @staticmethod
    def record(path="app.c", blob="a" * 40):
        return {"path": path, "blob": blob, "origin": "fixture", "source": "synthetic",
                "declared_license": "Apache-2.0", "status": "pending", "scope": "fixture"}

    def test_bad_ledger_objects_are_value_errors(self):
        record = self.record()
        for ledger in (None, [], "text", {}, {"schema": True, "records": []},
                       {"schema": 1.0, "records": []}, {"schema": 1, "records": {}},
                       {"schema": 1, "records": [None]}, {"schema": 1, "records": [{}]},
                       {"schema": 1, "records": [record, record]},
                       *({"schema": 1, "records": [bad]} for bad in (
                           dict(record, path=1), dict(record, path=[]), dict(record, path=""),
                           dict(record, path="../app.c"), dict(record, path="/app.c"),
                           dict(record, path="a//b.c"), dict(record, path="a\0b.c"),
                           dict(record, blob=None), dict(record, blob=123),
                           dict(record, origin=" ")))):
            with self.subTest(ledger=ledger), self.assertRaises(ValueError):
                audit.inventory(self.base, [], ledger)
        with self.assertRaises(ValueError):
            audit.parse_change_declarations([])

    def test_actual_committed_malformed_json(self):
        for data in (b'[]', b'{"schema":true,"records":[]}',
                     b'{"schema":1,"records":[{}]}',
                     b'{"schema":1,"records":[],"metadata":NaN}',
                     b'{"schema":1,"records":[],"metadata":1e9999}',
                     b'{"schema":1,"records":[],"schema":1}',
                     b'{"schema":1,"records":[],"deep":' + b'[' * 2000 + b'0' + b']' * 2000 + b'}'):
            self.commit_ledger(data)
            with self.subTest(data=data[:100]), self.assertRaises(ValueError):
                audit.scan(self.root, self.base)

    def test_oversize_ledger_rejected_before_blob_read(self):
        self.commit_ledger(b' ' * (audit.MAX_BLOB_BYTES + 1))
        with patch.object(audit, "git", wraps=audit.git) as calls:
            with self.assertRaises(ValueError):
                audit.scan(self.root)
            self.assertFalse(any("cat-file" in call.args for call in calls.call_args_list))

    def test_cli_failure_has_no_untrusted_data_or_traceback(self):
        self.commit_ledger(b'{"schema":1,"records":[{"path":"SYNTHETIC_PRIVATE_SENTINEL"}]}')
        stdout, stderr = io.StringIO(), io.StringIO()
        with patch.object(audit, "ROOT", self.root), patch("sys.argv", ["source_provenance.py"]), \
                contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            self.assertEqual(audit.main(), 2)
        self.assertEqual(stdout.getvalue(), "")
        self.assertEqual(stderr.getvalue(), "Source provenance evidence unavailable or invalid\n")

    def test_existing_valid_evidence_and_dirty_file_unchanged(self):
        blob = self.git("rev-parse", "HEAD:app.c")
        record = dict(self.record(blob=blob), rights_review={"reviewer": "fixture", "date": "2026-12-08",
                      "decision": "evidence-recorded", "evidence": ["NOTICE:fixture"]})
        self.commit_ledger(json.dumps({"schema": 1, "records": [record]}).encode("ascii"))
        report = audit.scan(self.root, self.base)
        row = next(item for item in report["entries"] if item["path"] == "app.c")
        self.assertEqual(row["rights_evidence"], "review-evidence-recorded")
        self.assertFalse(report["redistribution_approved"])
        self.assertFalse(report["r01_review_authenticated"])
        self.ledger.write_bytes(b'broken dirty ledger')
        self.assertEqual(audit.scan(self.root, self.base), report)


if __name__ == "__main__":
    unittest.main()
