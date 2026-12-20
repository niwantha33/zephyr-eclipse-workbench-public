# SPDX-License-Identifier: Apache-2.0
import base64
import hashlib
import io
import unittest
import zipfile
from scripts import python_archive_notice_inventory as audit


class PythonArchiveNoticeInventoryTests(unittest.TestCase):
    def fixture(self, members):
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as z:
            for name, data in members:
                z.writestr(name, data)
        raw = buf.getvalue()
        row = {"name": "demo", "version": "1.0", "file": "demo.whl",
               "size": len(raw), "sha256": hashlib.sha256(raw).hexdigest(),
               "license": "MIT"}
        return row, raw

    def test_exact_notice_bytes_and_metadata(self):
        notice = b"example notice\n"
        row, raw = self.fixture([("demo-1.0.dist-info/licenses/LICENSE", notice),
                                 ("demo-1.0.dist-info/METADATA", b"Name: demo\nVersion: 1.0\nLicense-Expression: MIT\n\n")])
        report = audit.inspect(row, raw)
        self.assertEqual(base64.b64decode(report["notices"][0]["content_base64"]), notice)
        self.assertEqual(report["metadata"][0]["license_expression"], "MIT")
        self.assertEqual(report["review"], "notice-material-observed")
        row["sha256"] = "0" * 64
        with self.assertRaises(ValueError):
            audit.inspect(row, raw)

    def test_missing_notices_are_not_a_licence_conclusion(self):
        row, raw = self.fixture([("demo.py", b"pass\n")])
        self.assertEqual(audit.inspect(row, raw)["review"], "no-notice-file-observed")

    def test_path_escape_rejected(self):
        row, raw = self.fixture([("../LICENSE", b"notice")])
        with self.assertRaises(ValueError):
            audit.inspect(row, raw)
