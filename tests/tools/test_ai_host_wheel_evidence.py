# SPDX-License-Identifier: Apache-2.0
import hashlib
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile

from packaging.markers import default_environment
from packaging.tags import Tag

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import ai_host_wheel_evidence as evidence


def row(name, version="1.0", requires=(), extras=(), python=None):
    return {"artifact": {"name": name, "version": version}, "requires_dist": list(requires),
            "provides_extra": list(extras), "requires_python": python}


def make_wheel(directory, name="example", extra_metadata="", files=None):
    filename = name + "-1.0-py3-none-any.whl"
    path = directory / filename
    prefix = name + "-1.0.dist-info/"
    metadata = ("Metadata-Version: 2.4\nName: " + name + "\nVersion: 1.0\n"
                "License-Expression: MIT\n" + extra_metadata + "\n")
    with zipfile.ZipFile(path, "w") as archive:
        archive.writestr(prefix + "METADATA", metadata)
        for member, data in (files or {}).items():
            archive.writestr(member.replace("@/", prefix), data)
    return {"name": name, "version": "1.0", "file": filename,
            "size": path.stat().st_size, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}


class HostWheelEvidenceTests(unittest.TestCase):
    def setUp(self):
        self.env = dict(default_environment(), sys_platform="win32",
                        python_version="3.12", python_full_version="3.12.1")

    def test_extras_and_cycles_and_platform_markers(self):
        rows = [row("exporter", requires=["core[fast]>=1", "linux-only; sys_platform == 'linux'"]),
                row("core", requires=["accel; extra == 'fast'", "exporter"], extras=["fast"]),
                row("accel"), row("unused")]
        result = evidence.graph(["exporter==1.0"], rows, self.env)
        self.assertTrue(result["declared_metadata_closure"])
        self.assertEqual([x["name"] for x in result["selected"]], ["accel", "core", "exporter"])
        self.assertEqual(result["unused_wheels"], ["unused"])

    def test_unresolved_conditions(self):
        rows = [row("exporter", requires=["missing", "core>=2",
                                         "direct @ https://example.invalid/core.whl", "helper[unknown]"]),
                row("core"), row("helper", python=">=3.13")]
        result = evidence.graph(["exporter==1.0"], rows, self.env)
        self.assertFalse(result["declared_metadata_closure"])
        self.assertEqual({i["reason"] for i in result["unresolved"]},
                         {"missing-wheel", "version-mismatch", "direct-reference-unresolved",
                          "unknown-extra", "requires-python-mismatch"})

    def test_extra_propagates_after_initial_visit(self):
        rows = [row("core", requires=["helper; extra == 'fast'"], extras=["fast"]),
                row("exporter", requires=["core[fast]"]), row("helper")]
        result = evidence.graph(["core==1.0", "exporter==1.0"], rows, self.env)
        self.assertTrue(result["declared_metadata_closure"])
        self.assertIn("helper", [r["name"] for r in result["selected"]])

    def test_exact_roots_and_unique_wheels(self):
        for roots, rows in [(["example>=1"], [row("example")]),
                            (["example==1.*"], [row("example")]),
                            (["example==1.0"], [row("example"), row("example")])]:
            with self.assertRaises(ValueError):
                evidence.graph(roots, rows, self.env)

    def test_root_local_build_suffix_is_exact(self):
        result = evidence.graph(["example==1.0"], [row("example", "1.0+cpu")], self.env)
        self.assertFalse(result["declared_metadata_closure"])
        self.assertEqual(result["unresolved"][0]["reason"], "version-mismatch")

    def test_wheel_notice_and_native_payload(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            item = make_wheel(root, extra_metadata="License-File: terms.txt\nLicense-File: missing.txt\n"
                              "Requires-Python: >=3.10\nRequires-Dist: core>=1\n",
                              files={"@/licenses/terms.txt": b"Synthetic terms", "example/core.dll": b"fixture"})
            result = evidence.inspect(root / item["file"], item)
            self.assertEqual(result["missing_license_files"], ["missing.txt"])
            self.assertEqual(result["declared_license_files"][0]["sha256"],
                             hashlib.sha256(b"Synthetic terms").hexdigest())
            self.assertEqual(result["native_payload_candidates"], ["example/core.dll"])
            self.assertIn("declared-licence-file-missing", result["review_flags"])
            self.assertEqual(result["requires_dist"], ["core>=1"])
            self.assertEqual(result["review"], "pending")

    def test_hash_and_compatibility_and_no_approval(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            item = make_wheel(root, files={"@/LICENSE": b"Synthetic terms"})
            request = {"schema": 1, "release": "v4.5.0", "roots": ["example==1.0"], "wheels": [item]}
            tags = {Tag("py3", "none", "any")}
            report = evidence.collect(request, root, tags, self.env)
            self.assertTrue(report["dependency_graph"]["declared_metadata_closure"])
            for flag in ("provenance_verified", "host_dependencies_qualified", "licence_approved",
                         "runtime_qualified", "firmware_built", "hardware_tested"):
                self.assertIs(report[flag], False)
            with self.assertRaises(ValueError):
                evidence.collect(request, root, {Tag("cp312", "cp312", "win_amd64")}, self.env)
            item["sha256"] = "0" * 64
            with self.assertRaises(ValueError):
                evidence.collect(request, root, tags, self.env)


if __name__ == "__main__":
    unittest.main()
