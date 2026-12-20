# SPDX-License-Identifier: Apache-2.0
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from scripts import javac_argfile


class JavacArgumentFileTests(unittest.TestCase):
    def test_quote_windows_paths_and_reject_control_characters(self):
        self.assertEqual(javac_argfile.quote(r"C:\some folder\A.java"),
                         r'"C:\\some folder\\A.java"')
        self.assertEqual(javac_argfile.quote('x"y'), r'"x\"y"')
        for value in ("a\nb", "a\rb", "a\0b"):
            with self.assertRaises(ValueError):
                javac_argfile.quote(value)

    def test_large_source_inventory_preserved_and_temp_file_removed(self):
        root = Path.cwd()
        sources = [root / ("folder with spaces " + "a" * 50) /
                   ("Class%d.java" % index) for index in range(600)]
        paths = []

        def run(command, **kwargs):
            self.assertEqual(len(command), 3)
            self.assertLess(sum(map(len, command)), 32767)
            self.assertEqual(kwargs["cwd"], root)
            self.assertTrue(kwargs["check"])
            path = Path(command[-1][1:])
            paths.append(path)
            lines = path.read_text(encoding="utf-8").splitlines()
            self.assertEqual(lines[:8], list(map(javac_argfile.quote,
                ["--release", "21", "--add-modules", "jdk.httpserver",
                 "-encoding", "UTF-8", "-d", str(root / "out")])))
            self.assertEqual(lines[8:], list(map(javac_argfile.quote, sources)))
            self.assertGreater(path.stat().st_size, 32767)
            raise subprocess.CalledProcessError(1, command)

        with patch.object(javac_argfile.subprocess, "run", side_effect=run):
            with self.assertRaises(subprocess.CalledProcessError):
                javac_argfile.compile_sources("javac", root, root / "out", sources)
        self.assertFalse(paths[0].exists())

    def test_real_javac_compiles_sources_with_spaces(self):
        javac = shutil.which("javac")
        if not javac:
            self.skipTest("JDK unavailable; core qualification still requires JDK 21")
        version = subprocess.check_output([javac, "-version"], text=True).strip()
        if not version.startswith("javac ") or int(version.split()[1].split(".")[0]) < 21:
            self.skipTest("JDK 21+ required")
        with tempfile.TemporaryDirectory(prefix="zew test ") as tmp:
            root = Path(tmp)
            folder = root / "source with spaces"
            folder.mkdir()
            source = folder / "Hello.java"
            source.write_text("class Hello {}\n", encoding="utf-8")
            output = root / "class output"
            output.mkdir()
            javac_argfile.compile_sources(javac, root, output, [source])
            self.assertTrue((output / "Hello.class").is_file())


if __name__ == "__main__":
    unittest.main()
