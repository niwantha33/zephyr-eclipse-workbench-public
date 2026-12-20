# SPDX-License-Identifier: Apache-2.0
"""Real offline pip resolution of synthetic, independently versioned wheels."""
import hashlib
import importlib.util
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

TOOLS = Path(__file__).resolve().parents[2] / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import release_profile_lock as lock
from release_sources import VersionError


def profile(west="west>=1", constraint="leaf<2", sdk="1.0.1"):
    return {"status": "requirements-identified", "blockers": [], "python_minimum": "3.9",
            "cmake_minimum": "3.20", "sdk_recommended": sdk,
            "requirements": [{"kind": "requirement", "text": west},
                             {"kind": "constraint", "text": constraint}]}


class ProfileLockTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.cache = Path(self.temp.name).resolve()
        self.items = []

    def wheel(self, name, version, dependencies=()):
        folder = name + "-" + version + ".dist-info/"
        filename = name + "-" + version + "-py3-none-any.whl"
        path = self.cache / filename
        metadata = "Metadata-Version: 2.1\nName: " + name + "\nVersion: " + version + "\n"
        metadata += "".join("Requires-Dist: " + dep + "\n" for dep in dependencies) + "\n"
        notice = b"Synthetic test fixture; not an upstream approval.\n"
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr(folder + "METADATA", metadata)
            archive.writestr(folder + "WHEEL", "Wheel-Version: 1.0\nRoot-Is-Purelib: true\nTag: py3-none-any\n")
            archive.writestr(folder + "RECORD", "")
            archive.writestr(folder + "LICENSE", notice)
        record = {"file": filename, "name": name, "version": version,
                  "url": "https://files.pythonhosted.org/packages/fixture/" + filename,
                  "size": path.stat().st_size, "sha256": lock.digest(path),
                  "review": "approved-build-use", "mandatory_fees": False,
                  "license_files": [{"path": folder + "LICENSE", "sha256": hashlib.sha256(notice).hexdigest()}]}
        self.items.append(record)
        return record

    def wheelhouse(self):
        self.wheel("west", "1.0", ["leaf<2"])
        self.wheel("west", "2.0", ["leaf>=2"])
        self.wheel("leaf", "1.0")
        self.wheel("leaf", "2.0")
        self.wheel("cmake", "3.31")
        self.wheel("ninja", "1.13")

    @unittest.skipUnless(importlib.util.find_spec("pip"), "pip required for local resolver fixture")
    def test_real_solver_produces_different_transitive_locks_without_installing(self):
        self.wheelhouse()
        before = {p.name: lock.digest(p) for p in self.cache.iterdir()}
        with patch.dict(os.environ, {"PIP_INDEX_URL": "https://invalid.example/", "PIP_TARGET": str(self.cache / "bad"),
                                     "PIP_FIND_LINKS": "https://invalid.example/"}):
            old = lock.resolve_wheels(profile("west<2"), self.items, self.cache)
            new = lock.resolve_wheels(profile("west>=2", "leaf>=2"), self.items, self.cache)
        versions = lambda result: {r["name"]: r["version"] for r in result["packages"]}
        self.assertEqual({"west": "1.0", "leaf": "1.0", "cmake": "3.31", "ninja": "1.13"}, versions(old))
        self.assertEqual({"west": "2.0", "leaf": "2.0", "cmake": "3.31", "ninja": "1.13"}, versions(new))
        self.assertEqual(before, {p.name: lock.digest(p) for p in self.cache.iterdir()})
        self.assertFalse((self.cache / "bad").exists())

    @unittest.skipUnless(importlib.util.find_spec("pip"), "pip required for local resolver fixture")
    def test_unavailable_version_has_no_online_fallback(self):
        self.wheelhouse()
        with self.assertRaisesRegex(VersionError, "cannot resolve this release"):
            lock.resolve_wheels(profile("west>=9"), self.items, self.cache)

    def test_tampered_wheel_and_licence_fail_before_solver(self):
        item = self.wheel("west", "1.0")
        item["license_files"][0]["sha256"] = "0" * 64
        with patch.object(lock.subprocess, "run") as run:
            with self.assertRaisesRegex(VersionError, "licence bytes differ"):
                lock.resolve_wheels(profile(), self.items, self.cache)
            item["sha256"] = "0" * 64
            with self.assertRaisesRegex(VersionError, "differs from reviewed bytes"):
                lock.resolve_wheels(profile(), self.items, self.cache)
            run.assert_not_called()

    def test_direct_url_transitive_dependency_and_unreviewed_artifact_rejected(self):
        item = self.wheel("west", "1.0", ["leaf @ https://invalid.example/leaf.whl"])
        with patch.object(lock.subprocess, "run") as run:
            with self.assertRaisesRegex(VersionError, "Direct URL"):
                lock.resolve_wheels(profile(), self.items, self.cache)
            item["review"] = "pending"
            with self.assertRaisesRegex(VersionError, "reviewed identity"):
                lock.resolve_wheels(profile(), self.items, self.cache)
            item["review"] = "approved-build-use"
            item["url"] = "https://invalid.example/west.whl"
            with self.assertRaisesRegex(VersionError, "unreviewed download origin"):
                lock.resolve_wheels(profile(), self.items, self.cache)
            run.assert_not_called()

    def test_catalogue_coverage_detects_missing_requirements_before_acquisition(self):
        from packaging.tags import Tag
        self.wheelhouse()
        tags = {Tag("py3", "none", "any")}
        selected = profile()
        selected["requirements"].extend([
            {"kind": "requirement", "text": "requests>=2.33.0"},
            {"kind": "requirement", "text": 'windows-curses; sys_platform == "win32"'},
            {"kind": "constraint", "text": "west>=9"},
        ])
        gaps = lock.catalogue_gaps(selected, self.items, tags=tags,
                                   environment={"sys_platform": "win32"})
        self.assertEqual([row["name"] for row in gaps], ["requests", "west", "windows-curses"])
        self.assertEqual(gaps[1]["catalogued_versions"], ["1.0", "2.0"])
        gaps = lock.catalogue_gaps(selected, self.items, tags=tags,
                                   environment={"sys_platform": "linux"})
        self.assertEqual([row["name"] for row in gaps], ["requests", "west"])

    def test_catalogue_coverage_matches_all_constraints_and_wheel_tags(self):
        from packaging.tags import Tag
        self.wheelhouse()
        selected = profile("west>=2", "west<2")
        with patch.object(lock, "sys_tags", return_value=[Tag("py3", "none", "any")]):
            with self.assertRaisesRegex(VersionError, "missing compatible direct requirements.*west"):
                lock.require_catalogue_coverage(selected, self.items)
        gaps = lock.catalogue_gaps(profile(), self.items, tags={Tag("cp313", "cp313", "win_amd64")})
        self.assertEqual([row["name"] for row in gaps], ["cmake", "ninja", "west"])

    def test_alternate_catalogue_does_not_mutate_starter_or_accept_conflicts(self):
        self.wheelhouse()
        extra = self.wheel("requests", "2.33.0")
        starter = {"packages": self.items[:-1],
                   "alternate_release_packages": {"v4.5.0": {
                       "schema": 1, "host": "windows-x86_64",
                       "review_evidence_sha256": "a" * 64,
                       "review_decisions_sha256": "b" * 64,
                       "packages": [extra]}}}
        merged = lock.alternate_packages(starter, "v4.5.0")
        self.assertEqual(merged["packages"], self.items)
        self.assertNotIn(extra, starter["packages"])
        self.assertIs(lock.alternate_packages(starter, "v4.3.0"), starter)
        additions = starter["alternate_release_packages"]["v4.5.0"]
        additions["packages"] = [{**self.items[0], "sha256": "f" * 64}]
        with self.assertRaisesRegex(VersionError, "Conflicting reviewed wheel"):
            lock.alternate_packages(starter, "v4.5.0")
        additions["review_decisions_sha256"] = ""
        with self.assertRaisesRegex(VersionError, "Invalid reviewed alternate-release catalogue"):
            lock.alternate_packages(starter, "v4.5.0")

    def test_sdk_requires_exact_release_host_and_toolchain(self):
        def sdk(version):
            return {"version": version, "host": "windows-x86_64", "toolchain": "x86_64-zephyr-elf",
                    "artifacts": [{"file": "sdk.7z", "size": 1, "sha256": "a" * 64,
                                   "url": "https://github.com/zephyrproject-rtos/sdk-ng/releases/download/v" + version + "/sdk.7z",
                                   "review": "approved-build-use", "mandatory_fees": False,
                                   "licence_files": [{"path": "LICENSE", "sha256": "b" * 64}]}]}
        older, newer = sdk("0.16.8"), sdk("1.0.1")
        host, toolchain = "windows-x86_64", "x86_64-zephyr-elf"
        self.assertEqual(older, lock.select_sdk(profile(sdk="0.16.8"), [older, newer], host, toolchain))
        self.assertEqual(newer, lock.select_sdk(profile(), [older, newer], host, toolchain))
        with self.assertRaisesRegex(VersionError, "No unique reviewed SDK"):
            lock.select_sdk(profile(sdk="0.17.0"), [older, newer], host, toolchain)
        with self.assertRaisesRegex(VersionError, "No unique reviewed SDK"):
            lock.select_sdk(profile(), [older, newer], "linux-x86_64", toolchain)
        newer["artifacts"][0]["url"] = "https://invalid.example/sdk.7z"
        with self.assertRaisesRegex(VersionError, "origin or identity"):
            lock.select_sdk(profile(), [older, newer], host, toolchain)

    def test_unresolved_requirements_and_python_minimum_block_before_solver(self):
        p = profile(); p["blockers"] = ["unknown metadata"]
        with patch.object(lock.subprocess, "run") as run:
            with self.assertRaisesRegex(VersionError, "requirements are unresolved"):
                lock.resolve_wheels(p, [], self.cache)
            p = profile(); p["python_minimum"] = "99.0"
            with self.assertRaisesRegex(VersionError, "below the release minimum"):
                lock.resolve_wheels(p, [], self.cache)
            run.assert_not_called()


if __name__ == "__main__":
    unittest.main()
