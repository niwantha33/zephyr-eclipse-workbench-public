# SPDX-License-Identifier: Apache-2.0
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
from qualify_eco_local import qualify, digest


@unittest.skipUnless(shutil.which("git"), "Git unavailable")
class EcoLocalQualificationTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.source = self.root / "source"
        (self.source / "scripts").mkdir(parents=True)
        self.git("init", "-q")
        self.git("config", "user.name", "Fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.script = self.source / "scripts/test_core.py"

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.source), *args], text=True).strip()

    def commit(self, content):
        self.script.write_text(content, encoding="utf-8")
        self.git("add", "scripts/test_core.py")
        self.git("commit", "-qm", "fixture")
        return self.git("rev-parse", "HEAD")

    def test_clean_committed_suite_not_dirty_source(self):
        head = self.commit("print('fixture core success')\n")
        self.script.write_text("raise SystemExit(9)\n", encoding="utf-8")
        (self.source / "build-core-tests").mkdir()
        out = self.root / "receipt"
        report = qualify(self.source, out)
        self.assertEqual(report["commit"], head)
        self.assertEqual(report["status"], "CORE_PASS_ONLY")
        self.assertEqual(report["hardware"], "NOT_RUN")
        self.assertEqual(report["log_sha256"], digest(out / "regression.log"))
        self.assertEqual(json.loads((out / "receipt.json").read_text()), report)
        self.assertEqual(self.script.read_text(), "raise SystemExit(9)\n")
        with self.assertRaises(FileExistsError):
            qualify(self.source, out)

    def test_nonzero_suite_exit_never_passes(self):
        self.commit("raise SystemExit(7)\n")
        report = qualify(self.source, self.root / "failed")
        self.assertEqual(report["status"], "CORE_FAILED")
        self.assertEqual(report["core_exit_code"], 7)

    def test_mutated_tracked_source_invalidates_pass(self):
        self.commit("from pathlib import Path\nPath(__file__).write_text('changed')\n")
        report = qualify(self.source, self.root / "changed")
        self.assertEqual(report["core_suite"], "INVALIDATED")
        self.assertEqual(report["status"], "BLOCKED")

    def test_output_cannot_be_inside_source(self):
        self.commit("print('ok')\n")
        with self.assertRaises(ValueError):
            qualify(self.source, self.source / "receipt")
