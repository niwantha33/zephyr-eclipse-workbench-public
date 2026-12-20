# SPDX-License-Identifier: Apache-2.0
"""Temporary-directory coverage for reversible offline profile recovery."""
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] /
                       "plugins/io.github.niwantha33.zew.ui/tools"))
import profile_recovery as recovery
import installation_lifecycle as life


class RecoveryTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.parent = Path(tmp.name).resolve()
        self.root = self.parent / "Zephyr_4_5"
        self.root.mkdir()
        (self.root / ".zew-managed").write_bytes(b"source-only-win-x64-v1:v4.5.0\n")
        (self.root / "workspace").mkdir()
        (self.root / "workspace" / "source.c").write_bytes(b"unchanged source")
        (self.root / "cache").mkdir()
        (self.root / "cache" / "keep.whl").write_bytes(b"unchanged cache")
        self.digest = "a" * 64
        self.stage = self.root / (".zew-python-profile-" + self.digest)
        self.stage.mkdir()
        self.owner = self.stage / ".zew-profile-owner.json"
        life.write_once(self.owner, {"schema": 1, "kind": "profile-stage-reservation",
                                    "release": "v4.5.0", "profile_sha256": self.digest})
        (self.stage / "packages").mkdir()
        (self.stage / "packages" / "module.py").write_bytes(b"partial install")
        self.refs = self.parent / "references.json"
        self.data = {"schema": 1, "complete_known_inventory": True,
                     "scope": ["declared fixture"], "active_jobs": [], "unresolved": [],
                     "references": []}
        self.refs.write_text(json.dumps(self.data), encoding="utf-8")

    def review(self):
        value = recovery.review(self.root, self.digest, self.refs)
        return value, life.fingerprint(value)

    def test_roundtrip_preserves_source_cache_and_failed_stage(self):
        value, approval = self.review()
        before = life.inventory(self.root)
        receipt = recovery.quarantine(value, approval, True)
        self.assertFalse(self.stage.exists())
        self.assertEqual((self.root / "workspace/source.c").read_bytes(), b"unchanged source")
        self.assertEqual((self.root / "cache/keep.whl").read_bytes(), b"unchanged cache")
        self.assertEqual(recovery.restore(receipt, approval, True), self.stage)
        self.assertEqual(life.inventory(self.root), before)

    def test_unowned_stage_and_unknown_files_block(self):
        self.owner.unlink()
        with self.assertRaisesRegex(ValueError, "no ownership record"):
            self.review()
        with self.assertRaisesRegex(ValueError, "no ownership record"):
            life.inventory(self.root)
        life.write_once(self.owner, {"schema": 1, "kind": "profile-stage-reservation",
                                    "release": "v4.5.0", "profile_sha256": self.digest})
        (self.stage / "personal.txt").write_text("keep")
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            self.review()
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            life.inventory(self.root)

    def test_changed_profile_and_known_reference_block(self):
        value, approval = self.review()
        (self.stage / "packages/module.py").write_bytes(b"modified")
        with self.assertRaisesRegex(ValueError, "changed"):
            recovery.quarantine(value, approval, True)
        self.data["references"] = [{"project": "fixture", "paths": [str(self.root / "workspace")]}]
        self.refs.write_text(json.dumps(self.data), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "referenced by project"):
            self.review()

    def test_restore_never_overwrites_retry_or_changed_payload(self):
        value, approval = self.review()
        receipt = recovery.quarantine(value, approval, True)
        self.stage.mkdir()
        with self.assertRaisesRegex(ValueError, "already exists"):
            recovery.restore(receipt, approval, True)
        self.stage.rmdir()
        (receipt.parent / "profile/packages/module.py").write_bytes(b"modified")
        with self.assertRaisesRegex(ValueError, "changed"):
            recovery.restore(receipt, approval, True)
        self.assertFalse(self.stage.exists())

    def test_failed_rename_retains_original_and_receipt(self):
        value, approval = self.review()
        with patch.object(Path, "rename", side_effect=PermissionError("in use")):
            with self.assertRaisesRegex(ValueError, "original retained"):
                recovery.quarantine(value, approval, True)
        self.assertTrue(self.stage.is_dir())
        self.assertEqual(len(list(self.parent.glob(".zew-profile-recovery-*/receipt.json"))), 1)

    def test_explicit_approval_and_shared_lock(self):
        value, approval = self.review()
        with self.assertRaisesRegex(ValueError, "offline maintenance"):
            recovery.quarantine(value, approval)
        with self.assertRaisesRegex(ValueError, "digest"):
            recovery.quarantine(value, "b" * 64, True)
        with life.lifecycle_lock(self.root):
            with self.assertRaises(FileExistsError):
                recovery.quarantine(value, approval, True)
        self.assertTrue(self.stage.exists())


if __name__ == "__main__":
    unittest.main()
