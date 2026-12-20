# SPDX-License-Identifier: Apache-2.0
"""Test the compact Version Manager protocol and approval boundary."""
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
TOOLS = ROOT / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import version_manager as manager
from release_sources import VersionError


class VersionManagerTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.git = self.root / "git.exe"
        self.digest = "a" * 64

    def test_review_is_compact_and_never_runs_mutation(self):
        proposal = {"profile_sha256": self.digest, "zephyr_commit": "b" * 40,
                    "python": "3.13.7", "sdk": {"version": "1.0.1", "toolchain": "x86_64-zephyr-elf",
                                               "artifacts": [{"file": "sdk.7z", "sha256": "c" * 64}]},
                    "packages": [{"name": "west", "version": "1.5.0", "file": "west.whl", "sha256": "d" * 64}]}
        with patch.object(manager.profiles, "plan_cached_profile", return_value=proposal), \
             patch.object(manager.packages, "install_cached_profile") as mutate:
            result = manager.execute("review", self.root, "v4.5.0", self.git, None)
            mutate.assert_not_called()
        self.assertEqual(result["status"], "PROFILE_REVIEW_ONLY")
        self.assertEqual(result["profile_sha256"], self.digest)
        self.assertEqual(result["packages"][0]["name"], "west")
        self.assertEqual(result["sdk_archives"][0]["sha256"], "c" * 64)
        self.assertFalse(result["build_ready"])

    def test_readiness_audit_reports_gaps_without_installing_or_downloading(self):
        lock_path = self.root / "setup-lock.json"
        lock_path.write_text("fixture", encoding="utf-8")
        record = {"zephyr_commit": "b" * 40}
        profile = {"requirements_signature": "c" * 64, "sdk_recommended": "1.0.1"}
        gaps = [{"name": "requests", "requirements": ["requests>=2.33.0"],
                 "catalogued_versions": []}]
        with patch.object(manager.profiles, "reviewed_inputs", return_value=(self.root, record, profile)), \
             patch.object(manager.profiles, "read_packaged_lock", return_value=(lock_path, {"packages": []})), \
             patch.object(manager.profiles, "catalogue_gaps", return_value=gaps), \
             patch.object(manager.profiles, "reviewed_sdk_inputs", return_value=({}, {}, "d" * 64)), \
             patch.object(manager.release_acquisition, "acquire") as download, \
             patch.object(manager.profile_pipeline, "run") as prepare:
            result = manager.execute("audit", self.root, "v4.5.0", self.git, None)
            download.assert_not_called()
            prepare.assert_not_called()
        self.assertEqual(result["status"], "SOURCE_DEPENDENCY_AUDIT")
        self.assertEqual(result["missing"], gaps)
        self.assertFalse(result["direct_requirements_covered"])
        self.assertFalse(result["build_ready"])
        self.assertFalse(result["transitive_resolution_verified"])
        self.assertEqual(result["audit_sha256"], manager.lifecycle.fingerprint(
            {key: value for key, value in result.items() if key != "audit_sha256"}))

    def test_action_requires_approved_digest(self):
        with patch.object(manager.packages, "install_cached_profile") as mutate:
            for invalid in (None, "", "wrong", "A" * 64):
                with self.assertRaisesRegex(VersionError, "explicitly approve"):
                    manager.execute("packages", self.root, "v4.5.0", self.git, invalid)
            mutate.assert_not_called()

    def test_backend_status_and_profile_must_match(self):
        result = {"status": "PACKAGES_STAGED_ONLY", "profile": {"profile_sha256": self.digest}}
        with patch.object(manager.packages, "install_cached_profile", return_value=result) as mutate:
            summary = manager.execute("packages", self.root, "v4.5.0", self.git, self.digest)
            mutate.assert_called_once_with(self.root, "v4.5.0", self.git, self.digest)
            self.assertEqual(summary["profile_sha256"], self.digest)
            self.assertFalse(summary["build_ready"])
            result["profile"]["profile_sha256"] = "e" * 64
            with self.assertRaisesRegex(VersionError, "does not match"):
                manager.execute("packages", self.root, "v4.5.0", self.git, self.digest)

    def test_no_destructive_action_dispatched(self):
        for action in ("delete", "uninstall", "restore", "repair", "activate"):
            with self.assertRaisesRegex(VersionError, "Unsupported"):
                manager.execute(action, self.root, "v4.5.0", self.git, self.digest)


if __name__ == "__main__":
    unittest.main()
