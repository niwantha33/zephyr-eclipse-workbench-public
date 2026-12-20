# SPDX-License-Identifier: Apache-2.0
import copy
import hashlib
import io
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

from packaging.markers import default_environment
from packaging.tags import Tag

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import ai_host_install as installer


def source():
    return {"schema": 1, "kind": "zephyr-source-only", "status": "SOURCE_VERIFIED_ONLY",
            "release": "v4.5.0", "zephyr_commit": "a" * 40, "west_manifest_sha256": "b" * 64,
            "firmware_built": False,
            "modules": [{"name": "cmsis", "commit": "c" * 40, "installed_at_snapshot": True,
                         "url": "https://github.com/example/cmsis"}]}


def fixture():
    data = b"fixture"
    row = {"name": "example", "version": "1.0", "file": "example-1.0-py3-none-any.whl",
           "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
           "url": "https://files.pythonhosted.org/packages/example-1.0-py3-none-any.whl",
           "review": "approved-build-use", "mandatory_fees": False, "cpu_only_reviewed": True,
           "rationale": "Synthetic fixture, not an upstream approval",
           "license_files": [{"path": "example-1.0.dist-info/LICENSE", "sha256": "d" * 64}]}
    return {"schema": 1, "kind": "ai-reviewed-host-manifest", "release": "v4.5.0",
            "zephyr_commit": "a" * 40, "manifest_sha256": "b" * 64, "sdk_candidate": "1.0.1",
            "host_evidence_sha256": "e" * 64, "reviewer": "fixture reviewer",
            "review_date": "2026-12-05", "scope": "local-cpu-build-use",
            "roots": ["example==1.0"], "wheels": [row]}


class ReviewedHostInstallTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.parent = Path(self.temp.name).resolve()
        self.source_root = self.parent / "zephyr"
        self.source_root.mkdir()
        self.destination = self.parent / "ai"
        self.tags = {Tag("py3", "none", "any")}
        self.env = default_environment()
        self.manifest = fixture()

    def plan(self):
        return installer.plan(self.destination, self.source_root, source(), self.manifest,
                              self.tags, self.env)

    def test_plan_is_read_only_and_bound_to_review(self):
        plan = self.plan()
        self.assertFalse(self.destination.exists())
        self.assertEqual(plan["status"], "PLAN_ONLY")
        self.assertEqual(plan["review_manifest_sha256"], installer.life.fingerprint(self.manifest))
        self.assertFalse(plan["runtime_qualified"])

    def test_unreviewed_or_wrong_origin_rejected(self):
        for key, value in (("review", "pending"), ("cpu_only_reviewed", False),
                           ("mandatory_fees", True), ("license_files", []),
                           ("url", "https://example.invalid/example-1.0-py3-none-any.whl")):
            manifest = copy.deepcopy(self.manifest)
            manifest["wheels"][0][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                installer.validate_manifest(manifest, source(), self.tags)

    def test_source_and_host_mismatch_rejected(self):
        wrong = source()
        wrong["zephyr_commit"] = "f" * 40
        with self.assertRaises(ValueError):
            installer.validate_manifest(self.manifest, wrong, self.tags)
        with self.assertRaises(ValueError):
            installer.validate_manifest(self.manifest, source(), {Tag("cp312", "cp312", "win_amd64")})

    def test_destination_overlap_or_existing_rejected(self):
        for path in (self.source_root / "ai", self.source_root):
            with self.assertRaises(ValueError):
                installer.plan(path, self.source_root, source(), self.manifest, self.tags, self.env)

    def test_stale_approval_prevents_all_mutation(self):
        plan = self.plan()
        approved = installer.life.fingerprint(plan)
        self.manifest["reviewer"] = "different reviewer"
        with patch.object(installer, "download") as download, self.assertRaises(ValueError):
            installer.install(plan, approved, self.manifest, self.source_root, source,
                              self.tags, self.env)
        download.assert_not_called()
        self.assertFalse(self.destination.exists())

    def test_download_exact_bytes_and_no_overwrite(self):
        row = self.manifest["wheels"][0]
        target = self.parent / row["file"]
        with patch.object(installer.wheels, "open_exact", return_value=io.BytesIO(b"fixture")):
            installer.download(row, target)
        self.assertEqual(target.read_bytes(), b"fixture")
        with patch.object(installer.wheels, "open_exact", return_value=io.BytesIO(b"fixture")):
            with self.assertRaises(FileExistsError):
                installer.download(row, target)
        with patch.object(installer.wheels, "open_exact", return_value=io.BytesIO(b"corrupt")):
            with self.assertRaises(ValueError):
                installer.download(row, self.parent / "bad")

    def test_evidence_closure_and_notice_must_match(self):
        notice = self.manifest["wheels"][0]["license_files"][0]
        report = {"dependency_graph": {"declared_metadata_closure": True, "unused_wheels": []},
                  "rows": [{"artifact": {"name": "example"}, "notices": [notice],
                            "missing_license_files": [], "declared_license_files": [notice]}]}
        with patch.object(installer.host, "collect", return_value=report):
            self.manifest["host_evidence_sha256"] = installer.life.fingerprint(report)
            self.assertEqual(installer.verify_evidence(self.manifest, self.parent, self.tags, self.env), report)
            report["dependency_graph"]["unused_wheels"] = ["extra"]
            with self.assertRaises(ValueError):
                installer.verify_evidence(self.manifest, self.parent, self.tags, self.env)
            self.manifest["host_evidence_sha256"] = installer.life.fingerprint(report)
            with self.assertRaises(ValueError):
                installer.verify_evidence(self.manifest, self.parent, self.tags, self.env)
            report["dependency_graph"]["unused_wheels"] = []
            report["rows"][0]["missing_license_files"] = ["missing"]
            self.manifest["host_evidence_sha256"] = installer.life.fingerprint(report)
            with self.assertRaises(ValueError):
                installer.verify_evidence(self.manifest, self.parent, self.tags, self.env)


if __name__ == "__main__":
    unittest.main()
