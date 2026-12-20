# SPDX-License-Identifier: Apache-2.0
"""Synthetic download tests. No Internet or installed tool mutation."""
import hashlib
import io
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import release_acquisition as acquisition
from release_sources import VersionError


class Response(io.BytesIO):
    def __init__(self, data, url):
        super().__init__(data)
        self.url = url

    def geturl(self):
        return self.url


class AcquisitionTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.cache = self.root / "cache"
        self.cache.mkdir()
        self.data = b"reviewed bytes"
        self.url = "https://files.pythonhosted.org/packages/fixture/example-1.0-py3-none-any.whl"
        self.artifact = {"file": self.url.rsplit("/", 1)[-1], "size": len(self.data),
                         "sha256": hashlib.sha256(self.data).hexdigest(), "url": self.url,
                         "review": "approved-build-use", "mandatory_fees": False,
                         "license_files": [{"path": "LICENSE", "sha256": "a" * 64}]}
        self.entry = acquisition.validate_item(self.artifact)
        self.target = self.root / self.entry["relative_path"]

    def opener(self, data=None, url=None):
        factory = unittest.mock.Mock()
        factory.return_value.open.return_value = Response(self.data if data is None else data,
                                                         self.url if url is None else url)
        return factory

    def test_exact_bytes_published_and_existing_cache_reused(self):
        factory = self.opener()
        self.assertTrue(acquisition.download(self.root, self.entry, factory))
        self.assertEqual(self.target.read_bytes(), self.data)
        self.assertEqual(self.target.stat().st_nlink, 1)
        self.assertFalse(acquisition.download(self.root, self.entry, factory))
        factory.assert_called_once()

    def test_bad_digest_or_excess_size_never_publishes(self):
        for data in (b"X" * len(self.data), self.data + b"extra"):
            with self.assertRaises(VersionError):
                acquisition.download(self.root, self.entry, self.opener(data))
            self.assertFalse(self.target.exists())
            self.assertEqual(list(self.cache.iterdir()), [])

    def test_existing_invalid_cache_is_not_overwritten(self):
        self.target.write_bytes(b"preserve")
        factory = self.opener()
        with self.assertRaisesRegex(VersionError, "invalid; preserved"):
            acquisition.download(self.root, self.entry, factory)
        self.assertEqual(self.target.read_bytes(), b"preserve")
        factory.assert_not_called()

    def test_unknown_origin_and_insecure_redirect_block(self):
        for url in ("https://invalid.example/file", "http://files.pythonhosted.org/file",
                    "https://user@files.pythonhosted.org/file", "https://files.pythonhosted.org:444/file"):
            with self.assertRaises(VersionError):
                acquisition.download(self.root, self.entry, self.opener(url=url))
            self.assertFalse(self.target.exists())
        with self.assertRaises(VersionError):
            acquisition.Redirect("files.pythonhosted.org").redirect_request(
                None, None, 302, "", {}, "https://invalid.example/redirect")

    def test_stale_approval_and_lock_block_network(self):
        identity = {"release": "v4.5.0", "sdk": "1.0.1", "entries": [self.entry]}
        with patch.object(acquisition, "plan", return_value=(self.root, identity)), \
             patch.object(acquisition, "download") as download:
            with self.assertRaisesRegex(VersionError, "plan changed"):
                acquisition.acquire(self.root, "v4.5.0", None, "b" * 64)
            with acquisition.life.lifecycle_lock(self.root):
                with self.assertRaises(FileExistsError):
                    acquisition.acquire(self.root, "v4.5.0", None, acquisition.life.fingerprint(identity))
            download.assert_not_called()

    def test_current_sdk_checksums_use_actual_packaged_review_without_network(self):
        profile = {"sdk_recommended": "1.0.1"}
        expected = acquisition.profiles.reviewed_sdk_inputs(self.root, profile)[1]
        factory = self.opener()
        with patch.object(acquisition.profiles, "reviewed_inputs",
                          return_value=(self.root, {}, profile)), patch.object(
                acquisition.sdk_compatibility, "direct_profile") as legacy:
            report = acquisition.fetch_sdk_checksums(self.root, "v4.5.0", None,
                                                     opener_factory=factory)
        self.assertEqual(report["status"], "SDK_CHECKSUMS_AVAILABLE")
        self.assertEqual(report["sdk"], "1.0.1")
        self.assertFalse(report["build_ready"])
        self.assertEqual(report["artifacts"], expected["artifacts"])
        self.assertEqual(report["checksum_sha256"], acquisition.life.fingerprint(expected))
        self.assertEqual([item["file"] for item in report["artifacts"]], [
            "zephyr-sdk-1.0.1_windows-x86_64_minimal.7z",
            "toolchain_gnu_windows-x86_64_x86_64-zephyr-elf.7z"])
        self.assertEqual([item["sha256"] for item in report["artifacts"]], [
            "17a557e7c6cea5e5c589508fe45a3f26aca4fa2c6153fe3e7b03aeb4b93fea4b",
            "fc1267f928f1bae6a7fdc5733b89ac09dc20fdb05fadcd165913907c94866873"])
        self.assertEqual(list(self.cache.iterdir()), [])
        factory.assert_not_called()
        legacy.assert_not_called()

    def test_current_sdk_review_failure_never_falls_back_to_legacy(self):
        factory = self.opener()
        with patch.object(acquisition.profiles, "reviewed_inputs",
                          return_value=(self.root, {}, {"sdk_recommended": "1.0.1"})), patch.object(
                acquisition.profiles, "reviewed_sdk_inputs",
                side_effect=VersionError("Packaged SDK review digest mismatch")), patch.object(
                acquisition.sdk_compatibility, "direct_profile") as legacy:
            with self.assertRaisesRegex(VersionError, "digest mismatch"):
                acquisition.fetch_sdk_checksums(self.root, "v4.5.0", None, opener_factory=factory)
        legacy.assert_not_called()
        factory.assert_not_called()

    def test_legacy_pinned_sdk_and_unsupported_sdk_remain_distinct(self):
        factory = self.opener()
        with patch.object(acquisition.profiles, "reviewed_inputs",
                          return_value=(self.root, {}, {"sdk_recommended": "0.17.4"})), patch.object(
                acquisition.profiles, "reviewed_sdk_inputs") as current:
            report = acquisition.fetch_sdk_checksums(self.root, "v4.1.0", None, opener_factory=factory)
            self.assertEqual(report["sdk"], "0.17.4")
            self.assertEqual(report["artifacts"][0]["checksum_source"], "official-release-api")
            current.assert_not_called()
        with patch.object(acquisition.profiles, "reviewed_inputs",
                          return_value=(self.root, {}, {"sdk_recommended": "9.9.9"})):
            with self.assertRaisesRegex(VersionError, "No supported upstream checksum candidate"):
                acquisition.fetch_sdk_checksums(self.root, "v4.5.0", None, opener_factory=factory)
        factory.assert_not_called()

    def test_download_review_fails_before_cache_work_when_required_package_missing(self):
        profile = {"status": "requirements-identified", "blockers": [],
                   "python_minimum": "3.9", "cmake_minimum": "3.28",
                   "requirements": [{"kind": "requirement", "text": "requests>=2.33.0"}]}
        with patch.object(acquisition.profiles, "reviewed_inputs",
                          return_value=(self.root, {}, profile, {"packages": []}, {}, "a" * 64)), \
             patch.object(acquisition, "cache_path") as cache_path, \
             patch.object(acquisition, "download") as download:
            with self.assertRaisesRegex(VersionError, "missing compatible direct requirements.*requests"):
                acquisition.review(self.root, "v4.5.0", None)
            cache_path.assert_not_called()
            download.assert_not_called()
        self.assertEqual(list(self.cache.iterdir()), [])

    def test_legacy_sdk_cache_paths_separate_same_name(self):
        name = "toolchain_windows-x86_64_x86_64-zephyr-elf.7z"
        paths = []
        for version in ("0.16.8", "0.17.4"):
            item = {**self.artifact, "file": name,
                    "url": "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/v" + version + "/" + name,
                    "licence_files": self.artifact["license_files"]}
            entry = acquisition.validate_item(item, version)
            paths.append(entry["relative_path"])
            self.assertEqual(entry["relative_path"], "cache/sdk-v" + version + "/" + name)
        self.assertNotEqual(*paths)


if __name__ == "__main__":
    unittest.main()
