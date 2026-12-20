# SPDX-License-Identifier: Apache-2.0
"""R-04 committed change declarations; synthetic fixtures, no real authorship claims."""
import json
from pathlib import Path
import subprocess
import tempfile
import unittest

from scripts import source_provenance as audit


class ChangeDeclarationTests(unittest.TestCase):
    BASE = "a" * 40

    @staticmethod
    def change(path="src/main.c", old="b" * 40, new="c" * 40, mode="100644"):
        return {"path": path, "change": "modified" if old and new else "added" if new else "removed",
                "base_object": old, "base_mode": "100644" if old else None,
                "head_object": new, "head_mode": mode if new else None}

    def report(self, changes, records=(), base=None):
        declarations = audit.parse_change_declarations({"change_declarations": list(records)})
        return audit.declaration_review({"base_commit": base or self.BASE, "changes": changes},
                                        declarations)

    def record(self, row, origin="ai-assisted", base=None):
        base = base or self.BASE
        return {"path": row["path"], "base_commit": base,
                "change_sha256": audit.change_identity(base, row), "origin": origin}

    def test_explicit_origins_and_missing(self):
        rows = [self.change(f"src/{name}.c") for name in audit.DECLARATION_ORIGINS]
        records = [self.record(row, origin) for row, origin in zip(rows, audit.DECLARATION_ORIGINS)]
        result = self.report(rows + [self.change("src/missing.h")], records)
        self.assertEqual(result["counts"], {"declaration-recorded": 3, "declared-unknown": 1,
                                             "missing-declaration": 1})
        self.assertEqual([r["declared_origin"] for r in result["changes"]],
                         list(audit.DECLARATION_ORIGINS) + ["unknown"])
        self.assertFalse(result["authorship_verified"])
        self.assertTrue(all(not r["authorship_verified"] for r in result["changes"]))

    def test_exact_change_binding(self):
        row = self.change()
        record = self.record(row)
        for changed in (dict(row, head_object="d" * 40), dict(row, base_object="e" * 40),
                        dict(row, head_mode="100755")):
            with self.subTest(changed=changed):
                self.assertEqual(self.report([changed], [record])["counts"], {"stale-declaration": 1})
        self.assertEqual(self.report([row], [record], base="f" * 40)["counts"],
                         {"stale-declaration": 1})
        self.assertEqual(self.report([dict(row, path="src/renamed.c")], [record])["counts"],
                         {"missing-declaration": 1})

    def test_mode_scope_removal_and_unsupported(self):
        rows = [self.change("a.CPP", old=None), self.change("b.h", new=None),
                self.change("c.c", mode="120000"), self.change("d.md"),
                self.change("e.c\n"), self.change("f.c", mode="100755")]
        # A newline in a path is supported by Git but not declarable in this schema.
        rows[4]["path"] = "e\n.c"
        result = self.report(rows, [self.record(rows[0]), self.record(rows[1]), self.record(rows[5])])
        self.assertEqual(result["change_count"], 5)
        self.assertEqual(result["out_of_scope_changes"], 1)
        self.assertEqual(result["counts"], {"declaration-recorded": 3, "unsupported-change": 2})

    def test_bad_metadata_rejected(self):
        record = self.record(self.change())
        for bad in (None, {}, dict(record, path="../a.c"), dict(record, path="/a.c"),
                    dict(record, path="a.md"), dict(record, base_commit="HEAD"),
                    dict(record, change_sha256="b" * 40), dict(record, origin="verified-human"),
                    dict(record, origin=["human"]), dict(record, prompt="private"),
                    dict(record, path="a\n.c")):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                audit.parse_change_declarations({"change_declarations": [bad]})
        for records in ([record, record], None, {}, [record] * 10001):
            with self.assertRaises(ValueError):
                audit.parse_change_declarations({"change_declarations": records})
        with self.assertRaises(ValueError):
            json.loads('{"origin":"human","origin":"ai-generated"}',
                       object_pairs_hook=audit.unique_json_object)

    def test_real_git_round_trip_and_staleness(self):
        with tempfile.TemporaryDirectory(prefix="zew-r04-") as tmp:
            root = Path(tmp)

            def git(*args):
                return subprocess.run(["git", "-C", str(root), *args], check=True,
                                      capture_output=True, text=True, timeout=20).stdout.strip()

            git("init", "-q")
            git("config", "user.name", "Synthetic fixture")
            git("config", "user.email", "fixture@example.invalid")
            git("config", "commit.gpgsign", "false")
            ledger = root / audit.LEDGER
            ledger.parent.mkdir(parents=True)
            data = {"schema": 1, "records": []}
            ledger.write_text(json.dumps(data), encoding="utf-8")
            source = root / "app.c"
            source.write_text("int original;\n", encoding="utf-8")
            git("add", ".")
            git("commit", "-qm", "base")
            base = git("rev-parse", "HEAD")
            source.write_text("int modified;\n", encoding="utf-8")
            git("add", "app.c")
            git("commit", "-qm", "change")
            self.assertEqual(audit.scan(root)["r04_change_review"]["state"], "base-required")
            first = audit.scan(root, base)
            row = first["r04_change_review"]["changes"][0]
            self.assertEqual(row["state"], "missing-declaration")
            data["change_declarations"] = [{"path": row["path"], "base_commit": base,
                                            "change_sha256": row["change_sha256"],
                                            "origin": "ai-assisted"}]
            ledger.write_text(json.dumps(data), encoding="utf-8")
            git("add", audit.LEDGER)
            git("commit", "-qm", "declaration")
            result = audit.scan(root, base)["r04_change_review"]
            self.assertEqual(result["counts"], {"declaration-recorded": 1})
            self.assertEqual(result["out_of_scope_changes"], 1)
            self.assertEqual(result["changes"][0]["change_sha256"], row["change_sha256"])
            source.write_text("int dirty;\n", encoding="utf-8")
            self.assertEqual(audit.scan(root, base)["r04_change_review"], result)
            git("add", "app.c")
            git("commit", "-qm", "changed again")
            self.assertEqual(audit.scan(root, base)["r04_change_review"]["counts"],
                             {"stale-declaration": 1})


if __name__ == "__main__":
    unittest.main()
