# SPDX-License-Identifier: Apache-2.0
"""Validate locally generated Docopt wheel evidence without executing source."""
import base64
import hashlib
import io
import json
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import release_profile_lock as profiles
from release_sources import VersionError


class ReviewedSourceWheelTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.cache = Path(temp.name).resolve()
        self.code = b"# synthetic fixture\n"
        self.licence = b"synthetic notice"
        source = self.cache / "docopt-0.6.2.tar.gz"
        with tarfile.open(source, "w:gz") as archive:
            for name, data in (("docopt.py", self.code), ("LICENSE-MIT", self.licence)):
                entry = tarfile.TarInfo("docopt-0.6.2/" + name)
                entry.size = len(data)
                archive.addfile(entry, io.BytesIO(data))
        self.record = {"name": "docopt", "version": "0.6.2", "file": source.name,
                       "size": source.stat().st_size, "sha256": profiles.digest(source),
                       "review": "approved-build-use", "mandatory_fees": False,
                       "license_files": [{"path": "docopt-0.6.2/LICENSE-MIT",
                                          "sha256": hashlib.sha256(self.licence).hexdigest()}]}
        self.wheel = self.cache / "docopt-0.6.2-py3-none-any.whl"

    def write_wheel(self, code=None, extra=None):
        info = "docopt-0.6.2.dist-info/"
        files = {"docopt.py": self.code if code is None else code,
                 info + "METADATA": b"Metadata-Version: 2.1\nName: docopt\nVersion: 0.6.2\n",
                 info + "WHEEL": b"Wheel-Version: 1.0\nRoot-Is-Purelib: true\nTag: py3-none-any\n",
                 info + "LICENSE-MIT": self.licence}
        if extra:
            files.update(extra)
        lines = []
        for name, data in files.items():
            checksum = base64.urlsafe_b64encode(hashlib.sha256(data).digest()).decode().rstrip("=")
            lines.append(f"{name},sha256={checksum},{len(data)}")
        files[info + "RECORD"] = ("\n".join(lines + [info + "RECORD,,"]) + "\n").encode()
        with zipfile.ZipFile(self.wheel, "w") as archive:
            for name, data in files.items():
                archive.writestr(name, data)
        (self.cache / "docopt-local-build.json").write_text(json.dumps({
            "name": "docopt", "version": "0.6.2", "source_sha256": self.record["sha256"],
            "wheel_sha256": profiles.digest(self.wheel), "wheel": self.wheel.name
        }))

    def test_exact_source_and_notice_bytes_accepted(self):
        self.write_wheel()
        result = profiles.reviewed_docopt_wheel(self.record, self.cache)
        self.assertEqual(result["sha256"], profiles.digest(self.wheel))
        self.assertEqual(result["local_source"]["sha256"], self.record["sha256"])

    def test_changed_executable_refused_even_with_matching_local_receipt(self):
        self.write_wheel(code=b"changed executable")
        with self.assertRaisesRegex(VersionError, "executable code differs"):
            profiles.reviewed_docopt_wheel(self.record, self.cache)

    def test_extra_code_refused_even_with_matching_record(self):
        self.write_wheel(extra={"extra.pth": b"import extra"})
        with self.assertRaisesRegex(VersionError, "Unexpected executable"):
            profiles.reviewed_docopt_wheel(self.record, self.cache)

    def test_materialize_exact_module_and_licence_without_executing_source(self):
        from unittest.mock import patch
        with patch.object(profiles.subprocess, "run", side_effect=AssertionError("source execution forbidden")):
            first = profiles.materialize_docopt_wheel(self.record, self.cache)
            self.assertEqual(profiles.materialize_docopt_wheel(self.record, self.cache), first)
        wheel = self.cache / first["file"]
        with zipfile.ZipFile(wheel) as zipped:
            self.assertEqual(zipped.read("docopt.py"), self.code)
            self.assertEqual(zipped.read("docopt-0.6.2.dist-info/LICENSE-MIT"), self.licence)
        self.assertEqual(first["sha256"], profiles.digest(wheel))
        self.assertEqual(wheel.stat().st_nlink, 1)

    def test_materialize_recovers_only_identical_unreceipted_wheel(self):
        first = profiles.materialize_docopt_wheel(self.record, self.cache)
        proof = self.cache / "docopt-local-build.json"
        proof.unlink()
        self.assertEqual(profiles.materialize_docopt_wheel(self.record, self.cache), first)
        proof.unlink()
        wheel = self.cache / first["file"]
        wheel.write_bytes(b"unrelated bytes")
        with self.assertRaisesRegex(VersionError, "Existing Docopt wheel differs"):
            profiles.materialize_docopt_wheel(self.record, self.cache)
        self.assertEqual(wheel.read_bytes(), b"unrelated bytes")
        self.assertFalse(proof.exists())

    def test_materialized_wheel_installs_with_real_offline_pip(self):
        import importlib.util
        import subprocess
        if importlib.util.find_spec("pip") is None:
            self.skipTest("pip is required for the offline wheel installation fixture")
        record = profiles.materialize_docopt_wheel(self.record, self.cache)
        target = self.cache / "installed"
        subprocess.run([sys.executable, "-m", "pip", "--isolated", "install",
                        "--disable-pip-version-check", "--no-cache-dir", "--no-index",
                        "--no-deps", "--target", str(target), str(self.cache / record["file"])],
                       check=True, capture_output=True, timeout=60)
        self.assertEqual((target / "docopt.py").read_bytes(), self.code)
        self.assertEqual((target / "docopt-0.6.2.dist-info/LICENSE-MIT").read_bytes(), self.licence)

    def test_materialize_refuses_tampered_source(self):
        (self.cache / self.record["file"]).write_bytes(b"bad")
        with self.assertRaisesRegex(VersionError, "source differs"):
            profiles.materialize_docopt_wheel(self.record, self.cache)
        self.assertFalse(self.wheel.exists())
        self.assertFalse((self.cache / "docopt-local-build.json").exists())

    def test_missing_build_receipt_is_not_an_approval(self):
        self.assertIsNone(profiles.reviewed_docopt_wheel(self.record, self.cache))


if __name__ == "__main__":
    unittest.main()
