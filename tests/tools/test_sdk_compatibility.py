# SPDX-License-Identifier: Apache-2.0
"""Legacy SDK layout contracts; synthetic data is not upstream approval."""
import json
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest

TOOLS = Path(__file__).resolve().parents[2] / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import sdk_compatibility as sdk


class SDKCompatibilityTests(unittest.TestCase):
    def entry(self, name, directory=False, size=1, **attributes):
        return SimpleNamespace(filename=name, is_directory=directory,
                               uncompressed=size, **attributes)

    def record(self, version="0.17.4"):
        layout = sdk.layout(version)
        return {"version": version, "host": sdk.HOST, "toolchain": sdk.TARGET,
                "artifacts": [{"file": name, "url":
                               "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/v" + version + "/" + name}
                              for name in (layout["minimal"], layout["toolchain"])]}

    def test_legacy_and_current_compiler_paths_are_distinct(self):
        for version in ("0.16.8", "0.17.4"):
            self.assertEqual(sdk.layout(version)["compiler"], "x86_64-zephyr-elf/bin/x86_64-zephyr-elf-gcc.exe")
            self.assertEqual(sdk.layout(version)["toolchain"], "toolchain_windows-x86_64_x86_64-zephyr-elf.7z")
        self.assertEqual(sdk.layout("1.0.1")["compiler"], "gnu/x86_64-zephyr-elf/bin/x86_64-zephyr-elf-gcc.exe")
        with self.assertRaisesRegex(ValueError, "No reviewed SDK"):
            sdk.layout("0.15.2")

    def test_exact_archive_pair_and_origin_required(self):
        record = self.record()
        self.assertEqual(sdk.validate_legacy(record), record["artifacts"])
        record["artifacts"].reverse()
        with self.assertRaisesRegex(ValueError, "archive pair"):
            sdk.validate_legacy(record)
        record = self.record()
        record["artifacts"][0]["url"] = record["artifacts"][0]["url"].replace("v0.17.4", "v0.16.8")
        with self.assertRaisesRegex(ValueError, "origin"):
            sdk.validate_legacy(record)

    def test_candidates_are_not_returned_as_reviewed_profiles(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "catalog.json"
            candidate = self.record()
            data = {"schema": 1, "reviewed_profiles": [], "review_candidates": [candidate]}
            path.write_text(json.dumps(data), encoding="utf-8")
            self.assertEqual(sdk.read_catalog(path), [])
            data["reviewed_profiles"] = [candidate, candidate]
            path.write_text(json.dumps(data), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Duplicate"):
                sdk.read_catalog(path)

    def test_archive_paths_fail_closed(self):
        for name in (".", "../escape", "/absolute", "a\\b", "C:stream", "a/../b",
                     "a//b", "a/CON.txt", "a/trailing.", "a/trailing ", "a/<file>"):
            with self.subTest(name=name):
                with self.assertRaisesRegex(ValueError, "Unsafe"):
                    sdk.archive_members([self.entry(name)])
        with self.assertRaisesRegex(ValueError, "Unsafe"):
            sdk.archive_members([self.entry("link", is_symlink=True)])
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            sdk.archive_members([self.entry("File"), self.entry("file")])
        with self.assertRaisesRegex(ValueError, "parent directory"):
            sdk.archive_members([self.entry("file"), self.entry("file/child")])
        with self.assertRaisesRegex(ValueError, "expansion"):
            sdk.archive_members([self.entry("large", size=8 * 1024**3 + 1)])
        with self.assertRaisesRegex(ValueError, "Invalid SDK archive expansion size"):
            sdk.archive_members([self.entry("bad-size", size=-1)])
        self.assertEqual(sdk.archive_members([self.entry("sdk", True), self.entry("sdk/sdk_version")]),
                         {"sdk": True, "sdk/sdk_version": False})


if __name__ == "__main__":
    unittest.main()
