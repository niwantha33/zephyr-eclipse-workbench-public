# SPDX-License-Identifier: Apache-2.0
"""Real Linux filesystem maintenance fixtures; no downloaded SDKs."""
import json
from pathlib import Path
import sys
import tempfile
import unittest
import uuid

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import linux_version_maintenance as maintenance
from linux_inventory import life, snapshot


@unittest.skipUnless(sys.platform == "linux", "native Linux maintenance")
class LinuxMaintenanceTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.parent = Path(temp.name).resolve()
        self.root = self.parent / "zephyr-4.5.0"
        self.root.mkdir()
        (self.root / ".zew-managed").write_bytes(b"source-only-linux-x64-v1:v4.5.0\n")
        request = {"root": str(self.root), "release": "v4.5.0",
                   "host_required": "linux-x86_64", "status": "PLAN_ONLY"}
        life.write_once(self.root / "install-request.json", request)
        life.write_once(self.root / ".zew-root-owner.json",
                        {"schema": 1, "kind": "linux-root-reservation", "root": str(self.root),
                         "release": "v4.5.0", "reservation": str(uuid.uuid4()),
                         "request_sha256": life.fingerprint(request)})
        (self.root / "python/lib").mkdir(parents=True)
        (self.root / "python/lib/module").write_bytes(b"runtime")
        (self.root / "python/lib64").symlink_to("lib")
        self.app = self.parent / "application.c"
        self.app.write_bytes(b"user application")
        self.refs = self.parent / "references.json"
        self.data = {"schema": 1, "complete_known_inventory": True, "scope": ["fixture"],
                     "unresolved": [], "active_jobs": [],
                     "references": [{"project": "fixture", "paths": [str(self.app)]}]}
        self.save_refs()

    def save_refs(self):
        self.refs.write_text(json.dumps(self.data), encoding="utf-8")

    def approved(self):
        plan = maintenance.plan(self.root, self.refs)
        return plan, life.fingerprint(plan)

    def test_quarantine_restore_preserves_links_modes_and_external_application(self):
        plan, digest = self.approved()
        baseline = snapshot(self.root)
        receipt = maintenance.quarantine(plan, digest, True)
        self.assertFalse(self.root.exists())
        self.assertEqual(snapshot(receipt.parent / "installation"), baseline)
        self.assertEqual(maintenance.restore(receipt, digest, True), self.root)
        self.assertEqual(snapshot(self.root), baseline)
        self.assertEqual(self.app.read_bytes(), b"user application")

    def test_restore_never_overwrites_existing_directory(self):
        plan, digest = self.approved()
        receipt = maintenance.quarantine(plan, digest, True)
        self.root.mkdir()
        with self.assertRaisesRegex(ValueError, "already exists"):
            maintenance.restore(receipt, digest, True)
        self.assertTrue(self.root.is_dir())
        self.assertTrue((receipt.parent / "installation").is_dir())

    def test_atomic_move_refuses_concurrent_empty_target(self):
        source = self.parent / "source"
        target = self.parent / "target"
        source.mkdir()
        target.mkdir()
        with self.assertRaisesRegex(ValueError, "already exists"):
            maintenance.rename_exclusive(source, target)
        self.assertTrue(source.is_dir())
        self.assertTrue(target.is_dir())

    def test_changed_references_and_payload_block_restore(self):
        plan, digest = self.approved()
        receipt = maintenance.quarantine(plan, digest, True)
        self.data["scope"].append("another workspace")
        self.save_refs()
        with self.assertRaisesRegex(ValueError, "Reference inventory changed"):
            maintenance.restore(receipt, digest, True)
        self.data["scope"].pop()
        self.save_refs()
        (receipt.parent / "installation/python/lib/module").write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "installation changed"):
            maintenance.restore(receipt, digest, True)
        self.assertFalse(self.root.exists())

    def test_external_link_unknown_content_and_reference_block(self):
        self.data["references"][0]["paths"].append(str(self.root))
        self.save_refs()
        with self.assertRaisesRegex(ValueError, "referenced by project"):
            self.approved()
        self.data["references"][0]["paths"].pop()
        self.save_refs()
        unknown = self.root / "personal.txt"
        unknown.write_text("preserve")
        with self.assertRaisesRegex(ValueError, "Unexpected installation file"):
            self.approved()
        unknown.unlink()
        (self.root / "python/outside").symlink_to(self.app)
        with self.assertRaisesRegex(ValueError, "External"):
            self.approved()

    def test_stale_plan_and_missing_offline_confirmation_block_move(self):
        plan, digest = self.approved()
        with self.assertRaisesRegex(ValueError, "offline"):
            maintenance.quarantine(plan, digest)
        (self.root / "python/lib/module").write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "changed; review"):
            maintenance.quarantine(plan, digest, True)
        self.assertTrue(self.root.is_dir())


if __name__ == "__main__":
    unittest.main()
