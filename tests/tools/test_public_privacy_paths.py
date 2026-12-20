# SPDX-License-Identifier: Apache-2.0
import json
from contextlib import redirect_stdout, redirect_stderr
import io
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from scripts import public_privacy_paths as audit


class PrivacyPathTests(unittest.TestCase):
    def git(self, *args):
        return subprocess.check_output(
            ["git", "-C", str(self.root), *args],
            stderr=subprocess.PIPE).decode().strip()

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.git("init", "-q")
        self.git("config", "user.name", "Synthetic fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.git("config", "commit.gpgsign", "false")
        (self.root / "README.md").write_text("fixture", encoding="utf-8")
        self.git("add", ".")
        self.git("commit", "-qm", "base")
        self.base = self.git("rev-parse", "HEAD")

    def test_categories(self):
        for path in ("nested/.ENV.dev", "nested/a.P12", ".ssh/config",
                     "x/.metadata/data", "logs/trace.pcapng",
                     "credentials.json", "local.properties"):
            self.assertTrue(audit.classify(path), path)
        for path in (".env.example", "docs/security.md", "src/key.c"):
            self.assertFalse(audit.classify(path), path)

    def test_clean_history_ignores_untracked_files(self):
        (self.root / ".env").write_text("synthetic", encoding="utf-8")
        self.assertEqual(audit.scan(self.root)["flagged_path_count"], 0)

    def test_deleted_and_other_branch_paths_are_counted_without_disclosure(self):
        self.git("checkout", "-qb", "fixture")
        (self.root / "private diagnostic.log").write_text("fixture", encoding="utf-8")
        self.git("add", ".")
        self.git("commit", "-qm", "add")
        self.git("rm", "private diagnostic.log")
        self.git("commit", "-qm", "remove")
        self.git("checkout", "-q", "--detach", self.base)
        output = io.StringIO()
        with redirect_stdout(output):
            self.assertEqual(1, audit.main(["--root", str(self.root)]))
        report = json.loads(output.getvalue())
        self.assertEqual(report["flagged_path_count"], 1)
        self.assertNotIn("private diagnostic", output.getvalue())
        self.assertFalse(report["public_release_approved"])

    def test_detached_head_is_included(self):
        self.git("checkout", "-q", "--detach", self.base)
        (self.root / "secrets.json").write_text("{}", encoding="utf-8")
        self.git("add", ".")
        self.git("commit", "-qm", "detached")
        self.assertEqual(audit.scan(self.root)["flagged_path_count"], 1)

    def test_shallow_and_replace_refs_rejected(self):
        with patch.object(audit, "git", return_value=b"true\n"):
            with self.assertRaisesRegex(ValueError, "Shallow"):
                audit.scan(self.root)
        self.git("update-ref", "refs/replace/" + self.base, self.base)
        with self.assertRaisesRegex(ValueError, "replacement"):
            audit.scan(self.root)

    def test_failure_output_is_generic(self):
        err = io.StringIO()
        with patch.object(audit, "git", side_effect=OSError("private filename")):
            with redirect_stderr(err):
                self.assertEqual(2, audit.main(["--root", str(self.root)]))
        self.assertNotIn("private filename", err.getvalue())


if __name__ == "__main__":
    unittest.main()
