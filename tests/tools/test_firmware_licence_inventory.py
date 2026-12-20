# SPDX-License-Identifier: Apache-2.0
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from scripts import firmware_licence_inventory as audit


class FirmwareLicenceInventoryTests(unittest.TestCase):
    def test_source_scope_and_missing_marker(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp).resolve()
            app = root / "app"
            app.mkdir()
            a = app / "a.c"
            a.write_text("/* SPDX-License-Identifier: Apache-2.0 */", encoding="utf-8")
            (app / "b.c").write_text("int b;", encoding="utf-8")
            outside = root / "outside.c"
            outside.touch()
            db = root / "compile_commands.json"
            db.write_text(json.dumps([{"file": str(p), "directory": str(app)}
                                     for p in (a, a, app / "b.c", outside, app / "missing.c")]), encoding="utf-8")
            report = audit.source_inventory(db, [("app", app)])
            self.assertEqual(report["compile_rows"], 5)
            self.assertEqual(report["unique_observed_sources"], 2)
            self.assertEqual(report["unresolved_rows"], 2)
            self.assertEqual(report["sources"][0]["observed_spdx_markers"], ["Apache-2.0"])
            self.assertEqual(report["sources"][1]["review"], "no-header-marker-observed")
            self.assertNotIn(str(root), str(report))

    def test_spdx_missing_and_observed_are_distinct(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.assertEqual(audit.spdx_summary(root, False)["status"], "incomplete-or-not-observed")
            for name in ("app.spdx", "zephyr.spdx", "build.spdx", "modules-deps.spdx"):
                (root / name).write_text("SPDXVersion: SPDX-2.3\nLicenseConcluded: NOASSERTION\n", encoding="utf-8")
            report = audit.spdx_summary(root, True)
            self.assertEqual(report["status"], "observed-upstream-spdx-2.3")
            self.assertEqual(report["documents"][0]["unknown_licence_rows"], 1)
            self.assertFalse(report["schema_validated"])
            self.assertEqual(audit.spdx_summary(root, False)["status"], "incomplete-or-not-observed")

    def test_digest_bound(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "fixture"
            path.write_bytes(b"abc")
            self.assertEqual(audit.digest(path), hashlib.sha256(b"abc").hexdigest())
            with self.assertRaises(ValueError):
                audit.digest(path, 2)
    def test_spdx_nonzero_exit_is_never_observed_and_tail_is_retained(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name in ("app.spdx", "zephyr.spdx", "build.spdx", "modules-deps.spdx"):
                (root / name).write_text("SPDXVersion: SPDX-2.3\n", encoding="utf-8")
            failed = audit.command_diagnostic(
                "nonzero-exit", 1, "x" * 5000 + "actual failure", "")
            self.assertTrue(failed["stdout_truncated"])
            self.assertTrue(failed["stdout"].endswith("actual failure"))
            self.assertEqual(audit.spdx_summary(root, failed)["status"],
                             "incomplete-or-not-observed")
            passed = audit.command_diagnostic("exit-0", 0, "", "")
            self.assertEqual(audit.spdx_summary(root, passed)["status"],
                             "observed-upstream-spdx-2.3")

    def test_spdx_preconditions_explain_missing_meta(self):
        with tempfile.TemporaryDirectory() as tmp:
            build = Path(tmp)
            (build / "zephyr").mkdir()
            (build / "zephyr/.config").write_text(
                "# CONFIG_BUILD_OUTPUT_META is not set\n", encoding="utf-8")
            (build / "CMakeCache.txt").write_text(
                "KERNEL_META_PATH:INTERNAL=" + str(build / "zephyr/zephyr.meta") + "\n",
                encoding="utf-8")
            reply = build / ".cmake/api/v1/reply"
            reply.mkdir(parents=True)
            (reply / "index-2026.json").write_text("{}", encoding="utf-8")
            self.assertEqual(audit.spdx_preconditions(build), {
                "config_build_output_meta": False,
                "kernel_meta_file_present": False,
                "codemodel_reply_index_present": True})
            (build / "zephyr/.config").write_text(
                "CONFIG_BUILD_OUTPUT_META=y\n", encoding="utf-8")
            (build / "zephyr/zephyr.meta").write_text("zephyr: {}\n", encoding="utf-8")
            self.assertTrue(all(audit.spdx_preconditions(build).values()))
