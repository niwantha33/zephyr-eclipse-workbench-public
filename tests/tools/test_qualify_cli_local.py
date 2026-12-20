# SPDX-License-Identifier: Apache-2.0
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from scripts import qualify_cli_local as cli


class LocalCliQualificationTests(unittest.TestCase):
    def test_offline_install_outside_checkout_and_failure_short_circuit(self):
        for install_code in (0, 7):
            with self.subTest(install_code=install_code), tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp)
                for name in ("pyproject.toml", "README.md", "LICENSE"):
                    (root / name).write_text("fixture", encoding="utf-8")
                (root / "zew_evidence").mkdir()
                (root / "zew_evidence/__init__.py").write_text("", encoding="utf-8")
                before = sorted(root.rglob("*"))

                def run(command, **kwargs):
                    if "pip" in command:
                        self.assertIn("--no-index", command)
                        self.assertIn("--no-deps", command)
                        self.assertIn("--no-build-isolation", command)
                        self.assertFalse(Path(command[-1]).is_relative_to(root))
                        self.assertTrue((Path(command[-1]) / "pyproject.toml").is_file())
                        return subprocess.CompletedProcess(command, install_code)
                    self.assertIn("tests/pytest", command)
                    self.assertEqual(root, kwargs["cwd"])
                    self.assertFalse(Path(kwargs["env"]["PYTHONPATH"]).is_relative_to(root))
                    return subprocess.CompletedProcess(command, 0)

                with patch.object(cli.subprocess, "run", side_effect=run) as child:
                    self.assertEqual(install_code, cli.qualify(root))
                self.assertEqual(child.call_count, 1 if install_code else 2)
                self.assertEqual(before, sorted(root.rglob("*")))


if __name__ == "__main__":
    unittest.main()
