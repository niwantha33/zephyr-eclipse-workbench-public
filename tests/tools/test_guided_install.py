# SPDX-License-Identifier: Apache-2.0
"""Exercise the real guided orchestration with synthetic backend receipts."""
from pathlib import Path
import sys
import unittest
from unittest.mock import Mock

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import guided_install as guided


class GuidedInstallTests(unittest.TestCase):
    def setUp(self):
        self.root = Path("fixture-root")
        self.git = self.root / "git.exe"
        self.release = "v4.5.0"
        self.acquisition = "a" * 64
        self.profile = "b" * 64
        common = {"schema": 1, "release": self.release, "build_ready": False}
        compiled = {**common, "profile_sha256": self.profile, "board": guided.BOARD,
                    "firmware_built": True, "hardware_tested": False, "firmware_sha256": "c" * 64}
        self.rows = {
            "audit": {**common, "status": "SOURCE_DEPENDENCY_AUDIT", "sdk": "1.0.1",
                      "direct_requirements_covered": True, "missing": []},
            "sdk-checksums": {**common, "status": "SDK_CHECKSUMS_AVAILABLE", "sdk": "1.0.1",
                              "checksum_sha256": "d" * 64},
            "acquire-review": {**common, "status": "ACQUISITION_REVIEW_ONLY", "sdk": "1.0.1",
                               "acquisition_sha256": self.acquisition},
            "acquire": {**common, "status": "ARTIFACT_CACHE_VERIFIED", "sdk": "1.0.1",
                        "acquisition_sha256": self.acquisition, "download_bytes": 0},
            "review": {**common, "status": "PROFILE_REVIEW_ONLY", "sdk": "1.0.1",
                       "profile_sha256": self.profile},
            "prepare-all": {**compiled, "status": "PROFILE_COMPILE_VERIFIED"},
            "verify": {**compiled, "status": "PROFILE_COMPILE_VERIFIED"},
            "register": {**compiled, "status": "PROFILE_REGISTERED"},
        }
        self.dispatch = Mock(side_effect=lambda action, *_: self.rows[action])
        self.args = (self.dispatch, self.root, self.release, self.git)

    def actions(self):
        return [call.args[0] for call in self.dispatch.call_args_list]

    def test_complete_workflow_preserves_exact_approvals(self):
        plan = guided.plan(*self.args)
        profile = guided.resolve(*self.args, plan["acquisition_sha256"])
        result = guided.finish(*self.args, profile["profile_sha256"])
        self.assertEqual(result["status"], "PROFILE_REGISTERED")
        self.assertFalse(result["build_ready"])
        self.assertEqual(self.actions(), list(self.rows))
        self.assertEqual([call.args[-1] for call in self.dispatch.call_args_list],
                         [None, None, None, self.acquisition, None,
                          self.profile, self.profile, self.profile])

    def test_missing_dependencies_stop_before_network(self):
        self.rows["audit"].update(direct_requirements_covered=False,
                                 missing=[{"requirements": ["requests>=2.33.0"]}])
        with self.assertRaisesRegex(ValueError, "requests>=2.33.0"):
            guided.plan(*self.args)
        self.assertEqual(self.actions(), ["audit"])

    def test_sdk_change_stops_before_acquisition(self):
        self.rows["sdk-checksums"]["sdk"] = "0.17.4"
        with self.assertRaisesRegex(ValueError, "SDK selection changed"):
            guided.plan(*self.args)
        self.assertEqual(self.actions(), ["audit", "sdk-checksums"])

    def test_invalid_digest_never_dispatches(self):
        for action in (guided.resolve, guided.finish):
            for value in (None, "", "A" * 64):
                with self.assertRaises(ValueError):
                    action(*self.args, value)
        self.dispatch.assert_not_called()

    def test_incomplete_acquisition_cannot_resolve(self):
        self.rows["acquire"]["download_bytes"] = 1
        with self.assertRaisesRegex(ValueError, "not complete"):
            guided.resolve(*self.args, self.acquisition)
        self.assertEqual(self.actions(), ["acquire"])

    def test_wrong_acquisition_digest_cannot_resolve(self):
        with self.assertRaisesRegex(ValueError, "not complete"):
            guided.resolve(*self.args, "e" * 64)
        self.assertEqual(self.actions(), ["acquire"])

    def test_wrong_profile_sdk_cannot_finish(self):
        self.rows["review"]["sdk"] = "0.17.4"
        with self.assertRaisesRegex(ValueError, "different SDK"):
            guided.resolve(*self.args, self.acquisition)
        self.assertEqual(self.actions(), ["acquire", "review"])

    def test_firmware_mismatch_prevents_registration(self):
        self.rows["verify"]["firmware_sha256"] = "e" * 64
        with self.assertRaisesRegex(ValueError, "changed before registration"):
            guided.finish(*self.args, self.profile)
        self.assertEqual(self.actions(), ["prepare-all", "verify"])

    def test_wrong_board_or_readiness_never_registers(self):
        for key, value in (("board", "lp_mspm0g3507/mspm0g3507"),
                           ("hardware_tested", True), ("firmware_built", False),
                           ("build_ready", True), ("release", "v4.3.0")):
            with self.subTest(key=key):
                original = self.rows["prepare-all"][key]
                self.rows["prepare-all"][key] = value
                self.dispatch.reset_mock()
                with self.assertRaises(ValueError):
                    guided.finish(*self.args, self.profile)
                self.assertEqual(self.actions(), ["prepare-all"])
                self.rows["prepare-all"][key] = original

    def test_backend_exception_stops_remaining_operations(self):
        self.dispatch.side_effect = OSError("interrupted")
        with self.assertRaisesRegex(OSError, "interrupted"):
            guided.finish(*self.args, self.profile)
        self.assertEqual(self.actions(), ["prepare-all"])


    def test_ui_job_continuation_targets_enclosing_dialog(self):
        source = (Path(__file__).resolve().parents[2] /
                  "plugins/io.github.niwantha33.zew.ui/src/io/github/"
                  "niwantha33/zew/ui/VersionManagerHandler.java").read_text(encoding="utf-8")
        # The anonymous Job.run(IProgressMonitor) shadows ManagerDialog.run.
        for condition, action in (("guidedPlan", "install-resolve"),
                                  ("guidedResolve", "install-finish")):
            with self.subTest(action=action):
                self.assertIn(f'if ({condition}) ManagerDialog.this.run("{action}",', source)
                self.assertNotIn(f'if ({condition}) run("{action}",', source)


if __name__ == "__main__":
    unittest.main()
