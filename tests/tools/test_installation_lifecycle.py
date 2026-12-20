# SPDX-License-Identifier: Apache-2.0
"""Real temporary-directory tests for offline lifecycle maintenance."""
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

TOOLS = Path(__file__).resolve().parents[2] / "plugins/io.github.niwantha33.zew.ui/tools"
sys.path.insert(0, str(TOOLS))
import installation_lifecycle as life


class InstallationLifecycleTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.parent = Path(temp.name).resolve()
        self.root = self.parent / "Zephyr_4_5"
        self.root.mkdir()
        (self.root / ".zew-managed").write_bytes(b"source-only-win-x64-v1:v4.5.0\n")
        (self.root / "workspace").mkdir()
        (self.root / "workspace/module").write_bytes(b"verified source")
        (self.root / "cache").mkdir()
        self.other = self.parent / "Zephyr_4_4"
        self.other.mkdir()
        (self.other / "keep").write_bytes(b"untouched")
        self.app = self.parent / "my_project"
        self.app.mkdir()
        (self.app / "main.c").write_bytes(b"user source")
        self.refs = self.parent / "references.json"
        self.data = {"schema": 1, "complete_known_inventory": True, "scope": ["fixture workspace", "external projects"],
                     "unresolved": [], "active_jobs": [],
                     "references": [{"project": "other", "paths": [str(self.app), str(self.other)]}]}
        self.save_refs()

    def save_refs(self):
        self.refs.write_text(json.dumps(self.data), encoding="utf-8")

    def approved(self):
        value = life.plan(self.root, self.refs)
        return value, life.fingerprint(value)

    def test_actual_quarantine_restore_preserves_every_byte_and_other_roots(self):
        value, digest = self.approved()
        self.assertEqual("v4.5.0", value["inventory"]["release"])
        self.assertIn({"path": "cache", "kind": "directory"}, value["inventory"]["entries"])
        receipt = life.quarantine(value, digest, True)
        self.assertFalse(self.root.exists())
        self.assertTrue(receipt.is_file())
        self.assertEqual(value["inventory"], life.inventory(receipt.parent / "installation"))
        self.assertEqual(self.root, life.restore(receipt, digest, True))
        self.assertEqual(value, life.plan(self.root, self.refs))
        self.assertEqual(b"untouched", (self.other / "keep").read_bytes())
        self.assertEqual(b"user source", (self.app / "main.c").read_bytes())
        self.assertTrue(receipt.is_file())

    def test_approval_offline_confirmation_and_runtime_location_required(self):
        value, digest = self.approved()
        with self.assertRaisesRegex(ValueError, "digest"):
            life.quarantine(value, "0" * 64, True)
        with self.assertRaisesRegex(ValueError, "offline maintenance"):
            life.quarantine(value, digest)
        with patch.object(Path, "cwd", return_value=self.root):
            with self.assertRaisesRegex(ValueError, "outside"):
                life.quarantine(value, digest, True)
        self.assertTrue(self.root.is_dir())

    def test_project_reference_and_incomplete_scan_block(self):
        self.data["references"][0]["paths"].append(str(self.root / "workspace/zephyr"))
        self.save_refs()
        with self.assertRaisesRegex(ValueError, "referenced by project"):
            self.approved()
        self.data["references"][0]["paths"].pop()
        for key, bad in (("complete_known_inventory", False), ("active_jobs", ["build"]), ("unresolved", ["project"])):
            old = self.data[key]; self.data[key] = bad; self.save_refs()
            with self.assertRaisesRegex(ValueError, "incomplete or has active jobs"):
                self.approved()
            self.data[key] = old

    def test_embedded_projects_unknown_files_and_missing_marker_block(self):
        project = self.root / "projects/hello"; project.mkdir(parents=True)
        with self.assertRaisesRegex(ValueError, "Project files inside"):
            self.approved()
        project.rmdir()
        unexpected = self.root / "personal.txt"; unexpected.write_bytes(b"do not remove")
        with self.assertRaisesRegex(ValueError, "Unexpected top-level"):
            self.approved()
        unexpected.unlink()
        (self.root / ".zew-managed").unlink()
        with self.assertRaises(OSError):
            self.approved()

    def test_source_or_reference_change_after_review_blocks_move(self):
        value, digest = self.approved()
        source = self.root / "workspace/module"
        source.write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "changed; review"):
            life.quarantine(value, digest, True)
        source.write_bytes(b"verified source")
        self.data["scope"].append("another workspace"); self.save_refs()
        with self.assertRaisesRegex(ValueError, "changed; review"):
            life.quarantine(value, digest, True)
        self.assertTrue(self.root.is_dir())

    def test_restore_never_overwrites_or_accepts_modified_payload(self):
        value, digest = self.approved()
        receipt = life.quarantine(value, digest, True)
        self.root.mkdir()
        with self.assertRaisesRegex(ValueError, "already exists"):
            life.restore(receipt, digest, True)
        self.root.rmdir()
        payload = receipt.parent / "installation/workspace/module"
        payload.write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "content changed"):
            life.restore(receipt, digest, True)
        self.assertFalse(self.root.exists())
        self.assertTrue(payload.is_file())

    def test_restore_rechecks_reference_inventory(self):
        value, digest = self.approved()
        receipt = life.quarantine(value, digest, True)
        self.data["scope"].append("newly discovered workspace")
        self.save_refs()
        with self.assertRaisesRegex(ValueError, "Reference inventory changed"):
            life.restore(receipt, digest, True)
        self.assertFalse(self.root.exists())
        self.assertTrue((receipt.parent / "installation").is_dir())
        self.data["scope"].pop()
        self.save_refs()
        self.assertEqual(life.restore(receipt, digest, True), self.root)

    def test_failed_rename_preserves_original_and_receipt(self):
        value, digest = self.approved()
        with patch.object(Path, "rename", side_effect=PermissionError("in use")):
            with self.assertRaisesRegex(ValueError, "original retained"):
                life.quarantine(value, digest, True)
        self.assertEqual(value, life.plan(self.root, self.refs))
        receipts = list(self.parent.glob(".zew-quarantine-*/receipt.json"))
        self.assertEqual(1, len(receipts))
        self.assertEqual(value, life.read_json(receipts[0]))

    def test_lifecycle_lock_blocks_concurrent_backend(self):
        value, digest = self.approved()
        with life.lifecycle_lock(self.root):
            with self.assertRaises(FileExistsError):
                life.quarantine(value, digest, True)
        self.assertTrue(self.root.is_dir())

    def test_older_root_can_be_planned_but_project_must_be_relocated(self):
        (self.root / ".zew-managed").write_bytes(b"first-build-win-x64-v1\n")
        (self.root / ".zew-ready").write_bytes(b"ready marker\n")
        value, digest = self.approved()
        self.assertEqual("v4.4.0", value["inventory"]["release"])
        receipt = life.quarantine(value, digest, True)
        life.restore(receipt, digest, True)
        (self.root / "projects/hello_world").mkdir(parents=True)
        with self.assertRaisesRegex(ValueError, "Project files inside"):
            self.approved()

    def test_cli_plan_is_read_only_and_cannot_overwrite_record(self):
        output = self.parent / "plan.json"
        args = ["plan", "--root", str(self.root), "--references", str(self.refs), "--output", str(output)]
        response = life.main(args)
        self.assertEqual("review-required", response["status"])
        self.assertEqual(life.fingerprint(life.read_json(output)), response["plan_sha256"])
        with self.assertRaises(FileExistsError):
            life.main(args)
        with self.assertRaisesRegex(ValueError, "outside installation"):
            life.main(args[:-1] + [str(self.root / "plan.json")])
        self.assertTrue(self.root.is_dir())
        self.assertFalse(list(self.parent.glob(".zew-quarantine-*")))

    def test_recorded_root_ownership_is_bound_to_release(self):
        owner = self.root / ".zew-root-owner.json"
        record = {"schema": 1, "kind": "managed-root-reservation", "release": "v4.5.0",
                  "reservation": "12345678-1234-1234-1234-123456789abc"}
        owner.write_text(json.dumps(record), encoding="utf-8")
        value, digest = self.approved()
        receipt = life.quarantine(value, digest, True)
        self.assertEqual(life.restore(receipt, digest, True), self.root)
        record["release"] = "v4.4.0"
        owner.write_text(json.dumps(record), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "reservation identity mismatch"):
            self.approved()

    def test_link_and_hardlink_are_not_moved(self):
        target = self.app / "main.c"
        linked = self.root / "workspace/linked"
        try:
            linked.symlink_to(target)
        except (OSError, NotImplementedError):
            self.skipTest("Symlinks unavailable")
        with self.assertRaisesRegex(ValueError, "Link or reparse point"):
            self.approved()
        linked.unlink()
        try:
            os.link(target, linked)
        except (OSError, NotImplementedError):
            self.skipTest("Hard links unavailable")
        with self.assertRaisesRegex(ValueError, "hard-linked"):
            self.approved()
        self.assertEqual(b"user source", target.read_bytes())


if __name__ == "__main__":
    unittest.main()
