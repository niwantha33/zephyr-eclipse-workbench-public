# SPDX-License-Identifier: Apache-2.0
import copy
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import ai_source_pins as pins


def fixture():
    return {"schema": 1, "kind": "zephyr-source-only", "status": "SOURCE_VERIFIED_ONLY",
            "release": "v4.5.0", "zephyr_commit": "a" * 40,
            "west_manifest_sha256": "b" * 64, "firmware_built": False,
            "recommended_sdk_version": "1.0.1",
            "modules": [{"name": "cmsis-nn", "commit": "c" * 40,
                         "installed_at_snapshot": True,
                         "url": "https://github.com/example/cmsis-nn"}]}


class SourcePinsTests(unittest.TestCase):
    def test_report_is_source_evidence_only(self):
        report = pins.collect(fixture(), "v4.5.0")
        self.assertEqual(report["sdk_candidate"], "1.0.1")
        rows = {row["name"]: row for row in report["candidates"]}
        self.assertEqual(rows["cmsis-nn"]["commit"], "c" * 40)
        self.assertEqual(rows["cmsis-nn"]["review"], "pending")
        self.assertEqual(rows["executorch"]["state"], "not-in-verified-manifest")
        for flag in ("sdk_verified", "host_dependencies_qualified", "licence_approved",
                     "runtime_qualified", "firmware_built", "hardware_tested"):
            self.assertIs(report[flag], False)

    def test_each_release_keeps_its_own_sdk_candidate(self):
        for release, sdk in pins.RELEASES.items():
            record = fixture()
            record["release"] = release
            self.assertEqual(pins.collect(record, release)["sdk_candidate"], sdk)

    def test_source_release_mismatch(self):
        with self.assertRaises(ValueError):
            pins.collect(fixture(), "v3.7.0")

    def test_incomplete_duplicate_and_floating_modules(self):
        for update in ({"installed_at_snapshot": False}, {"commit": "main"}):
            record = fixture()
            record["modules"][0].update(update)
            with self.assertRaises(ValueError):
                pins.collect(record, "v4.5.0")
        record = fixture()
        record["modules"].append(copy.deepcopy(record["modules"][0]))
        with self.assertRaises(ValueError):
            pins.collect(record, "v4.5.0")

    def test_unsafe_origins_not_copied(self):
        for url in ("https://token@example.org/repo", "https://example.org/repo?token=secret",
                    "file:///tmp/repo", "https://example.org/repo#fragment",
                    "https://example.org:99999/repo", "https://example.org/%40repo"):
            record = fixture()
            record["modules"][0]["url"] = url
            row = next(row for row in pins.collect(record, "v4.5.0")["candidates"]
                       if row["name"] == "cmsis-nn")
            self.assertIsNone(row["origin"])
            self.assertEqual(row["state"], "origin-review-required")

    def test_invalid_manifest_identity(self):
        record = fixture()
        record["west_manifest_sha256"] = "unknown"
        with self.assertRaises(ValueError):
            pins.collect(record, "v4.5.0")


if __name__ == "__main__":
    unittest.main()
