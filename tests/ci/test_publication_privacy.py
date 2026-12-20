# SPDX-License-Identifier: Apache-2.0
"""Prevent unnecessary personal identity fields from returning to public source."""
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]


class PublicationPrivacyTests(unittest.TestCase):
    def test_provenance_retains_commit_and_account_not_display_name(self):
        ledger = json.loads((ROOT / "docs/source-provenance-ledger.json").read_text(encoding="utf-8"))
        entries = [r["github_introduction"] for r in ledger["records"] if "github_introduction" in r]
        self.assertGreaterEqual(len(entries), 10)
        for entry in entries:
            self.assertNotIn("commit_author", entry)
            self.assertRegex(entry["commit"], r"^[0-9a-f]{40}$")
            self.assertTrue(entry["author_login"])
            self.assertTrue(entry["url"])

    def test_about_uses_public_account_attribution(self):
        ui = ROOT / "plugins/io.github.niwantha33.zew.ui/src/io/github/niwantha33/zew/ui/VersionHandler.java"
        self.assertIn("Author: niwantha33", ui.read_text(encoding="utf-8"))

    def test_rights_worksheet_does_not_copy_commit_display_name(self):
        text = (ROOT / "docs/REL06_OWNER_CONFIRMATION.md").read_text(encoding="utf-8")
        self.assertNotIn("with commit author name", text)
        self.assertIn("No claim of rights clearance", text)


if __name__ == "__main__":
    unittest.main()
