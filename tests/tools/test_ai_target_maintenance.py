# SPDX-License-Identifier: Apache-2.0
import hashlib
import io
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import ai_target_source_stage as target
import ai_environment_maintenance as maintenance

life = maintenance.life


def source():
    return {"schema": 1, "kind": "zephyr-source-only", "status": "SOURCE_VERIFIED_ONLY",
            "release": "v4.5.0", "zephyr_commit": "a" * 40, "west_manifest_sha256": "b" * 64,
            "firmware_built": False, "modules": [{"name": "cmsis", "commit": "c" * 40,
            "installed_at_snapshot": True, "url": "https://github.com/example/cmsis"}]}


def manifest(row):
    return {"schema": 1, "kind": "ai-reviewed-target-manifest", "release": "v4.5.0",
            "sdk_candidate": "1.0.1", "zephyr_commit": "a" * 40, "manifest_sha256": "b" * 64,
            "scope": "local-cpu-build-use", "reviewer": "fixture", "review_date": "2026-12-05",
            "archives": [row]}


class TargetMaintenanceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.parent = Path(self.temp.name).resolve()
        self.source = self.parent / "zephyr"
        self.source.mkdir()
        self.root = self.parent / "ai"
        self.refs = self.parent / "references.json"
        self.references = {"schema": 1, "complete_known_inventory": True,
                           "unresolved": [], "active_jobs": [], "scope": ["fixture"],
                           "references": []}
        life.write_once(self.refs, self.references)

    def archive(self, extra=None):
        path = self.parent / "fixture.tar.gz"
        notice = b"Synthetic terms"
        with tarfile.open(path, "w:gz") as archive:
            member = tarfile.TarInfo("fixture/LICENSE")
            member.size = len(notice)
            archive.addfile(member, io.BytesIO(notice))
            if extra is not None:
                archive.addfile(extra)
        row = {"name": "executorch", "commit": "d" * 40,
               "url": "https://codeload.github.com/pytorch/executorch/tar.gz/" + "d" * 40,
               "review": "approved-build-use", "mandatory_fees": False,
               "cpu_only_reviewed": True, "rationale": "Synthetic fixture",
               "size": path.stat().st_size, "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
               "license_files": [{"path": "LICENSE", "sha256": hashlib.sha256(notice).hexdigest()}]}
        return path, row

    def test_exact_archive_and_notice(self):
        path, row = self.archive()
        result = target.inspect(path, row)
        self.assertEqual(result["members"], 1)
        self.assertEqual(target.validate(manifest(row), source()), "v4.5.0")
        row["license_files"][0]["sha256"] = "0" * 64
        with self.assertRaises(ValueError):
            target.inspect(path, row)

    def test_origin_and_review_required(self):
        _, row = self.archive()
        for key, value in (("url", "https://example.invalid/source.tar.gz"),
                           ("review", "pending"), ("cpu_only_reviewed", False)):
            with self.subTest(key=key), self.assertRaises(ValueError):
                target.validate(manifest(dict(row, **{key: value})), source())

    def test_archive_traversal_and_symlink_refused(self):
        for member in (tarfile.TarInfo("fixture/../escape"), tarfile.TarInfo("fixture/link")):
            if member.name.endswith("link"):
                member.type = tarfile.SYMTYPE
                member.linkname = "/outside"
            path, row = self.archive(member)
            with self.assertRaises(ValueError):
                target.inspect(path, row)

    def test_plan_is_read_only_and_stale_approval_refused(self):
        _, row = self.archive()
        review = manifest(row)
        proposed = target.plan(self.root, self.source, source(), review)
        self.assertFalse(self.root.exists())
        review["reviewer"] = "changed"
        with self.assertRaises(ValueError):
            target.stage(proposed, life.fingerprint(proposed), review, self.source, source)
        self.assertFalse(self.root.exists())

    def make_root(self, kind="ai-target-reservation"):
        _, row = self.archive()
        review = manifest(row)
        proposed = target.plan(self.root, self.source, source(), review)
        if kind == "ai-host-reservation":
            review["kind"] = "ai-reviewed-host-manifest"
            proposed.pop("kind")
            proposed["review_manifest_sha256"] = life.fingerprint(review)
        self.root.mkdir()
        life.write_once(self.root / "reservation.json", {"schema": 1, "kind": kind,
                        "root": str(self.root), "reservation": "12345678-1234-1234-1234-123456789abc",
                        "plan_sha256": life.fingerprint(proposed)})
        life.write_once(self.root / "plan.json", proposed)
        life.write_once(self.root / "review-manifest.json", review)
        folder = self.root / ("archives" if kind == "ai-target-reservation" else "wheels")
        folder.mkdir()
        (folder / "fixture.bin").write_bytes(b"preserved")

    @unittest.skipUnless(sys.platform in ("win32", "linux"), "Native maintenance host")
    def test_quarantine_restore_and_overwrite_refusal(self):
        self.make_root()
        record = maintenance.plan(self.root, self.refs)
        digest = life.fingerprint(record)
        with self.assertRaises(ValueError):
            maintenance.quarantine(record, digest)
        receipt = maintenance.quarantine(record, digest, True)
        self.assertFalse(self.root.exists())
        self.root.mkdir()
        with self.assertRaises(ValueError):
            maintenance.restore(receipt, digest, True)
        self.root.rmdir()
        self.assertEqual(maintenance.restore(receipt, digest, True), self.root)
        self.assertEqual((self.root / "archives/fixture.bin").read_bytes(), b"preserved")

    @unittest.skipUnless(sys.platform in ("win32", "linux"), "Native maintenance host")
    def test_host_reference_and_payload_change_refusal(self):
        self.make_root("ai-host-reservation")
        record = maintenance.plan(self.root, self.refs)
        digest = life.fingerprint(record)
        self.refs.unlink()
        self.references["references"] = [{"project": "fixture", "paths": [str(self.root / "venv")]}]
        life.write_once(self.refs, self.references)
        with self.assertRaises(ValueError):
            maintenance.quarantine(record, digest, True)
        self.assertTrue(self.root.exists())
        self.refs.unlink()
        self.references["references"] = []
        life.write_once(self.refs, self.references)
        (self.root / "wheels/fixture.bin").write_bytes(b"changed")
        with self.assertRaises(ValueError):
            maintenance.quarantine(record, digest, True)

    @unittest.skipUnless(sys.platform in ("win32", "linux"), "Native maintenance host")
    def test_changed_restore_reference_refused(self):
        self.make_root()
        record = maintenance.plan(self.root, self.refs)
        digest = life.fingerprint(record)
        receipt = maintenance.quarantine(record, digest, True)
        self.refs.unlink()
        self.references["scope"].append("changed")
        life.write_once(self.refs, self.references)
        with self.assertRaises(ValueError):
            maintenance.restore(receipt, digest, True)
        self.assertFalse(self.root.exists())


if __name__ == "__main__":
    unittest.main()
