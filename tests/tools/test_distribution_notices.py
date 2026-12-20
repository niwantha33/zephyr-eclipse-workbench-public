# SPDX-License-Identifier: Apache-2.0
"""Synthetic archive tests; never execute archived code."""
from pathlib import Path
import io
import tempfile
import unittest
import warnings
import zipfile

from scripts import verify_distribution_notices as notices


class DistributionNoticeTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="zew-notices-")
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        for scope in notices.MODULES:
            for name, path in notices.required_notices(self.root, scope).items():
                path.parent.mkdir(parents=True, exist_ok=True)
                # Exact different text for every scope; common root licence.
                path.write_bytes(("Reviewed " + path.relative_to(self.root).as_posix()
                                  + "\r\n").encode("utf-8"))

    def entries(self, scope, normalize_text=False):
        return [(name, notices.expected_bytes(path, normalize_text=normalize_text))
                for name, path in notices.required_notices(self.root, scope).items()]

    def verify(self, scope, entries, normalize_text=False):
        data = io.BytesIO()
        with warnings.catch_warnings():
            warnings.filterwarnings("ignore", message="Duplicate name:.*", category=UserWarning)
            with zipfile.ZipFile(data, "w") as archive:
                for name, value in entries:
                    archive.writestr(name, value)
        with zipfile.ZipFile(data) as archive:
            notices.verify_notices(archive, self.root, scope, normalize_text=normalize_text)

    def test_all_four_distribution_scopes(self):
        for scope in notices.MODULES:
            with self.subTest(scope=scope):
                self.verify(scope, self.entries(scope))

    def test_missing_or_duplicate_notices_rejected(self):
        for scope in notices.MODULES:
            for name, value in self.entries(scope):
                entries = self.entries(scope)
                for invalid in ([row for row in entries if row[0] != name],
                                entries + [(name, value)],
                                entries + [(name.lower(), value)],
                                entries + [(name + "/", b"")]):
                    with self.subTest(scope=scope, member=name), self.assertRaises(ValueError):
                        self.verify(scope, invalid)

    def test_same_length_tampering_and_wrong_scope_rejected(self):
        for scope in notices.MODULES:
            for name, value in self.entries(scope):
                entries = [(key, b"X" + value[1:] if key == name else data)
                           for key, data in self.entries(scope)]
                with self.subTest(scope=scope, member=name), self.assertRaisesRegex(
                        ValueError, "differs from reviewed source"):
                    self.verify(scope, entries)
        feature, core = list(notices.MODULES)[:2]
        with self.assertRaises(ValueError):
            self.verify(core, self.entries(feature))

    def test_empty_and_oversized_sources_rejected(self):
        path = notices.required_notices(self.root, "cli")[notices.NOTICE]
        for bad in (b"", b" " * 10, b"x" * (notices.MAX_NOTICE_BYTES + 1)):
            path.write_bytes(bad)
            with self.subTest(size=len(bad)), self.assertRaises(ValueError):
                notices.expected_bytes(path)
        path.unlink()
        with self.assertRaises(ValueError):
            notices.expected_bytes(path)

    def test_cli_normalizes_line_endings_only(self):
        self.verify("cli", self.entries("cli", normalize_text=True), normalize_text=True)
        with self.assertRaises(ValueError):
            self.verify("cli", self.entries("cli"), normalize_text=True)

    def test_wrong_member_size_rejected_before_read(self):
        entries = self.entries("cli")
        entries = [(name, b"x" * (notices.MAX_NOTICE_BYTES + 1)
                    if name == notices.NOTICE else value) for name, value in entries]
        with self.assertRaisesRegex(ValueError, "Incorrect notice size"):
            self.verify("cli", entries)


if __name__ == "__main__":
    unittest.main()
