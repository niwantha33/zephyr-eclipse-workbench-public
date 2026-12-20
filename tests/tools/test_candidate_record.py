# SPDX-License-Identifier: Apache-2.0
"""Candidate record: hashes computed, missing evidence never filled."""
import hashlib
import importlib.util
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location(
    "candidate_record", ROOT / "scripts/candidate_record.py")
record = importlib.util.module_from_spec(spec)
spec.loader.exec_module(record)


class HashTests(unittest.TestCase):
    def test_git_blob_sha_matches_git_empty_blob(self):
        self.assertEqual(
            "e69de29bb2d1d6434b8b29ae775ad8c2e48c5391",
            record.git_blob_sha(b""))

    def test_licence_names(self):
        for name in ("LICENSE", "docs/NOTICE", "THIRD_PARTY_NOTICES.md",
                     "notices/python/pyserial-3.5-LICENSE.txt",
                     "tests/fixtures/svd-vendors/LICENSE-RP2040.txt"):
            self.assertTrue(record.is_licence_file(name), name)
        for name in ("src/Main.java", "docs/LICENSE_AUDIT.md",
                     "README.md"):
            self.assertFalse(record.is_licence_file(name), name)

    def test_artefact_suffixes(self):
        self.assertTrue(record.is_artefact("lib/tool.jar"))
        self.assertTrue(record.is_artefact("board.svd"))
        self.assertFalse(record.is_artefact("src/Main.java"))


class GatesParseTests(unittest.TestCase):
    def test_rows_extracted_states_unbolded(self):
        text = ("| Gate | State | Evidence |\n|---|---|---|\n"
                "| G0 | Open | not run |\n"
                "| CI | **Billing-blocked** | jobs never started |\n")
        self.assertEqual(
            [("G0", "Open"), ("CI", "Billing-blocked")],
            record.parse_gates(text))

    def test_missing_gates_doc_is_empty_not_invented(self):
        self.assertEqual([], record.parse_gates(""))


class CheckoutInventoryTests(unittest.TestCase):
    def test_inventory_hashes_licence_and_artefact_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "LICENSE").write_bytes(b"licence text\n")
            (root / "src").mkdir()
            (root / "src" / "Main.java").write_bytes(b"class Main {}\n")
            (root / "tool.jar").write_bytes(b"PK\x03\x04")
            entries = record.inventory_from_checkout(root)
            by_path = {e["path"]: e for e in entries}
            self.assertEqual(3, len(entries))
            self.assertEqual(
                hashlib.sha256(b"licence text\n").hexdigest(),
                by_path["LICENSE"]["sha256"])
            self.assertEqual(
                hashlib.sha256(b"PK\x03\x04").hexdigest(),
                by_path["tool.jar"]["sha256"])
            self.assertIsNone(by_path["src/Main.java"]["sha256"])
            self.assertEqual(
                record.git_blob_sha(b"class Main {}\n"),
                by_path["src/Main.java"]["blob_sha"])


class FrozenCommitTests(unittest.TestCase):
    def git(self, root, *args):
        return subprocess.check_output(
            ["git", "-C", str(root), *args], stderr=subprocess.PIPE
        ).decode().strip()

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.git(self.root, "init")
        self.git(self.root, "config", "user.email", "test@example.invalid")
        self.git(self.root, "config", "user.name", "Candidate test")
        self.git(self.root, "config", "commit.gpgsign", "false")
        (self.root / "docs").mkdir()
        (self.root / "docs/FINALISE_GATES.md").write_bytes(
            b"| Gate | State | Evidence |\n|---|---|---|\n| G0 | Open | pending |\n")
        (self.root / "LICENSE").write_bytes(b"original\n")
        self.git(self.root, "add", ".")
        self.git(self.root, "commit", "-m", "first")
        self.first = self.git(self.root, "rev-parse", "HEAD")

    def test_frozen_reads_old_commit_not_checkout_or_index(self):
        (self.root / "LICENSE").write_bytes(b"second\n")
        self.git(self.root, "add", "LICENSE")
        self.git(self.root, "commit", "-m", "second")
        (self.root / "LICENSE").write_bytes(b"dirty\n")
        self.git(self.root, "add", "LICENSE")
        (self.root / "docs/FINALISE_GATES.md").write_bytes(
            b"| G0 | falsely closed |\n")
        (self.root / "untracked.jar").write_bytes(b"untracked")
        commit, entries, gates = record.inventory_from_commit(self.root, self.first)
        self.assertEqual(commit, self.first)
        files = {entry["path"]: entry for entry in entries}
        self.assertEqual(set(files), {"LICENSE", "docs/FINALISE_GATES.md"})
        self.assertEqual(files["LICENSE"]["sha256"],
                         hashlib.sha256(b"original\n").hexdigest())
        self.assertEqual(record.parse_gates(gates), [("G0", "Open")])

    def test_invalid_revision_has_no_output(self):
        output = self.root / "candidate.json"
        self.assertEqual(2, record.main([
            "--root", str(self.root), "--commit", "not-a-commit",
            "--frozen", "--output", str(output)]))
        self.assertFalse(output.exists())

    def test_missing_gate_table_is_rejected(self):
        (self.root / "docs/FINALISE_GATES.md").write_bytes(b"no table")
        self.git(self.root, "add", ".")
        self.git(self.root, "commit", "-m", "missing gates")
        with self.assertRaisesRegex(ValueError, "gate checklist"):
            record.inventory_from_commit(self.root, "HEAD")

    def test_unsupported_git_entry_is_rejected(self):
        self.git(self.root, "update-index", "--add", "--cacheinfo",
                 "160000," + self.first + ",submodule")
        self.git(self.root, "commit", "-m", "gitlink")
        with self.assertRaisesRegex(ValueError, "unsupported"):
            record.inventory_from_commit(self.root, "HEAD")

    def test_git_failure_never_falls_back_to_worktree(self):
        with patch.object(record, "git_bytes", side_effect=OSError("no git")):
            self.assertEqual(2, record.main(["--root", str(self.root), "--frozen"]))


class RenderTests(unittest.TestCase):
    def sample(self, frozen=False):
        entries = [
            {"path": "LICENSE", "size": 13, "blob_sha": "a" * 40,
             "sha256": "b" * 64},
            {"path": "src/Main.java", "size": 14, "blob_sha": "c" * 40,
             "sha256": None},
        ]
        return record.build_record(
            "0" * 40, entries, [("G0", "Open")], frozen,
            "2026-12-12 21:34 UTC", "test method")

    def test_provisional_labelled_and_missing_listed(self):
        text = record.render_markdown(self.sample())
        self.assertIn("**provisional**", text)
        self.assertIn("Evidence still missing", text)
        self.assertIn("cannot be its independent reviewer", text)
        self.assertIn("None in the tree", text)

    def test_frozen_labelled(self):
        text = record.render_markdown(self.sample(frozen=True))
        self.assertIn("**frozen**", text)
        self.assertNotIn("regenerate at freeze", text)

    def test_unobserved_hash_said_plainly(self):
        entries = [{"path": "NOTICE", "size": 1, "blob_sha": "d" * 40,
                    "sha256": None}]
        rec = record.build_record("0" * 40, entries, [], False,
                                  "2026-12-12 21:34 UTC", "test")
        self.assertIn("not observed", record.render_markdown(rec))


if __name__ == "__main__":
    unittest.main()
