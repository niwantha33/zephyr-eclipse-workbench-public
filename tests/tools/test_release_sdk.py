# SPDX-License-Identifier: Apache-2.0
"""Synthetic fixtures exercise fail-closed profile SDK preparation."""
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import release_sdk as sdk
from release_sources import VersionError


class ProfileSDKTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.stage = self.root / "profile"
        self.stage.mkdir()
        self.cache = self.root / "cache"
        self.cache.mkdir()
        self.artifact = {"file": "sdk.7z", "size": 3,
                         "sha256": hashlib.sha256(b"sdk").hexdigest(),
                         "url": "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/v1.0.1/sdk.7z"}
        (self.cache / "sdk.7z").write_bytes(b"sdk")
        self.record = {**self.artifact, "review": "approved-build-use", "mandatory_fees": False,
                       "licence_files": [{"path": "LICENSE", "sha256": hashlib.sha256(b"notice").hexdigest()}]}
        self.proposal = {"profile_sha256": "a" * 64, "release": "v4.5.0",
                         "sdk": {"version": "1.0.1", "host": "windows-x86_64",
                                 "toolchain": "x86_64-zephyr-elf", "artifacts": [self.record]}}

    def test_unsupported_sdk_and_changed_artifact_refused(self):
        with patch.object(sdk.setup, "SDK_ASSETS", [self.artifact]):
            self.assertEqual(sdk.reviewed_layout(self.proposal["sdk"]), [self.record])
            self.proposal["sdk"]["version"] = "0.15.0"
            with self.assertRaisesRegex(VersionError, "No reviewed SDK"):
                sdk.reviewed_layout(self.proposal["sdk"])
            self.proposal["sdk"]["version"] = "1.0.1"
            self.record["sha256"] = "0" * 64
            with self.assertRaisesRegex(VersionError, "differs from reviewed layout"):
                sdk.reviewed_layout(self.proposal["sdk"])

    def test_tampered_cache_refused_before_any_staging(self):
        (self.cache / "sdk.7z").write_bytes(b"bad")
        with patch.object(sdk.setup, "SDK_ASSETS", [self.artifact]), \
             patch.object(sdk.setup, "install_sdk") as installer:
            with self.assertRaisesRegex(VersionError, "differs from reviewed bytes"):
                sdk.install_profile_sdk(self.root, self.stage, self.proposal)
            installer.assert_not_called()
        self.assertEqual(list(self.stage.iterdir()), [])

    def test_existing_sdk_preserved(self):
        existing = self.stage / "sdk"
        existing.mkdir()
        marker = existing / "keep.txt"
        marker.write_text("existing")
        with patch.object(sdk.setup, "SDK_ASSETS", [self.artifact]), \
             patch.object(sdk.setup, "install_sdk") as installer:
            with self.assertRaisesRegex(VersionError, "already exists"):
                sdk.install_profile_sdk(self.root, self.stage, self.proposal)
            installer.assert_not_called()
        self.assertEqual(marker.read_text(), "existing")

    def test_licence_hash_verification(self):
        path = self.stage / "LICENSE"
        path.write_bytes(b"notice")
        sdk.verify_notices(self.stage, self.record)
        path.write_bytes(b"modified")
        with self.assertRaisesRegex(VersionError, "licence notice differs"):
            sdk.verify_notices(self.stage, self.record)

    def test_runtime_inventory_and_interpreter_identity(self):
        runtime = self.stage / "runtime"
        runtime.mkdir()
        python = runtime / "python.exe"
        python.write_bytes(b"interpreter")
        self.proposal["python_sha256"] = hashlib.sha256(b"interpreter").hexdigest()
        packages = {"package_inventory": []}
        receipt = {"schema": 1, "kind": "isolated-release-runtime",
                   "status": "RUNTIME_VERIFIED_ONLY", "profile_sha256": "a" * 64,
                   "python": "runtime/python.exe", "startup_policy": 1,
                   "package_inventory_sha256": sdk.lifecycle.fingerprint([]),
                   "runtime_inventory": sdk.staged.package_inventory(runtime)}
        (self.stage / "runtime-receipt.json").write_text(json.dumps(receipt))
        self.assertEqual(sdk.verify_runtime(self.stage, self.proposal, packages), receipt)
        python.write_bytes(b"modified")
        with self.assertRaisesRegex(VersionError, "files differ"):
            sdk.verify_runtime(self.stage, self.proposal, packages)


if __name__ == "__main__":
    unittest.main()
