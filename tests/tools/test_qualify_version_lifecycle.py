# SPDX-License-Identifier: Apache-2.0
"""Exercise production quarantine/restore with real disposable files.

Firmware compilation and verification are simulated callbacks; filesystem
operations, reference validation, inventories and locks are not mocked.
"""
import hashlib
from pathlib import Path
import sys
import tempfile
import unittest
import uuid

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO / "scripts"))
sys.path.insert(0, str(REPO / "plugins/io.github.niwantha33.zew.ui/tools"))
import qualify_version_lifecycle as qualification
import installation_lifecycle as life


class LifecycleMatrixTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.parent = Path(temp.name).resolve()
        self.root = self.parent / "zephyr-4.5.0"
        self.evidence = self.parent / "evidence-4.5.0"
        self.evidence.mkdir()
        self.release = "v4.5.0"
        self.profile = "a" * 64
        self.stage = self.root / (".zew-python-profile-" + self.profile)
        self.elf = self.stage / "build-qualification/build/zephyr/zephyr.elf"
        self.spec = {"root": str(self.root), "release": self.release, "sdk": "1.0.1"}
        self.other = self.parent / "other-installation"
        self.other.mkdir()
        (self.other / "keep").write_bytes(b"other release")
        self.row = self.install()
        self.original_owner = self.row["reservation"]

    def build(self):
        self.elf.parent.mkdir(parents=True)
        life.write_once(self.stage / ".zew-profile-owner.json",
                        {"schema": 1, "kind": "profile-stage-reservation",
                         "release": self.release, "profile_sha256": self.profile})
        self.elf.write_bytes(b"simulated firmware")
        return {"profile_sha256": self.profile}

    def install(self):
        self.root.mkdir()
        (self.root / ".zew-managed").write_bytes(b"source-only-win-x64-v1:v4.5.0\n")
        reservation = str(uuid.uuid4())
        life.write_once(self.root / ".zew-root-owner.json",
                        {"schema": 1, "kind": "managed-root-reservation",
                         "release": self.release, "reservation": reservation})
        (self.root / "workspace").mkdir()
        (self.root / "workspace/module").write_bytes(b"source unchanged")
        (self.root / "cache").mkdir()
        self.build()
        return {"reservation": reservation, "profile_sha256": self.profile,
                "zephyr_commit": "b" * 40, "manifest_sha256": "c" * 64,
                "firmware_sha256": hashlib.sha256(self.elf.read_bytes()).hexdigest(),
                "firmware_built": True, "registration_verified": True}

    def verify(self, profile, phase, *, reject=False):
        self.assertEqual(profile, self.profile)
        self.assertEqual(self.elf.read_bytes() != b"simulated firmware", reject, phase)

    def exercise(self, rebuild=None, reinstall=None):
        return qualification.exercise(
            self.spec, self.evidence, self.row, verify=self.verify,
            rebuild=rebuild or (lambda profile: self.build()),
            reinstall=reinstall or self.install)

    def test_real_moves_repair_restore_reinstall_and_preserve_payloads(self):
        retained = self.exercise()
        self.assertEqual(self.row["phase"], "15-lifecycle-complete")
        for name in ("reference_protection", "profile_restore", "repair", "uninstall",
                     "installation_restore", "reinstallation", "external_application_preserved"):
            self.assertIs(self.row["lifecycle"][name], True)
        self.assertNotEqual(self.row["reservation"], self.original_owner)
        self.assertEqual(self.elf.read_bytes(), b"simulated firmware")
        self.assertEqual((self.other / "keep").read_bytes(), b"other release")
        self.assertEqual(len(retained), 2)
        for payload, digest, *identity in retained:
            inventory = (life.profile_inventory(payload, identity[0], expected=identity[1])
                         if identity else life.inventory(payload))
            self.assertEqual(life.fingerprint(inventory), digest)

    def test_wrong_reservation_stops_before_mutation(self):
        self.row["reservation"] = str(uuid.uuid4())
        before = life.inventory(self.root)
        with self.assertRaisesRegex(ValueError, "disposable installation"):
            self.exercise()
        self.assertEqual(life.inventory(self.root), before)
        self.assertFalse((self.evidence / "lifecycle").exists())

    def test_repair_cannot_change_source_or_cache(self):
        def rebuild(profile):
            self.build()
            (self.root / "workspace/module").write_bytes(b"changed")
            return {"profile_sha256": profile}
        with self.assertRaisesRegex(ValueError, "Repair changed source"):
            self.exercise(rebuild=rebuild)
        self.assertFalse(self.row["lifecycle"].get("repair", False))
        self.assertTrue(list(self.parent.glob(".zew-profile-recovery-*/profile")))

    def test_reinstall_must_reproduce_source_and_dependency_identity(self):
        def reinstall():
            fresh = self.install()
            fresh["profile_sha256"] = "d" * 64
            return fresh
        with self.assertRaisesRegex(ValueError, "Reinstallation did not reproduce"):
            self.exercise(reinstall=reinstall)
        self.assertFalse(self.row["lifecycle"].get("reinstallation", False))
        self.assertTrue(list(self.parent.glob(".zew-quarantine-*/installation")))


if __name__ == "__main__":
    unittest.main()
