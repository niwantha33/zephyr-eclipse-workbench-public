# SPDX-License-Identifier: Apache-2.0
"""Committed-source collection and finding-location regression fixtures."""
import hashlib
from pathlib import Path
import sys
import tempfile
import unittest

from scripts import source_provenance as provenance
sys.modules.setdefault("source_provenance", provenance)
from scripts import code_assurance as audit


class AssuranceSourceBoundaryTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="zew-source-boundary-")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.git("init", "-q")
        self.git("config", "user.name", "Synthetic fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.git("config", "commit.gpgsign", "false")
        self.git("config", "core.autocrlf", "false")

    def git(self, *args):
        return provenance.git(self.root, *args)

    def commit(self, sources):
        for path, data in sources.items():
            (self.root / path).write_bytes(data)
        self.git("add", ".")
        self.git("commit", "-qm", "synthetic sources")
        rows = provenance.parse_tree(self.git("ls-tree", "-r", "-l", "-z", "HEAD"))
        for row in rows:
            row["sha256"] = hashlib.sha256(self.git("cat-file", "blob", row["object"])).hexdigest()
        return {"entries": rows}

    def test_committed_bytes_and_utf16_line_budget(self):
        astral = "\U0001f600"
        valid = (astral * (audit.MAX_LINE // 2)).encode("utf-8")
        invalid = (astral * (audit.MAX_LINE // 2 + 1)).encode("utf-8")
        inventory = self.commit({"valid.c": valid, "wide.cpp": invalid,
                                 "normal.c": b"int x;\r\nint y;\n"})
        (self.root / "normal.c").write_bytes(b"dirty workspace")
        (self.root / "untracked.c").write_bytes(b"int z;")
        _, files, rows, removed, scope = audit.collect_sources(self.root, inventory, None)
        self.assertEqual(dict(files), {"normal.c": b"int x;\r\nint y;\n", "valid.c": valid})
        self.assertEqual({row["path"]: row["state"] for row in rows},
                         {"normal.c": "pending", "valid.c": "pending", "wide.cpp": "unassessed"})
        self.assertEqual(removed, [])
        self.assertEqual(scope, "tracked-c-cpp-without-base")

    def test_unsupported_line_separators_and_control_bytes(self):
        bad = (b"\x1c", b"\x0b", b"\x0c", b"\x7f", b"\xc2\x85",
               b"\xe2\x80\xa8", b"\xe2\x80\xa9", b"\0", b"\xff")
        sources = {f"bad{i}.c": b"int x;" + sep + b"int y;" for i, sep in enumerate(bad)}
        sources["valid.c"] = b"int x;\t\r\nint y;\rint z;\n"
        inventory = self.commit(sources)
        _, files, rows, _, _ = audit.collect_sources(self.root, inventory, None)
        self.assertEqual(files, [("valid.c", sources["valid.c"])])
        self.assertEqual(sum(row["state"] == "unassessed" for row in rows), len(bad))

    def test_exact_line_counts(self):
        for data, count in ((b"", 1), (b"int x;", 1), (b"a\n", 2),
                            (b"a\r\nb\rc\n", 4), (b"\r\n\r\n", 3)):
            with self.subTest(data=data):
                self.assertEqual(audit.source_line_count(data), count)

    def test_finding_location_bound_to_input(self):
        files = [("a.c", b"a\r\nb\n"), ("b.cpp", b"void f() {}")]
        audit.validate_finding_locations(files, [{"index": 0, "line": 3}, {"index": 1, "line": 1}])
        for finding in ({"index": 0, "line": 4}, {"index": 1, "line": 2},
                        {"index": -1, "line": 1}, {"index": 2, "line": 1},
                        {"index": 0, "line": 0}, {"index": True, "line": 1},
                        {"index": 0, "line": True}):
            with self.subTest(finding=finding), self.assertRaises(ValueError):
                audit.validate_finding_locations(files, [finding])

    def test_hash_mismatch_never_uses_working_tree(self):
        inventory = self.commit({"a.c": b"int x;\n"})
        row = inventory["entries"][0]
        row["sha256"] = hashlib.sha256(b"int y;\n").hexdigest()
        (self.root / "a.c").write_bytes(b"int y;\n")
        _, files, rows, _, _ = audit.collect_sources(self.root, inventory, None)
        self.assertEqual(files, [])
        self.assertEqual(rows[0]["state"], "unassessed")


if __name__ == "__main__":
    unittest.main()
