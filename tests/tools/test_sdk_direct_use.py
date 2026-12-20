# SPDX-License-Identifier: Apache-2.0
"""Direct-use policy separates integrity from distribution review."""
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch, Mock
import io

TOOLS = Path(__file__).resolve().parents[2] / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import sdk_compatibility as sdk
import release_acquisition as acquisition
import release_profile_lock as profiles
import release_sdk


class DirectSDKTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.catalog = json.loads((TOOLS / sdk.CATALOG).read_text(encoding="utf-8"))

    def candidate(self, version):
        return next(row for row in self.catalog["review_candidates"] if row["version"] == version)

    def manifest(self, row):
        names = [item["file"] for item in row["artifacts"]]
        data = ("a" * 64 + "  " + names[0] + "\n" + "b" * 64 + " *" + names[1] + "\n").encode()
        row["manifest_size"] = len(data)
        return data

    def test_api_hashes_enable_exact_sdk_without_licence_preapproval(self):
        selected = sdk.direct_profile(self.candidate("0.17.4"), self.root)
        self.assertEqual(selected["use_policy"], sdk.DIRECT_USE)
        self.assertEqual(profiles.select_sdk({"sdk_recommended": "0.17.4"},
                                            [selected], sdk.HOST, sdk.TARGET), selected)
        self.assertEqual(release_sdk.reviewed_layout(selected), selected["artifacts"])
        for item in selected["artifacts"]:
            self.assertNotIn("licence_files", item)
            self.assertEqual(item["redistribution"], "not-authorized-by-this-record")
            self.assertEqual(item["checksum_source"], "official-release-api")
            self.assertEqual(acquisition.validate_item(item, "0.17.4")["sdk_version"], "0.17.4")

    def test_missing_checksum_manifest_blocks_then_exact_manifest_enables(self):
        row = self.candidate("0.16.8")
        with self.assertRaisesRegex(ValueError, "Retrieve official SDK checksums"):
            sdk.direct_profile(row, self.root)
        folder = self.root / sdk.cache_relative("0.16.8")
        folder.mkdir(parents=True)
        data = self.manifest(row)
        (folder / sdk.MANIFEST).write_bytes(data)
        selected = sdk.direct_profile(row, self.root)
        self.assertEqual([x["sha256"] for x in selected["artifacts"]], ["a" * 64, "b" * 64])
        for item in selected["artifacts"]:
            self.assertEqual(item["manifest_sha256"], hashlib.sha256(data).hexdigest())
            self.assertEqual(item["checksum_source"], "official-release-manifest")

    def test_manifest_rejects_missing_duplicate_and_malformed_entries(self):
        row = self.candidate("0.16.8")
        names = [item["file"] for item in row["artifacts"]]
        data = self.manifest(row)
        for bad in (data.splitlines()[0] + b"\n", data + data, data + b"not a checksum\n"):
            with self.assertRaises(ValueError):
                sdk.manifest_hashes(bad, names)

    def test_direct_use_does_not_authorize_changed_hash_origin_or_redistribution(self):
        selected = sdk.direct_profile(self.candidate("0.17.4"), self.root)
        item = selected["artifacts"][0]
        for key, value in (("sha256", None), ("url", "https://example.invalid/sdk.7z"),
                           ("redistribution", "approved"), ("notice_policy", "remove")):
            with self.subTest(key=key), self.assertRaises(ValueError):
                sdk.validate_direct_artifact({**item, key: value}, "0.17.4")

    def test_explicit_manifest_fetch_is_source_bound_and_cached(self):
        row = self.candidate("0.16.8")
        data = self.manifest(row)
        response = io.BytesIO(data)
        response.geturl = lambda: "https://release-assets.githubusercontent.com/fixture"
        factory = Mock()
        factory.return_value.open.return_value = response
        with patch.object(profiles, "reviewed_inputs", return_value=(self.root, {}, {"sdk_recommended": "0.16.8"})), \
             patch.object(acquisition.life, "read_json", return_value=self.catalog):
            first = acquisition.fetch_sdk_checksums(self.root, "v4.1.0", None, opener_factory=factory)
            second = acquisition.fetch_sdk_checksums(self.root, "v4.1.0", None, opener_factory=factory)
        self.assertEqual(first, second)
        self.assertEqual(first["status"], "SDK_CHECKSUMS_AVAILABLE")
        factory.assert_called_once()
        self.assertEqual((self.root / sdk.cache_relative("0.16.8") / sdk.MANIFEST).read_bytes(), data)


if __name__ == "__main__":
    unittest.main()
