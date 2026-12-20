# SPDX-License-Identifier: Apache-2.0
"""Execution-boundary regressions using a synthetic Java protocol producer."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

from scripts import source_provenance
sys.modules.setdefault("source_provenance", source_provenance)
from scripts import code_assurance as audit


class AssuranceExecutionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        try:
            java = Path(audit.java_tool())
        except ValueError:
            raise unittest.SkipTest("JDK unavailable")
        javac = java.with_name("javac.exe" if os.name == "nt" else "javac")
        if not javac.is_file():
            raise unittest.SkipTest("javac unavailable")
        temp = tempfile.TemporaryDirectory(prefix="zew-assurance-exec-")
        cls.addClassCleanup(temp.cleanup)
        cls.root = Path(temp.name)
        cls.template = cls.root / "template"
        cls.template.mkdir()
        policy = [f"P\t{rule}\t{'REQUIRED' if rule in audit.REQUIRED else 'ADVISORY'}\ton"
                  for rule in sorted(audit.RULES)]
        output = "\n".join(policy + ["L\t40\t10\t3", "END", ""])
        source = cls.root / "CodeAssuranceMain.java"
        source.write_text('''package io.github.niwantha33.zew.core;
import java.nio.file.*;
public class CodeAssuranceMain {
    public static void main(String[] args) throws Exception {
        System.in.readAllBytes();
        String mode = System.getenv("ZEW_EXEC_FIXTURE");
        if ("fail".equals(mode)) { System.err.println("fixture failure"); System.exit(7); }
        if ("sleep".equals(mode)) Thread.sleep(10000);
        if ("change".equals(mode)) {
            Path directory = Path.of(CodeAssuranceMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Files.write(directory.resolve("io/github/niwantha33/zew/core/Marker.class"), new byte[]{2});
        }
        if ("malformed".equals(mode)) { System.out.print("incomplete"); return; }
        System.out.print(''' + json.dumps(output) + ''');
    }
}
''', encoding="utf-8")
        subprocess.run([str(javac), "-d", str(cls.template), str(source)],
                       check=True, capture_output=True, timeout=30)
        (cls.template / "io/github/niwantha33/zew/core/Marker.class").write_bytes(b"\x01")

    def setUp(self):
        temp = tempfile.TemporaryDirectory(dir=self.root)
        self.addCleanup(temp.cleanup)
        self.classes = Path(temp.name) / "classes"
        shutil.copytree(self.template, self.classes)

    def test_normal_run_reports_selected_class_identity(self):
        with patch.dict(os.environ, {"ZEW_EXEC_FIXTURE": "normal"}):
            parsed, tools = audit.run_engine(self.classes, "strict", b"", [])
        self.assertEqual(set(parsed[0]), audit.RULES)
        self.assertEqual(tools["core_classes_sha256"], audit.engine_identity(self.classes))
        self.assertTrue(tools["java"])

    def test_ambient_java_options_cannot_change_invocation(self):
        for variable in ("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"):
            with self.subTest(variable=variable), patch.dict(os.environ, {
                    variable: "-XX:DefinitelyNotARealOption", "ZEW_EXEC_FIXTURE": "normal"}):
                _, tools = audit.run_engine(self.classes, "strict", b"", [])
                self.assertNotIn(variable, tools["java"])
                self.assertEqual(os.environ[variable], "-XX:DefinitelyNotARealOption")

    def test_changed_classpath_rejected(self):
        with patch.dict(os.environ, {"ZEW_EXEC_FIXTURE": "change"}), self.assertRaises(ValueError):
            audit.run_engine(self.classes, "strict", b"", [])

    def test_nonzero_exit_and_malformed_output(self):
        with patch.dict(os.environ, {"ZEW_EXEC_FIXTURE": "fail"}), self.assertRaises(subprocess.CalledProcessError) as caught:
            audit.run_engine(self.classes, "strict", b"", [])
        self.assertEqual(caught.exception.returncode, 7)
        with patch.dict(os.environ, {"ZEW_EXEC_FIXTURE": "malformed"}), self.assertRaises(ValueError):
            audit.run_engine(self.classes, "strict", b"", [])

    def test_real_timeout_terminates_child(self):
        run = subprocess.run
        def shortened_timeout(*args, **kwargs):
            if "-Xmx512m" in args[0]:
                self.assertEqual(kwargs["timeout"], 120)
                kwargs["timeout"] = 0.5
            return run(*args, **kwargs)
        with patch.dict(os.environ, {"ZEW_EXEC_FIXTURE": "sleep"}), \
                patch.object(audit.subprocess, "run", side_effect=shortened_timeout), \
                self.assertRaises(subprocess.TimeoutExpired):
            audit.run_engine(self.classes, "strict", b"", [])

    def test_symlinked_package_rejected(self):
        # Keep the real compiled package in place: Windows can deny renaming
        # a directory containing recently accessed class files.
        real_package = self.classes / "io/github/niwantha33/zew/core"
        linked_classes = self.classes.parent / "linked-classes"
        package = linked_classes / "io/github/niwantha33/zew/core"
        package.parent.mkdir(parents=True)
        try:
            package.symlink_to(real_package, target_is_directory=True)
        except (OSError, NotImplementedError):
            self.skipTest("Directory symlinks unavailable")
        self.assertTrue(package.is_symlink())
        self.assertTrue((package / "CodeAssuranceMain.class").is_file())
        with self.assertRaisesRegex(ValueError, "Unsupported classpath package"):
            audit.engine_identity(linked_classes)


if __name__ == "__main__":
    unittest.main()
