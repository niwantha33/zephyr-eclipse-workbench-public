# SPDX-License-Identifier: Apache-2.0
import json
from pathlib import Path
import tempfile
import unittest

from scripts import prepare_clean_source_repository as clean


class CleanSourceRepositoryTests(unittest.TestCase):
    def test_isolated_exact_tree_without_old_history(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            src = root / "original"
            src.mkdir()
            clean.git(src, "init", "--template=", "--initial-branch=main")
            for name in ("LICENSE", "NOTICE", "THIRD_PARTY_NOTICES.md"):
                (src / name).write_text("synthetic attribution\n")
            (src / "old.txt").write_text("retired material\n")
            clean.git(src, "add", ".")
            clean.git(src, "commit", "-m", "old", identity=("Test", "test@example.invalid"))
            old = clean.checked_oid(clean.git(src, "rev-parse", "HEAD"))
            blob = clean.checked_oid(clean.git(src, "rev-parse", "HEAD:old.txt"))
            clean.git(src, "branch", "historical", old)
            clean.git(src, "tag", "old-release", old)
            (src / "old.txt").unlink()
            (src / "docs").mkdir()
            (src / clean.REGISTER).write_text(json.dumps({
                "schema": 1, "historical_objects": [{"blob": blob}]}))
            (src / "current.txt").write_bytes(b"current source\n")
            clean.git(src, "add", "-A")
            clean.git(src, "commit", "-m", "current", identity=("Test", "test@example.invalid"))
            head = clean.checked_oid(clean.git(src, "rev-parse", "HEAD"))
            (src / "current.txt").write_text("uncommitted change\n")
            (src / "private.txt").write_text("untracked\n")
            destination = root / "candidate.git"
            report = clean.prepare(src, head, destination, "Test", "test@example.invalid")
            self.assertEqual(report["commit_count"], 1)
            self.assertFalse(report["publication_approved"])
            self.assertEqual(clean.git(destination, "show", "main:current.txt"), b"current source\n")
            self.assertEqual(clean.git(src, "rev-parse", "HEAD").decode().strip(), head)
            self.assertIn("historical", clean.git(src, "branch").decode())
            objects = clean.git(destination, "cat-file", "--batch-all-objects",
                                "--batch-check=%(objectname)").decode().splitlines()
            self.assertNotIn(old, objects)
            self.assertNotIn(blob, objects)
            self.assertNotIn(head, objects)
            with self.assertRaisesRegex(ValueError, "must not exist"):
                clean.prepare(src, head, destination, "Test", "test@example.invalid")
            with self.assertRaisesRegex(ValueError, "outside"):
                clean.prepare(src, head, src / "candidate", "Test", "test@example.invalid")
            # A renamed copy of a retired blob must still be refused.
            (src / "renamed.txt").write_text("retired material\n")
            clean.git(src, "add", "renamed.txt")
            clean.git(src, "commit", "-m", "bad", identity=("Test", "test@example.invalid"))
            bad = clean.checked_oid(clean.git(src, "rev-parse", "HEAD"))
            with self.assertRaisesRegex(ValueError, "retired"):
                clean.prepare(src, bad, root / "rejected.git", "Test", "test@example.invalid")
            self.assertFalse((root / "rejected.git").exists())


if __name__ == "__main__":
    unittest.main()
