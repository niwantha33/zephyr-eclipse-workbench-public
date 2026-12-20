# SPDX-License-Identifier: Apache-2.0
import hashlib
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
import zipfile

from scripts import qualify_p2_local as runner


class LocalP2QualificationTests(unittest.TestCase):
    def test_archive_hash_mismatch_refuses_extraction(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            archive = root / "fixture.zip"
            archive.write_bytes(b"not the pinned archive")
            with self.assertRaisesRegex(ValueError, "SHA-512"):
                runner.extract_pinned(archive, root / "out")
            self.assertFalse((root / "out").exists())

    def test_pinned_archive_extraction(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            archive = root / "fixture.zip"
            with zipfile.ZipFile(archive, "w") as source:
                source.writestr("eclipse/fixture.txt", "synthetic")
            pin = hashlib.sha512(archive.read_bytes()).hexdigest()
            with patch.object(runner, "PIN", pin):
                runner.extract_pinned(archive, root / "out")
            self.assertEqual((root / "out/eclipse/fixture.txt").read_text(), "synthetic")

    def test_no_network_consent_means_no_process_or_scratch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with patch.object(runner.subprocess, "run") as run, patch.object(
                    runner.tempfile, "mkdtemp") as create:
                with self.assertRaisesRegex(ValueError, "allow-network"):
                    runner.qualify(root / "archive", root / "java", root / "site",
                                   "0" * 64, root)
                run.assert_not_called()
                create.assert_not_called()

    def test_refuses_scratch_inside_site(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            site = root / "site"
            site.mkdir()
            with patch.object(runner.subprocess, "run") as run:
                with self.assertRaisesRegex(ValueError, "outside both"):
                    runner.qualify(root / "archive", root / "java", site, "0" * 64,
                                   site, allow_network=True)
                run.assert_not_called()


if __name__ == "__main__":
    unittest.main()
