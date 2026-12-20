# SPDX-License-Identifier: Apache-2.0
"""Integrated profile pipeline orchestration; no native build claim."""
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import profile_pipeline as pipeline
from release_sources import VersionError


class ProfilePipelineTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.workspace = self.root / "workspace"
        self.workspace.mkdir()
        self.digest = "a" * 64
        self.stage = self.root / (".zew-python-profile-" + self.digest)
        self.proposal = {"profile_sha256": self.digest, "release": "v4.5.0"}
        self.git = self.root / "git.exe"
        self.patch(pipeline.sources, "fresh_root", return_value=(self.root, self.workspace))
        self.patch(pipeline.profiles, "plan_cached_profile", return_value=self.proposal)

    def patch(self, obj, name, **kwargs):
        p = patch.object(obj, name, **kwargs)
        self.addCleanup(p.stop)
        return p.start()

    def run_pipeline(self, prepare=True):
        return pipeline.run(self.root, "v4.5.0", self.git, self.digest, prepare=prepare)

    def test_prepare_all_serializes_operations_and_reuses_verified_stages(self):
        calls = []
        def package(*args):
            calls.append("packages")
            self.stage.mkdir()
        def runtime(*args):
            calls.append("runtime")
            (self.stage / "runtime").mkdir()
        def sdk(*args):
            calls.append("sdk")
            (self.stage / "sdk").mkdir()
        def compile(*args):
            calls.append("compile")
            (self.stage / "build-qualification").mkdir()
        self.patch(pipeline.packages, "_install_cached_profile", side_effect=package)
        self.patch(pipeline.runtime, "_prepare_runtime", side_effect=runtime)
        self.patch(pipeline.sdk, "install_profile_sdk", side_effect=sdk)
        self.patch(pipeline.qualification, "_qualify", side_effect=compile)
        self.patch(pipeline.runtime, "verify_stage", return_value={})
        self.patch(pipeline.sdk, "verify_runtime", return_value={})
        self.patch(pipeline.qualification, "verified_tools", return_value=({}, {}))
        def verify(*args):
            # The entire pipeline must own the lifecycle lock.
            with self.assertRaises(FileExistsError):
                with pipeline.life.lifecycle_lock(self.root):
                    pass
            return {"status": "PROFILE_COMPILE_VERIFIED"}
        self.patch(pipeline, "verify_compile", side_effect=verify)
        self.assertEqual(self.run_pipeline()["status"], "PROFILE_COMPILE_VERIFIED")
        self.assertEqual(calls, ["packages", "runtime", "sdk", "compile"])
        self.run_pipeline()
        self.run_pipeline(False)
        self.assertEqual(calls, ["packages", "runtime", "sdk", "compile"])

    def test_incomplete_stage_is_not_overwritten(self):
        self.stage.mkdir()
        self.patch(pipeline.runtime, "verify_stage", side_effect=VersionError("missing receipt"))
        packages = self.patch(pipeline.packages, "_install_cached_profile")
        runtime = self.patch(pipeline.runtime, "_prepare_runtime")
        with self.assertRaisesRegex(VersionError, "missing receipt"):
            self.run_pipeline()
        packages.assert_not_called()
        runtime.assert_not_called()
        self.assertTrue(self.stage.is_dir())

    def test_verify_never_prepares_missing_stage(self):
        prepare = self.patch(pipeline.packages, "_install_cached_profile")
        with self.assertRaises(OSError):
            self.run_pipeline(False)
        prepare.assert_not_called()
        self.assertFalse(self.stage.exists())

    def test_changed_approval_stops_before_mutation(self):
        self.proposal["profile_sha256"] = "b" * 64
        prepare = self.patch(pipeline.packages, "_install_cached_profile")
        with self.assertRaisesRegex(VersionError, "Approved profile changed"):
            self.run_pipeline()
        prepare.assert_not_called()

    def test_busy_lifecycle_lock_blocks_pipeline(self):
        with pipeline.life.lifecycle_lock(self.root):
            with self.assertRaises(FileExistsError):
                self.run_pipeline()
        self.assertFalse(self.stage.exists())


if __name__ == "__main__":
    unittest.main()
