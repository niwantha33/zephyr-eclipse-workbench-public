# SPDX-License-Identifier: Apache-2.0
"""Synthetic registration tests: no native build or IDE qualification claim."""
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import profile_registration as registration
from release_sources import VersionError


class RegistrationTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name).resolve()
        self.release = "v4.5.0"
        self.digest = "a" * 64
        self.stage = self.root / (".zew-python-profile-" + self.digest)
        self.stage.mkdir()
        self.workspace = self.root / "workspace"
        (self.workspace / ".zew").mkdir(parents=True)
        (self.workspace / ".zew/source-lock.json").write_text("{}")
        self.git = self.root / "git/cmd/git.exe"
        self.git.parent.mkdir(parents=True)
        self.git.write_bytes(b"fixture")
        self.receipt = self.stage / "build-qualification/receipt.json"
        self.receipt.parent.mkdir()
        self.receipt.write_text("{}")
        self.proposal = {"profile_sha256": self.digest}
        self.tools = {name: self.stage / path for name, path in {
            "python": "runtime/python.exe", "cmake": "packages/cmake/data/bin/cmake.exe",
            "ninja": "packages/ninja/data/bin/ninja.exe", "compiler": "sdk/gnu/x86_64-zephyr-elf/bin/x86_64-zephyr-elf-gcc.exe",
            "sdk": "sdk"}.items()}
        self.patch(registration.sources, "fresh_root", return_value=(self.root, self.workspace))
        self.patch(registration.pipeline, "approved_proposal", return_value=self.proposal)
        self.verifier = self.patch(registration.pipeline, "verify_compile", return_value={
            "status": "PROFILE_COMPILE_VERIFIED", "firmware_sha256": "b" * 64})
        self.patch(registration.qualification, "verified_tools", return_value=(self.tools, {}))

    def patch(self, obj, name, **kwargs):
        p = patch.object(obj, name, **kwargs)
        self.addCleanup(p.stop)
        return p.start()

    def register(self):
        return registration.register(self.root, self.release, self.git, self.digest)

    def test_register_is_idempotent_and_does_not_set_global_readiness(self):
        result = self.register()
        self.assertEqual(result["status"], "PROFILE_REGISTERED")
        self.assertEqual(result["board"], "qemu_x86/atom")
        self.assertTrue(result["explicit_project_selection"])
        self.assertFalse(result["build_ready"])
        self.assertFalse(result["hardware_tested"])
        self.assertFalse((self.root / ".zew-ready").exists())
        self.assertFalse((self.root / "environment.properties").exists())
        self.assertEqual(self.register(), result)
        self.assertEqual(self.verifier.call_count, 2)
        self.assertEqual(json.loads((self.stage / "registration.json").read_text()), result)

    def test_failed_verification_never_registers(self):
        self.verifier.side_effect = VersionError("changed firmware")
        with self.assertRaisesRegex(VersionError, "changed firmware"):
            self.register()
        self.assertFalse((self.stage / "registration.json").exists())

    def test_never_replace_existing_registration(self):
        self.register()
        previous = (self.stage / "registration.json").read_bytes()
        self.receipt.write_text('{"changed":true}')
        with self.assertRaisesRegex(VersionError, "never overwrite"):
            self.register()
        self.assertEqual((self.stage / "registration.json").read_bytes(), previous)

    def test_other_profile_registration_blocks_selection(self):
        other = self.root / (".zew-python-profile-" + "c" * 64)
        other.mkdir()
        (other / "registration.json").write_text("{}")
        with self.assertRaisesRegex(VersionError, "different profile"):
            self.register()
        self.assertFalse((self.stage / "registration.json").exists())

    def test_lifecycle_lock_is_respected(self):
        with registration.life.lifecycle_lock(self.root):
            with self.assertRaises(FileExistsError):
                self.register()
        self.verifier.assert_not_called()


if __name__ == "__main__":
    unittest.main()
