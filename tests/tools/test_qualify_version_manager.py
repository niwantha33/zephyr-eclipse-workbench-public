# SPDX-License-Identifier: Apache-2.0
"""Synthetic qualification orchestration tests; no upstream downloads."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import qualify_version_manager as matrix


class MatrixTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.parent = Path(directory.name).resolve()
        self.output = self.parent / "run"
        self.tags = ["v3.7.0", "v4.3.0", "v4.5.0"]

    def test_plan_is_read_only_and_exact(self):
        result = matrix.plan(self.output, self.tags)
        self.assertEqual(result["status"], "PLAN_ONLY")
        self.assertEqual([row["sdk"] for row in result["releases"]], ["0.16.8", "0.17.4", "1.0.1"])
        self.assertEqual(len({row["root"] for row in result["releases"]}), 3)
        self.assertFalse(self.output.exists())
        for tags in (["v3.7.0"], ["v3.7.0", "v3.7.0"], ["v4.5.0", "main"]):
            with self.assertRaises(ValueError):
                matrix.plan(self.output, tags)
        self.output.mkdir()
        with self.assertRaises(ValueError):
            matrix.plan(self.output, self.tags)

    def test_single_release_success_does_not_claim_cross_release_isolation(self):
        request = matrix.plan(self.output, ["v4.5.0"], single=True)
        self.assertTrue(request["single_release"])
        with self.assertRaises(ValueError):
            matrix.plan(self.output, self.tags, single=True)
        def install(spec, evidence, row):
            Path(spec["root"]).mkdir()
            return "a" * 64
        with patch.object(matrix.sys, "platform", "win32"), \
             patch.object(matrix.platform, "machine", return_value="AMD64"), \
             patch.object(matrix, "qualify_one", side_effect=install), \
             patch.object(matrix.life, "inventory", return_value={"bytes": 0}):
            result = matrix.execute(request)
        self.assertEqual(result["status"], "SINGLE_RELEASE_COMPILE_VERIFIED")
        self.assertFalse(result["cross_release_isolation_verified"])
        self.assertEqual(len(result["rows"]), 1)

    def test_result_parser_rejects_duplicate_and_wrong_results(self):
        log = self.parent / "phase.log"
        data = {"schema": 1, "status": "PROFILE_COMPILE_VERIFIED", "release": "v4.5.0"}
        line = matrix.PREFIX + json.dumps(data).encode() + b"\n"
        log.write_bytes(b"compiler output\n" + line)
        self.assertEqual(matrix.result_from_log(log, data["status"], data["release"]), data)
        for content in (line + line, b"no record\n", matrix.PREFIX + b"not json\n"):
            log.write_bytes(content)
            with self.assertRaises(ValueError):
                matrix.result_from_log(log, data["status"], data["release"])
        log.write_bytes(line)
        with self.assertRaises(ValueError):
            matrix.result_from_log(log, data["status"], "v3.7.0")

    def simulate(self, *, mutate=False, fail=False, timeout=False, repeat_identity=False):
        request = matrix.plan(self.output, self.tags)
        first = Path(request["releases"][0]["root"])

        def qualify(spec, evidence, row):
            root = Path(spec["root"])
            root.mkdir()
            (root / "fixture").write_text(spec["release"], encoding="utf-8")
            if spec["release"] == "v4.3.0":
                if timeout:
                    raise subprocess.TimeoutExpired(["west"], 1)
                if mutate:
                    (first / "fixture").write_text("changed", encoding="utf-8")
                if fail:
                    raise ValueError("synthetic missing dependency")
            row["firmware_built"] = True
            return "a" * 64 if repeat_identity else hashlib.sha256(spec["release"].encode()).hexdigest()

        def inventory(root):
            return {"bytes": (root / "fixture").read_text(encoding="utf-8")}

        with patch.object(matrix.sys, "platform", "win32"), \
             patch.object(matrix.platform, "machine", return_value="AMD64"), \
             patch.object(matrix, "qualify_one", side_effect=qualify), \
             patch.object(matrix.life, "inventory", side_effect=inventory):
            result = matrix.execute(request)
        self.assertEqual(json.loads((self.output / "qualification.json").read_text()), result)
        return result

    def test_all_distinct_successes_required(self):
        result = self.simulate()
        self.assertEqual(result["status"], "MULTI_RELEASE_COMPILE_VERIFIED")
        self.assertTrue(result["cross_release_isolation_verified"])
        self.assertFalse(result["hardware_tested"])
        self.assertEqual(len(result["rows"]), 3)

    def test_failed_release_never_passes_matrix(self):
        result = self.simulate(fail=True)
        self.assertEqual(result["status"], "INCOMPLETE")
        self.assertFalse(result["cross_release_isolation_verified"])
        self.assertEqual(len(result["rows"]), 3)
        self.assertIn("missing dependency", result["rows"][1]["error"])

    def test_changed_prior_installation_stops_matrix(self):
        result = self.simulate(mutate=True)
        self.assertEqual(result["status"], "INCOMPLETE")
        self.assertIn("Completed installation changed", result["error"])
        self.assertEqual(len(result["rows"]), 2)

    def test_timeout_stops_before_next_release(self):
        result = self.simulate(timeout=True)
        self.assertEqual(result["status"], "INCOMPLETE")
        self.assertIn("timed out", result["error"])
        self.assertEqual(len(result["rows"]), 2)

    def test_duplicate_profile_identity_fails(self):
        result = self.simulate(repeat_identity=True)
        self.assertEqual(result["status"], "INCOMPLETE")
        self.assertIn("share a profile identity", result["rows"][1]["error"])

    def test_lifecycle_matrix_does_not_pass_when_maintenance_fails(self):
        request = matrix.plan(self.output, self.tags, lifecycle=True)
        def install(spec, evidence, row):
            root = Path(spec["root"])
            root.mkdir()
            return hashlib.sha256(spec["release"].encode()).hexdigest()
        def maintain(spec, evidence, row):
            if spec["release"] == "v4.3.0":
                raise ValueError("repair failed")
            return []
        with patch.object(matrix.sys, "platform", "win32"), \
             patch.object(matrix.platform, "machine", return_value="AMD64"), \
             patch.object(matrix, "qualify_one", side_effect=install), \
             patch.object(matrix, "qualify_lifecycle", side_effect=maintain), \
             patch.object(matrix.life, "inventory", return_value={"bytes": 0}):
            result = matrix.execute(request)
        self.assertEqual(result["status"], "INCOMPLETE")
        self.assertFalse(result["lifecycle_verified"])
        self.assertEqual(result["rows"][1]["error"], "repair failed")
        self.assertEqual(result["rows"][0]["status"], "LIFECYCLE_VERIFIED")

    def test_lifecycle_matrix_rechecks_retained_payloads(self):
        request = matrix.plan(self.output, self.tags, lifecycle=True)
        payload = self.output / "retained"
        def install(spec, evidence, row):
            root = Path(spec["root"])
            root.mkdir()
            if spec["release"] == "v4.3.0":
                payload.write_text("changed")
            return hashlib.sha256(spec["release"].encode()).hexdigest()
        def maintain(spec, evidence, row):
            if spec["release"] == "v3.7.0":
                payload.write_text("preserved")
                return [(payload, matrix.life.fingerprint({"bytes": "preserved"}))]
            return []
        def inventory(root):
            return {"bytes": root.read_text() if root == payload else 0}
        with patch.object(matrix.sys, "platform", "win32"), \
             patch.object(matrix.platform, "machine", return_value="AMD64"), \
             patch.object(matrix, "qualify_one", side_effect=install), \
             patch.object(matrix, "qualify_lifecycle", side_effect=maintain), \
             patch.object(matrix.life, "inventory", side_effect=inventory):
            result = matrix.execute(request)
        self.assertEqual(result["status"], "INCOMPLETE")
        self.assertFalse(result["lifecycle_verified"])
        self.assertIn("Retained recovery payload changed", result["error"])

    def test_non_windows_cannot_claim_native_success(self):
        request = matrix.plan(self.output, self.tags)
        with patch.object(matrix.sys, "platform", "linux"):
            with self.assertRaisesRegex(ValueError, "Native Windows"):
                matrix.execute(request)
        self.assertFalse(self.output.exists())


if __name__ == "__main__":
    unittest.main()
