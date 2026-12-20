# SPDX-License-Identifier: Apache-2.0
"""Synthetic archive and stage fixtures; no Windows execution claim."""
import hashlib
import io
import json
import subprocess
import sys
from pathlib import Path
import tempfile
import unittest
import zipfile

import test_release_profile_lock  # exposes adjacent trusted tools on sys.path
import release_runtime as runtime
from release_sources import VersionError


class RuntimeTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.stage = self.root / "stage"
        self.stage.mkdir()
        self.target = self.stage / "runtime"
        self.entries = {"python.exe": b"fixture exe", "python313.zip": b"fixture stdlib",
                        "python313.dll": b"fixture dll", "python313._pth": b"import site",
                        "LICENSE.txt": b"fixture notice"}

    def archive(self):
        out = io.BytesIO()
        with zipfile.ZipFile(out, "w") as archive:
            for name, content in self.entries.items():
                archive.writestr(name, content)
        return out.getvalue()

    def extract(self, archive_hash=None, exe_hash=None):
        data = self.archive()
        return runtime.extract_runtime(data, archive_hash or hashlib.sha256(data).hexdigest(),
                                       exe_hash or hashlib.sha256(b"fixture exe").hexdigest(),
                                       "3.13.7", self.target)

    def test_exact_archive_isolated_paths_and_no_overwrite(self):
        bootstrap = self.root / "python"
        bootstrap.mkdir()
        (bootstrap / "keep.txt").write_text("unchanged")
        self.assertEqual(self.extract(), self.target / "python.exe")
        self.assertEqual((self.target / "python313._pth").read_text(), "python313.zip\n.\nzew-startup.zip\n../packages\nimport site\n")
        self.assertEqual((bootstrap / "keep.txt").read_text(), "unchanged")
        with self.assertRaises(FileExistsError):
            self.extract()

    def test_zip_hook_allows_only_managed_sibling_imports_and_no_bytecode(self):
        self.extract()
        stage = self.root / (".zew-python-profile-" + "a" * 64)
        self.stage.rename(stage)
        runtime_dir = stage / "runtime"
        scripts = self.root / "workspace/zephyr/scripts"
        scripts.mkdir(parents=True)
        managed = scripts / "managed.py"
        managed.write_text("# fixture")
        (scripts / "zew_fixture_sibling.py").write_text("VALUE = 42\n")
        foreign = self.root / "foreign"
        foreign.mkdir()
        foreign_script = foreign / "outside.py"
        foreign_script.write_text("# fixture")
        probe = (
            "import sys,json; from pathlib import Path; "
            "sys.executable=sys.argv[1]; script=sys.argv[2]; sys.argv=[script]; "
            "sys.path.insert(0,str(Path(sys.executable).parent/'zew-startup.zip')); "
            "import sitecustomize; "
            "print(json.dumps({'policy':sys._zew_profile_startup_policy,"
            "'no_bytecode':sys.dont_write_bytecode,'path':sys.path})); "
            "assert not Path(script).parent.name=='scripts' or "
            "__import__('zew_fixture_sibling').VALUE==42"
        )
        for script in (managed, foreign_script):
            result = subprocess.run([sys.executable, "-I", "-S", "-c", probe,
                                     str(runtime_dir / "python.exe"), str(script)],
                                    capture_output=True, text=True, check=True, timeout=30)
            observed = json.loads(result.stdout)
            self.assertEqual(observed["policy"], 1)
            self.assertTrue(observed["no_bytecode"])
            self.assertEqual(str(script.parent) in observed["path"], script == managed)
        self.assertFalse((scripts / "__pycache__").exists())

    def test_bad_archive_or_interpreter_digest_refused(self):
        with self.assertRaisesRegex(VersionError, "archive identity"):
            self.extract(archive_hash="0" * 64)
        with self.assertRaisesRegex(VersionError, "interpreter differs"):
            self.extract(exe_hash="0" * 64)
        self.assertFalse(self.target.exists())

    def test_unsafe_or_missing_archive_members_refused(self):
        for name in ("../outside", "C:/escape", "python.EXE", "NUL.txt", "file:stream"):
            with self.subTest(name=name):
                self.entries[name] = b"bad"
                with self.assertRaisesRegex(VersionError, "Unsafe"):
                    self.extract()
                del self.entries[name]
        del self.entries["python313.dll"]
        with self.assertRaisesRegex(VersionError, "Incomplete"):
            self.extract()
        self.assertFalse(self.target.exists())

    def test_advisory_cache_changes_do_not_change_exact_profile(self):
        proposal = {"profile_sha256": "a" * 64, "packages": [{"name": "west", "version": "1"}],
                    "uncached_candidates": ["unused.whl"], "installed": False}
        self.assertTrue(runtime.same_profile(proposal, {**proposal, "uncached_candidates": []}))
        for changed in ({"profile_sha256": "b" * 64}, {"packages": [{"name": "west", "version": "2"}]},
                        {"installed": True}, {"uncached_candidates": "invalid"}):
            self.assertFalse(runtime.same_profile(proposal, {**proposal, **changed}))

    def test_changed_package_files_and_legacy_receipt_refused(self):
        packages = self.stage / "packages"
        packages.mkdir()
        item = packages / "module.py"
        item.write_text("original")
        proposal = {"profile_sha256": "a" * 64}
        receipt = {"schema": 1, "kind": "isolated-python-package-stage",
                   "status": "PACKAGES_STAGED_ONLY", "profile": proposal,
                   "package_directory": "packages"}
        path = self.stage / "receipt.json"
        path.write_text(json.dumps(receipt))
        with self.assertRaisesRegex(VersionError, "legacy stages"):
            runtime.verify_stage(self.stage, proposal)
        receipt["package_inventory"] = runtime.staged.package_inventory(packages)
        path.write_text(json.dumps(receipt))
        self.assertEqual(runtime.verify_stage(self.stage, proposal), receipt)
        item.write_text("modified")
        with self.assertRaisesRegex(VersionError, "differ from recorded"):
            runtime.verify_stage(self.stage, proposal)


if __name__ == "__main__":
    unittest.main()
