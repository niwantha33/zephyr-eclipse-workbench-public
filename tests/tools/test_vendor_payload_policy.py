# SPDX-License-Identifier: Apache-2.0
import copy
import io
import json
from pathlib import Path
import unittest
import zipfile

from scripts import vendor_payload_policy as policy

ROOT = Path(__file__).resolve().parents[2]


class VendorPayloadPolicyTests(unittest.TestCase):
    def test_current_catalogue_and_review_register(self):
        catalog = json.loads((ROOT / "plugins/io.github.niwantha33.zew.core/src/svd-download-catalog.json").read_text(encoding="utf-8"))
        register = json.loads((ROOT / "docs/vendor-download-review.json").read_text(encoding="utf-8"))
        policy.validate_catalog(catalog, register)
        changed = copy.deepcopy(catalog)
        changed[0]["sha256"] = "a" * 64
        changed_register = copy.deepcopy(register)
        changed_register["records"][0]["catalog"] = changed[0]
        with self.assertRaisesRegex(ValueError, "pack must remain disabled"):
            policy.validate_catalog(changed, changed_register)
        changed = copy.deepcopy(catalog)
        changed[1]["sha256"] = "a" * 64
        with self.assertRaisesRegex(ValueError, "differs"):
            policy.validate_catalog(changed, register)

    def test_excluded_members_and_disguised_binaries(self):
        for name, data in [("device.svd", b"xml"), ("TOOLS/TEST.DLL", b"x"),
                           ("lib/test.so.2", b"x"), ("bundle.jar", b"x"),
                           ("test/renamed.dat", b"\x7fELFmore"),
                           ("data.txt", b"PK\x03\x04more"),
                           ("vendor-svd/fixture.txt", b"x"),
                           ("setup.MSI", b"x"), ("driver.cab", b"x"),
                           ("tool.msixbundle", b"x"), ("sdk.rpm", b"x"),
                           ("lib.sys", b"x"), ("renamed.dat", b"MSCFmore"),
                           ("renamed.dat", b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1"),
                           ("renamed.dat", b"\xfd7zXZ\x00"),
                           ("tools/JLinkGDBServerCL", b"x")]:
            with self.subTest(name=name):
                stream = io.BytesIO()
                with zipfile.ZipFile(stream, "w") as archive:
                    archive.writestr(name, data)
                with zipfile.ZipFile(stream) as archive, self.assertRaises(ValueError):
                    policy.reject_payload(archive, "fixture")

    def test_original_metadata_and_class_allowed(self):
        stream = io.BytesIO()
        with zipfile.ZipFile(stream, "w") as archive:
            archive.writestr("LICENSE", "original terms")
            archive.writestr("svd-download-catalog.json", "[]")
            archive.writestr("example.class", b"\xca\xfe\xba\xbe")
        with zipfile.ZipFile(stream) as archive:
            policy.reject_payload(archive, "fixture")
