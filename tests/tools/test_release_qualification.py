# SPDX-License-Identifier: Apache-2.0
"""Synthetic build qualification fixtures; no hardware or native build claim."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import release_qualification as qualify
from release_sources import VersionError
from test_qualification_evidence import image


class QualificationTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="zew qualification ")
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.stage = self.root / "profile"
        self.stage.mkdir()
        self.workspace = self.root / "workspace"
        self.workspace.mkdir()
        self.source = self.workspace / "zephyr"
        self.source.mkdir()
        self.tools = {name: self.stage / (name + ".exe")
                      for name in ("python", "compiler", "cmake", "ninja")}
        self.tools["sdk"] = self.stage / "sdk"
        self.cache = self.stage / "CMakeCache.txt"

    def write_cache(self, override=None):
        values = {"CMAKE_C_COMPILER": self.tools["compiler"],
                  "CMAKE_MAKE_PROGRAM": self.tools["ninja"],
                  "Python3_EXECUTABLE": self.tools["python"],
                  "CMAKE_COMMAND": self.tools["cmake"], "ZEPHYR_BASE": self.source}
        values.update(override or {})
        self.cache.write_text("\n".join(k + ":FILEPATH=" + v.as_posix()
                                        for k, v in values.items()), encoding="utf-8")

    def test_cache_rejects_foreign_compiler_and_duplicate_selection(self):
        self.write_cache()
        self.assertEqual(len(qualify.verify_cmake_cache(self.cache, self.tools, self.source)), 5)
        self.write_cache({"CMAKE_C_COMPILER": self.root / "other/gcc.exe"})
        with self.assertRaisesRegex(VersionError, "CMAKE_C_COMPILER"):
            qualify.verify_cmake_cache(self.cache, self.tools, self.source)
        self.write_cache()
        with self.cache.open("a", encoding="utf-8") as out:
            out.write("\nPython3_EXECUTABLE:FILEPATH=other\n")
        with self.assertRaisesRegex(VersionError, "Ambiguous"):
            qualify.verify_cmake_cache(self.cache, self.tools, self.source)

    def test_firmware_must_be_executable_x86_elf(self):
        elf = self.stage / "zephyr.elf"
        header = bytearray(image())
        elf.write_bytes(header)
        self.assertEqual(qualify.firmware_evidence(elf)["elf_machine"], 3)
        header[18] = 40
        elf.write_bytes(header)
        with self.assertRaisesRegex(VersionError, "x86 ELF"):
            qualify.firmware_evidence(elf)
        elf.write_bytes(image()[:52])
        with self.assertRaisesRegex(VersionError, "program header table"):
            qualify.firmware_evidence(elf)
        elf.write_bytes(b"not firmware")
        with self.assertRaisesRegex(VersionError, "ELF size"):
            qualify.firmware_evidence(elf)

    def test_starter_and_command_use_separate_paths(self):
        attempt = self.stage / "attempt"
        attempt.mkdir()
        project, hashes = qualify.starter(attempt)
        command = qualify.build_command(self.tools, project, attempt / "build")
        self.assertEqual(len(hashes), 3)
        self.assertEqual(command[0], str(self.tools["python"]))
        self.assertIn(qualify.BOARD, command)
        self.assertIn("-DCMAKE_MAKE_PROGRAM:FILEPATH=" + self.tools["ninja"].as_posix(), command)
        self.assertIn("-DPython3_EXECUTABLE:FILEPATH=" + self.tools["python"].as_posix(), command)
        self.assertIn("-DZEPHYR_MODULES=", command)
        self.assertFalse((self.root / ".zew-ready").exists())

    def test_environment_does_not_inherit_host_overrides(self):
        attempt = self.stage / "attempt"
        attempt.mkdir()
        host = {"SYSTEMROOT": "C:/Windows", "PATH": "foreign", "CMAKE_PREFIX_PATH": "foreign",
                "PYTHONPATH": "foreign", "GITHUB_TOKEN": "fixture", "HTTPS_PROXY": "foreign"}
        with patch.object(qualify.sources, "source_environment", return_value={"PATH": "managed"}) as source_env:
            env = qualify.build_environment(self.root, self.workspace, self.root / "git.exe",
                                            self.tools, attempt, host)
        self.assertEqual(source_env.call_args.kwargs["host"], {"SYSTEMROOT": "C:/Windows"})
        self.assertNotIn("GITHUB_TOKEN", env)
        self.assertNotIn("HTTPS_PROXY", env)
        self.assertNotIn("foreign", env["PATH"])
        self.assertEqual(env["ZEPHYR_TOOLCHAIN_VARIANT"], "zephyr")
        self.assertEqual(env["GIT_ALLOW_PROTOCOL"], "file")

    def test_failed_build_preserves_request_without_success_receipt(self):
        profile = "a" * 64
        stage = self.root / (".zew-python-profile-" + profile)
        stage.mkdir()
        bootstrap = self.root / "python"
        bootstrap.mkdir()
        (bootstrap / "python.exe").write_bytes(b"fixture")
        proposal = {"profile_sha256": profile, "release": "v4.5.0"}
        git = self.root / "git.exe"
        with patch.object(qualify.sources, "fresh_root", return_value=(self.root, self.workspace)), \
             patch.object(qualify.profiles, "plan_cached_profile", return_value=proposal), \
             patch.object(qualify, "verified_tools", return_value=(self.tools, {})), \
             patch.object(qualify, "verify_source"), \
             patch.object(qualify.shutil, "disk_usage", return_value=type("Disk", (), {"free": 3 * 1024**3})()), \
             patch.object(qualify, "build_environment", return_value={}), \
             patch.object(qualify.setup, "run", side_effect=subprocess.CalledProcessError(1, ["west"])):
            with self.assertRaises(subprocess.CalledProcessError):
                qualify.qualify(self.root, "v4.5.0", git, profile)
        attempt = stage / "build-qualification"
        self.assertTrue((attempt / "request.json").is_file())
        self.assertFalse((attempt / "receipt.json").exists())
        self.assertFalse((self.root / ".zew-ready").exists())


if __name__ == "__main__":
    unittest.main()
