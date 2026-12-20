# SPDX-License-Identifier: Apache-2.0
import subprocess
import tempfile
import unittest
from pathlib import Path
from scripts.public_history_inventory import observe


class PublicHistoryInventoryTests(unittest.TestCase):
    def test_removed_blob_remains_reachable(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            def git(*args):
                return subprocess.check_output(["git", "-C", tmp, *args], stderr=subprocess.STDOUT).decode().strip()
            git("init", "-b", "main")
            git("config", "user.name", "Fixture")
            git("config", "user.email", "fixture@example.invalid")
            path = root / "old.svd"
            path.write_text("synthetic historical fixture", encoding="utf-8")
            git("add", "old.svd")
            git("commit", "-m", "fixture")
            oid = git("rev-parse", "HEAD:old.svd")
            git("rm", "old.svd")
            git("commit", "-m", "remove fixture")
            report = observe(root, {"historical_objects": [{"path": "old.svd", "blob": oid}]})
            self.assertEqual(report["known_historical_objects_reachable"], 1)
            self.assertFalse(report["findings"][0]["present_in_candidate_tree"])
            (root / "renamed.txt").write_text("synthetic historical fixture", encoding="utf-8")
            git("add", "renamed.txt")
            git("commit", "-m", "restore under another name")
            report = observe(root, {"historical_objects": [{"path": "old.svd", "blob": oid}]})
            self.assertTrue(report["findings"][0]["present_in_candidate_tree"])


if __name__ == "__main__":
    unittest.main()
