# SPDX-License-Identifier: Apache-2.0
"""Regression checks for interpreter-specific files in p2 artifacts."""
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import zipfile

from scripts.verify_packaged_resources import reject_python_bytecode

ROOT = Path(__file__).resolve().parents[2]


class PackagedResourceTests(unittest.TestCase):
    def test_source_and_java_resources_are_allowed(self):
        reject_python_bytecode([
            "scripts/studio.py", "tools/setup.py",
            "io/github/niwantha33/zew/ui/SetupWizard.class",
            "tools/setup-lock.json", "LICENSE",
            "scripts/pycache_notes.txt",
        ], "clean.jar")

    def test_reject_cached_and_legacy_bytecode(self):
        for name in (
            "scripts/__pycache__/studio.cpython-312.pyc",
            "tools/nested/__pycache__/",
            "tools/__pycache__/unexpected.txt",
            "tools/setup.pyc",
            "tools/setup.pyo",
            "tools/SETUP.PYC",
            r"tools\__pycache__\setup.pyc",
        ):
            with self.subTest(name=name), self.assertRaisesRegex(
                    ValueError, "Unexpected Python bytecode/cache"):
                reject_python_bytecode([name], "contaminated.jar")

    def run_verifier(self, *args):
        result = subprocess.run(
            [sys.executable, str(ROOT / "scripts/verify_site.py"), *map(str, args)],
            cwd=ROOT, capture_output=True, text=True, timeout=30,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Unexpected Python bytecode/cache", result.stderr + result.stdout)
        return result

    def test_reject_outer_archive_cache_before_extraction(self):
        with tempfile.TemporaryDirectory() as tmp:
            archive = Path(tmp) / "site.zip"
            with zipfile.ZipFile(archive, "w") as z:
                z.writestr("__pycache__/unexpected.pyc", b"synthetic")
            self.run_verifier("--archive", archive)

    def test_reject_exploded_site_cache(self):
        with tempfile.TemporaryDirectory() as tmp:
            cache = Path(tmp) / "tools" / "__pycache__"
            cache.mkdir(parents=True)
            (cache / "setup.pyc").write_bytes(b"synthetic")
            self.run_verifier("--site", tmp)

    def test_reject_nested_plugin_cache_in_archive_and_exploded_site(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            site = root / "site"
            plugins = site / "plugins"
            plugins.mkdir(parents=True)
            # The verifier checks this contamination before normal bundle
            # completeness checks; no runnable Java/Python payload is needed.
            for component in ("core", "ui"):
                with zipfile.ZipFile(
                        plugins / f"io.github.niwantha33.zew.{component}_0.0.1.jar", "w") as z:
                    z.writestr("tools/__pycache__/setup.cpython-312.pyc", b"synthetic")
            result = self.run_verifier("--site", site)
            self.assertIn("setup.cpython-312.pyc", result.stderr + result.stdout)
            archive = root / "site.zip"
            with zipfile.ZipFile(archive, "w") as z:
                for jar in plugins.glob("*.jar"):
                    z.write(jar, jar.relative_to(site).as_posix())
            result = self.run_verifier("--archive", archive)
            self.assertIn("setup.cpython-312.pyc", result.stderr + result.stdout)


if __name__ == "__main__":
    unittest.main()
