# SPDX-License-Identifier: Apache-2.0
"""Offline package staging; synthetic fixtures are not upstream approvals."""
import importlib.util
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import test_release_profile_lock as fixtures
import release_profile_install as install
from release_sources import VersionError


class ProfileInstallTests(unittest.TestCase):
    wheel = fixtures.ProfileLockTests.wheel

    def setUp(self):
        directory = tempfile.TemporaryDirectory(prefix="zew profile test ")
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.cache = self.root / "cache"
        self.cache.mkdir()
        self.items = []
        self.wheel("west", "1.0")
        self.wheel("leaf", "1.0")
        self.proposal = {"profile_sha256": "a" * 64, "release": "v4.5.0", "packages": self.items}
        self.destination = self.root / (".zew-python-profile-" + "a" * 64)

    @unittest.skipUnless(importlib.util.find_spec("pip"), "pip required for local fixture")
    def test_real_offline_install_is_separate_and_exact(self):
        before = {p.name: install.profiles.digest(p) for p in self.cache.iterdir()}
        sibling = self.root / "other-release"
        sibling.mkdir()
        (sibling / "keep.txt").write_text("unchanged")
        env = dict(os.environ, PIP_TARGET=str(sibling), PIP_INDEX_URL="https://invalid.example/")
        receipt = install._install_reviewed(self.root, self.proposal, env)
        self.assertEqual(receipt["installed_distributions"], {"leaf": "1.0", "west": "1.0"})
        self.assertEqual(receipt["status"], "PACKAGES_STAGED_ONLY")
        self.assertFalse(receipt["activated"])
        self.assertFalse(receipt["build_ready"])
        self.assertTrue((self.destination / "receipt.json").is_file())
        self.assertEqual(before, {p.name: install.profiles.digest(p) for p in self.cache.iterdir()})
        self.assertEqual(list(sibling.iterdir()), [sibling / "keep.txt"])
        self.assertEqual((sibling / "keep.txt").read_text(), "unchanged")
        self.assertFalse((self.root / ".zew-ready").exists())
        self.assertFalse((self.root / "environment.properties").exists())
        with self.assertRaisesRegex(VersionError, "already exists"):
            install._install_reviewed(self.root, self.proposal, env)

    def test_tamper_rejected_before_reserving_destination(self):
        (self.cache / self.items[0]["file"]).write_bytes(b"modified")
        with patch.object(install.subprocess, "run") as run:
            with self.assertRaisesRegex(VersionError, "differs from approved bytes"):
                install._install_reviewed(self.root, self.proposal, os.environ)
            run.assert_not_called()
        self.assertFalse(self.destination.exists())

    def test_failure_retains_evidence_and_never_claims_success(self):
        with patch.object(install.subprocess, "run",
                          return_value=subprocess.CompletedProcess([], 1, "", "fixture error")) as run:
            with self.assertRaisesRegex(VersionError, "directory retained"):
                install._install_reviewed(self.root, self.proposal, os.environ)
            command = run.call_args.args[0]
            for flag in ("--no-index", "--require-hashes", "--no-deps", "--no-compile", "--target"):
                self.assertIn(flag, command)
            self.assertEqual(command[0], sys.executable)
            self.assertFalse((self.destination / "receipt.json").exists())
            self.assertTrue((self.destination / "requirements.txt").exists())
            self.assertTrue((self.destination / ".zew-profile-owner.json").exists())
            with self.assertRaisesRegex(VersionError, "already exists"):
                install._install_reviewed(self.root, self.proposal, os.environ)
            self.assertEqual(run.call_count, 1)

    def test_changed_approval_rejected_without_install(self):
        with patch.object(install.sources, "fresh_root", return_value=(self.root, self.root / "workspace")), \
             patch.object(install.profiles, "plan_cached_profile", return_value=self.proposal), \
             patch.object(install, "_install_reviewed") as stage:
            with self.assertRaisesRegex(VersionError, "Approved profile changed"):
                install.install_cached_profile(self.root, "v4.5.0", self.root / "git.exe", "b" * 64)
            stage.assert_not_called()
        self.assertFalse(self.destination.exists())


if __name__ == "__main__":
    unittest.main()
