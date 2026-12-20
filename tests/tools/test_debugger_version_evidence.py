# SPDX-License-Identifier: Apache-2.0
"""Debugger version capture: parse only what the binary printed.

Sample outputs below are recorded shapes of real --version banners,
labelled as samples. They prove the parser, not any installed version.
"""
import importlib.util
import os
import stat
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location(
    "debugger_version_evidence", ROOT / "scripts/debugger_version_evidence.py")
evidence = importlib.util.module_from_spec(spec)
spec.loader.exec_module(evidence)


class ParseVersionTests(unittest.TestCase):
    def test_gdb_banner(self):
        lines = ["GNU gdb (GDB) 14.2",
                 "Copyright (C) 2024 Free Software Foundation, Inc."]
        self.assertEqual("14.2", evidence.parse_version("gdb", lines))

    def test_gdb_vendor_banner_keeps_full_version(self):
        lines = ["GNU gdb (Zephyr SDK 0.16.8) 12.1.0.20221205-git"]
        self.assertEqual("12.1.0.20221205-git",
                         evidence.parse_version("gdb", lines))

    def test_openocd_banner(self):
        lines = ["Open On-Chip Debugger 0.12.0+dev-00503-g5d29e34f8 (2024-05-01)"]
        self.assertEqual("0.12.0+dev-00503-g5d29e34f8",
                         evidence.parse_version("openocd", lines))

    def test_pyocd_bare_version(self):
        self.assertEqual("0.36.0", evidence.parse_version("pyocd", ["0.36.0"]))

    def test_jlink_banner(self):
        lines = ["SEGGER J-Link Commander V7.94e (Compiled Nov  1 2023)"]
        self.assertEqual("7.94e", evidence.parse_version("jlink", lines))

    def test_copyright_year_is_never_a_version(self):
        lines = ["Copyright (C) 2024 Free Software Foundation, Inc.",
                 "GNU GPL version 3 or later"]
        self.assertEqual("unknown", evidence.parse_version("gdb", lines))

    def test_unparseable_is_unknown_never_a_guess(self):
        for tool in ("gdb", "openocd", "pyocd", "jlink"):
            self.assertEqual("unknown",
                             evidence.parse_version(tool, ["hello 1.2.3"]))
        self.assertEqual("unknown", evidence.parse_version("gdb", []))
        self.assertEqual("unknown", evidence.parse_version("gdb", None))
        self.assertEqual("unknown", evidence.parse_version("other", ["1.0"]))


@unittest.skipIf(os.name == "nt", "fake POSIX executables")
class CollectTests(unittest.TestCase):
    def _fake_tool(self, path, banner, stream="stdout"):
        path.parent.mkdir(parents=True, exist_ok=True)
        redirect = "" if stream == "stdout" else " >&2"
        path.write_text(f"#!/bin/sh\necho '{banner}'{redirect}\n",
                        encoding="utf-8")
        path.chmod(path.stat().st_mode | stat.S_IXUSR)

    def test_collect_posix_layout(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._fake_tool(root / "sdk/gnu/arm-zephyr-eabi/bin/arm-zephyr-eabi-gdb",
                            "GNU gdb (GDB) 14.2")
            self._fake_tool(root / "hosttools/openocd/bin/openocd",
                            "Open On-Chip Debugger 0.12.0", stream="stderr")
            report = evidence.collect(root)
        gdb = report["tools"]["gdb"]["instances"]
        self.assertEqual(1, len(gdb))
        self.assertEqual("14.2", gdb[0]["version"]["parsed_version"])
        self.assertEqual("0.12.0",
                         report["tools"]["openocd"]["version"]["parsed_version"])
        self.assertEqual("not-observed-in-managed-environments",
                         report["tools"]["pyocd"]["status"])
        self.assertEqual(root.name, report["root"])

    def test_empty_root_observes_nothing(self):
        with tempfile.TemporaryDirectory() as tmp:
            report = evidence.collect(Path(tmp))
        self.assertEqual("not-observed", report["tools"]["gdb"]["status"])
        self.assertEqual("not-observed", report["tools"]["openocd"]["status"])

    def test_failed_version_command_records_unknown(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            path = root / "hosttools/openocd/bin/openocd"
            path.parent.mkdir(parents=True)
            path.write_text("#!/bin/sh\necho 'Open On-Chip Debugger 9.9'\nexit 3\n",
                            encoding="utf-8")
            path.chmod(path.stat().st_mode | stat.S_IXUSR)
            report = evidence.collect(root)
        version = report["tools"]["openocd"]["version"]
        self.assertEqual("version-command-failed", version["status"])
        self.assertEqual("unknown", version["parsed_version"])


if __name__ == "__main__":
    unittest.main()
