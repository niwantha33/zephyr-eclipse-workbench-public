# SPDX-License-Identifier: Apache-2.0
"""Offline console confirmation boundaries; no actual user installations."""
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import maintenance_console as console


class MaintenanceConsoleTests(unittest.TestCase):
    def test_confirmation_requires_path_digest_and_offline_attestation(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp).resolve() / "fixture"
            value = {"inventory": {"bytes": 12, "entries": []}}
            digest = console.life.fingerprint(value)
            with patch("builtins.input", side_effect=[str(root), digest, "OFFLINE"]):
                self.assertEqual(console.confirm(value, "Quarantine", root), digest)
            for replies in (["wrong"], [str(root), "wrong"], [str(root), digest, "NO"]):
                with patch("builtins.input", side_effect=replies):
                    with self.assertRaises(ValueError):
                        console.confirm(value, "Quarantine", root)

    def test_relative_paths_refused(self):
        with patch("builtins.input", return_value="relative"):
            with self.assertRaisesRegex(ValueError, "absolute path"):
                console.path_input("path")


if __name__ == "__main__":
    unittest.main()
