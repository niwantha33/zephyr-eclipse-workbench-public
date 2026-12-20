# SPDX-License-Identifier: Apache-2.0
import io
import unittest
import zipfile
from scripts import historical_release_inventory as audit


class HistoricalReleaseInventoryTests(unittest.TestCase):
    def archive(self, files):
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as z:
            for name, content in files.items():
                z.writestr(name, content)
        return buffer.getvalue()

    def test_historical_findings_are_reported(self):
        data = self.archive({"LICENSE": b"Apache", "x.pyc": b"cache",
                             "renamed.dat": b"\x7fELF", "chip.svd": b"xml"})
        report = audit.jar_report(data, b"Apache")
        self.assertTrue(report["apache_licence_matches"])
        self.assertFalse(report["dedicated_notice_present"])
        self.assertEqual(report["cache_members"], ["x.pyc"])
        self.assertEqual(report["excluded_named_members"], ["chip.svd"])
        self.assertEqual(report["selected_binary_signatures"], ["renamed.dat"])

    def test_unsafe_archive(self):
        with self.assertRaises(ValueError):
            audit.zip_entries(self.archive({"../unsafe": b"x"}))

    def test_channel_requires_exact_digest(self):
        version = "0.1.21.1234"
        text = (f"version={version}\ndirectory=releases/{version}\nrevision=abc\n"
                "files=1\nfile.0.path=content.jar\nfile.0.size=1\nfile.0.sha256=good\n")
        rows = {version: {"content.jar": {"bytes": 1, "sha256": "good"}}}
        self.assertEqual(audit.check_channel(text, rows)["matched_files"], 1)
        with self.assertRaises(ValueError):
            audit.check_channel(text.replace("good", "bad"), rows)

    def test_historical_identity_and_path_review_are_distinct(self):
        old = b"old asset"
        old_blob = audit.git_blob_identity(old)
        path = "plugins/example.ui/icons/debug.png"
        index = audit.review_index({"historical_objects": [
            {"path": path, "blob": old_blob, "current_blob": None}]},
            {"records": []})
        data = self.archive({"LICENSE": b"Apache", "NOTICE": b"credit",
                             "icons/debug.png": b"changed bytes", "renamed.dat": old})
        report = audit.jar_report(data, b"Apache", index)
        self.assertTrue(report["separate_notice_present"])
        self.assertEqual([r["member"] for r in report["known_source_blob_matches"]], ["renamed.dat"])
        self.assertEqual([r["member"] for r in report["review_path_members"]], ["icons/debug.png"])
        self.assertEqual(report["notice_files"][1]["sha256"], audit.digest(b"credit"))
