# SPDX-License-Identifier: Apache-2.0
"""Offline safety tests for optional parallel release source provisioning."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import subprocess
import shutil
import sys
import tempfile
import unittest
from unittest.mock import patch

TOOLS = Path(__file__).resolve().parents[2] / "plugins" / "io.github.niwantha33.zew.ui" / "tools"
spec = importlib.util.spec_from_file_location("release_sources", TOOLS / "release_sources.py")
sys.path.insert(0, str(TOOLS))
sources = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sources)

ZEPHYR_44 = "a" * 40
ZEPHYR_45 = "b" * 40
MODULE_44 = "c" * 40
MODULE_45 = "d" * 40


class ReleaseSourceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.parent = Path(self.temp.name).resolve()
        self.current = self.parent / "installed-4.4" / "workspace"
        self.current.mkdir(parents=True)
        self.target = self.parent / "zephyr-4.5-sources"
        self.python = self.parent / "python.exe"
        self.git = self.parent / "git.exe"
        self.python.write_bytes(b"python")
        self.git.write_bytes(b"git")
        self.manifest = "manifest:\n  projects: []\n"
        self.module = {"name": "cmsis", "path": "modules/hal/cmsis",
                       "commit": MODULE_45, "installed_at_snapshot": True, "url": ""}
        self.record = {
            "release": "v4.5.0",
            "zephyr_commit": ZEPHYR_45,
            "modules": [self.module],
            "module_count": 1,
            "west_manifest_sha256": hashlib.sha256(self.manifest.encode()).hexdigest(),
            "schema": 1,
            "kind": "zephyr-source-only",
            "status": "SOURCE_VERIFIED_ONLY",
            "sdk_installed": False,
            "recommended_sdk_version": "1.0.1",
            "firmware_built": False
        }

    def test_fresh_source_setup_is_version_bound_and_not_build_ready(self):
        root = self.parent / "fresh"; root.mkdir()
        marker = root / ".zew-managed"
        marker.write_text("source-only-win-x64-v1:v4.5.0\n")
        python = root / "python.exe"; python.write_bytes(b"fixture")
        git = root / "git.exe"; git.write_bytes(b"fixture")
        with patch.object(sources, "run"), patch.object(
                sources, "capture_sources", return_value=(self.manifest, self.record)):
            result = sources.prepare_fresh(root, "v4.5.0", python, git)
        self.assertFalse(result["build_ready"])
        self.assertTrue((root / "workspace/.zew-source-ready").is_file())
        self.assertFalse((root / ".zew-ready").exists())
        self.assertFalse((root / "environment.properties").exists())
        with self.assertRaises(sources.VersionError):
            sources.prepare_fresh(root, "v4.3.0", python, git)
        with patch.object(sources, "verify_candidate", return_value=self.record) as verify:
            self.assertEqual(self.record, sources.prepare_fresh(root, "v4.5.0", python, git))
            verify.assert_called_once()

    def test_managed_source_environment_excludes_original_workspace_configuration(self):
        root = self.current.parent
        (root / ".zew-managed").write_text("fixture")
        python = root / "python.exe"; python.write_bytes(b"fixture")
        git = root / "git.exe"; git.write_bytes(b"fixture")
        host = {"Path": "foreign-tools", "PYTHONPATH": "foreign-python",
                "GIT_DIR": str(self.current), "Git_Config_Count": "1",
                "WEST_CONFIG_LOCAL": str(self.current / ".west/config"),
                "ZEPHYR_BASE": str(self.current / "zephyr"), "TEMP": "keep"}
        if os.name == "nt":
            host["SystemRoot"] = os.environ["SystemRoot"]
        env = sources.source_environment(root, self.target, python, git, network=True, host=host)
        self.assertEqual(str(git.parent.resolve()), env["PATH"].split(os.pathsep)[0])
        for key in ("Path", "PYTHONPATH", "GIT_DIR", "Git_Config_Count", "ZEPHYR_BASE"):
            self.assertNotIn(key, env)
        self.assertEqual(str(self.target / ".west/config"), env["WEST_CONFIG_LOCAL"])
        self.assertEqual("https:file", env["GIT_ALLOW_PROTOCOL"])
        self.assertEqual("keep", env["TEMP"])
        self.assertEqual("foreign-tools", host["Path"])
        offline = sources.source_environment(root, self.target, python, git, host=host)
        self.assertEqual("file", offline["GIT_ALLOW_PROTOCOL"])
        self.assertEqual("1", offline["GIT_NO_LAZY_FETCH"])

    @unittest.skipUnless(shutil.which("git"), "Git is needed for a real local checkout fixture")
    def test_new_checkout_policy_overrides_host_crlf_without_hiding_real_edits(self):
        repo = self.parent / "upstream"
        clone = self.parent / "clone"
        git = shutil.which("git")
        env = {key: value for key, value in os.environ.items() if not key.upper().startswith("GIT_")}
        env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull)
        def invoke(*args, environment=env):
            return subprocess.run([git, *map(str, args)], check=True, env=environment,
                                  capture_output=True, text=True).stdout.strip()
        invoke("init", repo)
        invoke("-C", repo, "config", "user.name", "Fixture")
        invoke("-C", repo, "config", "user.email", "fixture@example.invalid")
        invoke("-C", repo, "config", "core.autocrlf", "false")
        (repo / ".gitignore").write_bytes(b"ignored/\n")
        invoke("-C", repo, "add", ".gitignore")
        invoke("-C", repo, "commit", "-m", "fixture")
        foreign = self.parent / "gitconfig"
        foreign.write_text("[core]\n    autocrlf = true\n", encoding="utf-8")
        checkout_env = dict(env, GIT_CONFIG_GLOBAL=str(foreign), **sources.checkout_policy(True, True))
        invoke("clone", repo, clone, environment=checkout_env)
        self.assertEqual(b"ignored/\n", (clone / ".gitignore").read_bytes())
        self.assertEqual("", invoke("-C", clone, "status", "--porcelain"))
        (clone / ".gitignore").write_bytes(b"real edit\n")
        self.assertIn("M .gitignore", invoke("-C", clone, "status", "--porcelain"))
        self.assertEqual({}, sources.checkout_policy(False, True))
        self.assertEqual({}, sources.checkout_policy(True, False))

    def test_foreign_managed_tool_is_rejected_before_staging(self):
        root = self.current.parent
        (root / ".zew-managed").write_text("fixture")
        with patch.object(sources, "run") as run:
            with self.assertRaisesRegex(sources.VersionError, "outside"):
                sources.install("v4.5.0", self.target, self.current, self.python,
                                self.git, True, root, tool_root=root)
            run.assert_not_called()
        self.assertFalse(self.target.exists())
        self.assertEqual([], list(self.parent.glob(".zew-source-stage-*")))

    def test_managed_install_uses_candidate_config_for_all_network_commands(self):
        root = self.current.parent
        (root / ".zew-managed").write_text("fixture")
        python = root / "python.exe"; python.write_bytes(b"fixture")
        git = root / "git.exe"; git.write_bytes(b"fixture")
        with patch.object(sources, "run") as run, patch.object(
                sources, "capture_sources", return_value=(self.manifest, self.record)) as capture:
            sources.install("v4.5.0", self.target, self.current, python, git, True,
                            root, tool_root=root)
        self.assertEqual(4, run.call_count)
        self.assertEqual([python, "-m", "west", "config", "--local",
                          "manifest.project-filter", "--", "+.*"], run.call_args_list[1].args[0])
        self.assertEqual([python, "-m", "west", "update"], run.call_args_list[2].args[0])
        self.assertEqual([python, "-m", "west", "config", "--local", "-d",
                          "manifest.project-filter"], run.call_args_list[3].args[0])
        for call in run.call_args_list:
            stage = Path(call.args[1])
            self.assertTrue(stage.name.startswith(".zew-source-stage-"))
            self.assertEqual(str(stage / ".west/config"), call.kwargs["env"]["WEST_CONFIG_LOCAL"])
            self.assertEqual("https:file", call.kwargs["env"]["GIT_ALLOW_PROTOCOL"])
        self.assertEqual(root, capture.call_args.kwargs["tool_root"])
        self.assertTrue(self.current.is_dir())

    def test_base_dependency_evaluation_is_read_only_and_fail_closed(self):
        report = sources.evaluate_base_requirements(
            'west>=1.0\nrequests>=2.33\npackaging\nmissing\n'
            'pytest; python_version < "2"\n-r other.txt\n'
            'direct @ https://example.invalid/a.whl\nthing[extra]\n',
            {'west': ['1.5.0'], 'requests': ['2.32.0'], 'packaging': ['25.0']},
            {'west': '1.5.0', 'requests': '2.32.0', 'packaging': '24.0'})
        self.assertEqual('base-requirements-unresolved', report['status'])
        self.assertEqual(['matches-reviewed-version', 'version-mismatch',
                          'unreviewed-installed-version', 'missing', 'not-applicable',
                          'unsupported-requirement', 'unsupported-requirement',
                          'unsupported-requirement'], [r['status'] for r in report['requirements']])
        self.assertFalse(report['dependency_compatibility_qualified'])
        self.assertFalse(report['firmware_built'])

    def test_base_dependency_evaluation_matches_versions_but_not_build_qualification(self):
        result = sources.evaluate_base_requirements('West>=1.0\n', {'west': ['1.5.0']}, {'west': '1.5.0'})
        self.assertEqual('base-versions-match', result['status'])
        self.assertFalse(result['dependency_compatibility_qualified'])
        result = sources.evaluate_base_requirements('west\n', {'west': ['1.5.0', '1.4.0']}, {'west': '1.5.0'})
        self.assertEqual('ambiguous', result['requirements'][0]['status'])

    @unittest.skipUnless(shutil.which("git"), "Git required for committed metadata fixture")
    def test_release_profile_signature_uses_each_exact_commit_and_requirements_graph(self):
        repo = self.parent / "metadata"
        repo.mkdir()
        git = shutil.which("git")
        env = dict(os.environ, GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull)
        def invoke(*args):
            return subprocess.run([git, "-C", str(repo), *args], check=True, env=env,
                                  capture_output=True, text=True).stdout.strip()
        invoke("init")
        invoke("config", "user.name", "Fixture")
        invoke("config", "user.email", "fixture@example.invalid")
        invoke("config", "core.autocrlf", "false")
        data = {"SDK_VERSION": "0.16.8\n", "cmake/modules/python.cmake": "set(PYTHON_MINIMUM_REQUIRED 3.10)\n",
                "CMakeLists.txt": "cmake_minimum_required(VERSION 3.20)\n",
                "scripts/requirements-base.txt": "west>=1.2\n-r common.txt\n-c constraints.txt\n",
                "scripts/common.txt": "PyYAML>=6\n",
                "scripts/constraints.txt": "PyYAML<7\n"}
        for name, content in data.items():
            path = repo / name; path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(content.encode("utf-8"))
        invoke("add", "."); invoke("commit", "-m", "old")
        old = invoke("rev-parse", "HEAD")
        one = sources.release_profile_metadata(repo, old, git, env)
        self.assertEqual("requirements-identified", one["status"])
        self.assertEqual("0.16.8", one["sdk_recommended"])
        self.assertEqual("3.10", one["python_minimum"])
        self.assertEqual("3.20", one["cmake_minimum"])
        self.assertEqual(["requirement", "requirement", "constraint"], [r["kind"] for r in one["requirements"]])
        self.assertFalse(one["build_ready"])
        self.assertEqual(one, sources.release_profile_metadata(repo, old, git, env))
        compatible = sources.evaluate_profile_requirements(one, {"west": ["1.3"], "pyyaml": ["6.0"]},
                                                            {"west": "1.3", "pyyaml": "6.0"})
        self.assertEqual("base-versions-match", compatible["status"])
        self.assertFalse(compatible["dependency_compatibility_qualified"])
        mismatch = sources.evaluate_profile_requirements(one, {"west": ["1.3"], "pyyaml": ["7.0"]},
                                                          {"west": "1.3", "pyyaml": "7.0"})
        self.assertEqual("base-requirements-unresolved", mismatch["status"])
        self.assertEqual("version-mismatch", mismatch["requirements"][-1]["status"])
        (repo / "SDK_VERSION").write_bytes(b"1.0.1\n")
        with self.assertRaisesRegex(sources.VersionError, "differs from source commit"):
            sources.release_profile_metadata(repo, old, git, env)
        (repo / "scripts/requirements-base.txt").unlink()
        (repo / "scripts/requirements.txt").write_bytes(b"west>=1.5\n--extra-index-url https://invalid.example/\n")
        invoke("add", "."); invoke("commit", "-m", "new")
        two = sources.release_profile_metadata(repo, invoke("rev-parse", "HEAD"), git, env)
        self.assertEqual("1.0.1", two["sdk_recommended"])
        self.assertEqual("scripts/requirements.txt", two["requirements_entry"])
        self.assertEqual("requirements-unresolved", two["status"])
        self.assertFalse(two["artifact_lock_reviewed"])
        self.assertNotEqual(one["requirements_signature"], two["requirements_signature"])
        (repo / "scripts/requirements.txt").write_bytes(b"-r requirements.txt\n")
        invoke("add", "."); invoke("commit", "-m", "cycle")
        with self.assertRaisesRegex(sources.VersionError, "Cyclic"):
            sources.release_profile_metadata(repo, invoke("rev-parse", "HEAD"), git, env)

    def test_sdk_recommendation_is_read_from_exact_checkout(self):
        zephyr = self.parent / "zephyr"
        zephyr.mkdir()
        (zephyr / "SDK_VERSION").write_bytes(b"1.0.1\n")
        self.assertEqual("1.0.1", sources.sdk_recommendation(zephyr))
        (zephyr / "SDK_VERSION").write_bytes(b"not-a-version")
        with self.assertRaisesRegex(sources.VersionError, "Invalid SDK_VERSION"):
            sources.sdk_recommendation(zephyr)
        (zephyr / "SDK_VERSION").unlink()
        self.assertIsNone(sources.sdk_recommendation(zephyr))

    def test_only_explicit_stable_release_is_accepted(self):
        self.assertEqual("4.5.0", sources.check_release("v4.5.0"))
        for bad in ("main", "4.5.0", "v4.5.0-rc1", "v4.5", "v4.5.0;rm -rf /", "v4.5.0\nx"):
            with self.subTest(value=bad), self.assertRaises(sources.VersionError):
                sources.check_release(bad)

    def test_refuse_old_workspace_and_descendants_and_parents(self):
        for candidate in (self.current, self.current / "candidate", self.current.parent):
            with self.subTest(candidate=candidate), self.assertRaises(sources.VersionError):
                sources.check_destination(candidate, self.current)

    def test_reject_candidate_inside_entire_original_setup(self):
        setup = self.current.parent
        sibling_of_workspace = setup / "zephyr-src-v4.5.0"
        with self.assertRaisesRegex(sources.VersionError, "managed setup folder"):
            sources.check_destination(sibling_of_workspace, self.current, setup)
        with self.assertRaisesRegex(sources.VersionError, "managed setup folder"):
            sources.check_destination(self.parent, self.current, setup)

    def test_reject_existing_destination_without_mutations(self):
        self.target.mkdir()
        (self.target / "data.txt").write_text("original")
        with self.assertRaisesRegex(sources.VersionError, "already exists"):
            sources.check_destination(self.target, self.current)
        self.assertEqual("original", (self.target / "data.txt").read_text())

    def test_symlink_to_existing_workspace_not_accepted(self):
        link = self.parent / "alias"
        try:
            link.symlink_to(self.current, target_is_directory=True)
        except (OSError, NotImplementedError):
            self.skipTest("Symlinks unavailable on this host")
        with self.assertRaises(sources.VersionError):
            sources.check_destination(link / "new", self.current)

    def test_plan_cli_does_not_write_or_fetch(self):
        command = [sys.executable, "-I", "-X", "utf8", str(TOOLS / "release_sources.py"), "plan",
                   "--release", "v4.5.0",
                   "--destination", str(self.target),
                   "--original-workspace", str(self.current),
                   "--original-setup", str(self.current.parent)]
        result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8", timeout=20)
        self.assertEqual(0, result.returncode, result.stderr)
        body = json.loads(result.stdout)
        self.assertEqual("plan-only", body["status"])
        self.assertTrue(body["source_only"])
        self.assertFalse(self.target.exists())

    def test_install_requires_explicit_permission_before_creating_stage(self):
        with self.assertRaisesRegex(sources.VersionError, "allow-network"):
            sources.install("v4.5.0", self.target, self.current, self.python, self.git, False)
        self.assertFalse(self.target.exists())
        self.assertEqual([], list(self.parent.glob(".zew-source-stage-*")))

    def test_installs_sibling_sources_without_claiming_build_ready(self):
        executed = []
        def fake_run(argv, cwd, seconds=1800, capture=False, *, env=None):
            executed.append(list(map(str, argv)))
            return ""
        with patch.object(sources, "run", side_effect=fake_run), patch.object(
                sources, "capture_sources", return_value=(self.manifest, self.record)):
            result = sources.install("v4.5.0", self.target, self.current,
                                     self.python, self.git, True)
        self.assertEqual("source-prepared", result["status"])
        self.assertFalse(result["build_ready"])
        self.assertTrue((self.target / ".zew-source-ready").is_file())
        self.assertFalse((self.target / ".zew-ready").exists())
        self.assertEqual(self.manifest, (self.target / sources.SOURCE_FROZEN).read_text())
        self.assertEqual(ZEPHYR_45, json.loads((self.target / sources.SOURCE_LOCK).read_text())["zephyr_commit"])
        self.assertTrue((self.current / ".").is_dir())
        self.assertIn("init", executed[0])
        self.assertIn("--mr", executed[0])
        self.assertEqual([str(self.python), "-m", "west", "config", "--local",
                          "manifest.project-filter", "--", "+.*"], executed[1])
        self.assertIn("update", executed[2])
        self.assertEqual([str(self.python), "-m", "west", "config", "--local", "-d",
                          "manifest.project-filter"], executed[3])

    def test_update_or_filter_cleanup_failure_never_freezes_or_publishes(self):
        for fail_call in (2, 3):
            with self.subTest(fail_call=fail_call), patch.object(sources, "run",
                    side_effect=[""] * fail_call + [sources.VersionError("command failed")]) as run, \
                    patch.object(sources, "capture_sources") as capture:
                with self.assertRaisesRegex(sources.VersionError, "command failed"):
                    sources.install("v4.5.0", self.target, self.current,
                                    self.python, self.git, True)
                self.assertEqual(fail_call + 1, run.call_count)
                capture.assert_not_called()
                self.assertFalse(self.target.exists())
        self.assertEqual(2, len(list(self.parent.glob(".zew-source-stage-*"))))
        self.assertTrue(self.current.is_dir())

    def test_full_source_freeze_does_not_fall_back_to_partial_manifest(self):
        with patch.object(sources, "get_manifest", side_effect=sources.VersionError(
                "cannot freeze; project tflite-micro is uncloned")) as manifest:
            with self.assertRaisesRegex(sources.VersionError, "tflite-micro is uncloned"):
                sources.capture_sources(self.target, self.python, self.git, "v4.5.0")
        manifest.assert_called_once_with(self.target, self.python, self.git,
                                         preferred_origin="west-freeze", env=None)

    def test_failed_full_freeze_preserves_stage_and_original(self):
        with patch.object(sources, "run"), patch.object(sources, "capture_sources",
                side_effect=sources.VersionError("uncloned project")):
            with self.assertRaisesRegex(sources.VersionError, "uncloned project"):
                sources.install("v4.5.0", self.target, self.current, self.python, self.git, True)
        self.assertFalse(self.target.exists())
        stages = list(self.parent.glob(".zew-source-stage-*"))
        self.assertEqual(1, len(stages))
        self.assertFalse((stages[0] / sources.SOURCE_READY).exists())
        self.assertTrue(self.current.is_dir())

    def test_complete_retained_stage_without_network_or_new_clone(self):
        root = self.parent / "fresh"; root.mkdir()
        (root / ".zew-managed").write_text("source-only-win-x64-v1:v4.5.0\n")
        python = root / "python.exe"; python.write_bytes(b"fixture")
        git = root / "git.exe"; git.write_bytes(b"fixture")
        stage = root / ".zew-source-stage-retained"; stage.mkdir()
        (stage / ".west").mkdir(); (stage / ".west/config").write_text("fixture")
        (stage / "zephyr").mkdir()
        with patch.object(sources, "run", return_value="zephyr") as run, patch.object(
                sources, "capture_sources", return_value=(self.manifest, self.record)) as capture:
            result = sources.complete_fresh_stage(root, stage, "v4.5.0", python, git)
        self.assertEqual(1, run.call_count)
        self.assertTrue(all(call.kwargs["env"]["GIT_ALLOW_PROTOCOL"] == "file"
                            for call in run.call_args_list))
        capture.assert_called_once_with(stage, python, git, "v4.5.0", tool_root=root)
        self.assertFalse(result["build_ready"])
        self.assertFalse(stage.exists())
        self.assertTrue((root / "workspace/.zew-source-ready").is_file())
        self.assertFalse((root / ".zew-ready").exists())

    def test_complete_refuses_foreign_stage_and_keeps_failed_verification(self):
        root = self.parent / "fresh"; root.mkdir()
        (root / ".zew-managed").write_text("source-only-win-x64-v1:v4.5.0\n")
        python = root / "python.exe"; python.write_bytes(b"fixture")
        git = root / "git.exe"; git.write_bytes(b"fixture")
        foreign = self.parent / ".zew-source-stage-foreign"; foreign.mkdir()
        with self.assertRaisesRegex(sources.VersionError, "exact retained staging"):
            sources.complete_fresh_stage(root, foreign, "v4.5.0", python, git)
        stage = root / ".zew-source-stage-retained"; stage.mkdir()
        (stage / ".west").mkdir(); (stage / ".west/config").write_text("fixture")
        (stage / "zephyr").mkdir()
        with patch.object(sources, "run", return_value="zephyr"), patch.object(
                sources, "capture_sources", side_effect=sources.VersionError("uncloned")):
            with self.assertRaisesRegex(sources.VersionError, "uncloned"):
                sources.complete_fresh_stage(root, stage, "v4.5.0", python, git)
        self.assertTrue(stage.is_dir())
        self.assertFalse((stage / ".zew").exists())
        self.assertFalse((root / "workspace").exists())

    def test_rename_failure_is_recoverable_without_recloning(self):
        root = self.parent / "fresh"; root.mkdir()
        (root / ".zew-managed").write_text("source-only-win-x64-v1:v4.5.0\n")
        python = root / "python.exe"; python.write_bytes(b"fixture")
        git = root / "git.exe"; git.write_bytes(b"fixture")
        stage = root / ".zew-source-stage-retained"; stage.mkdir()
        (stage / ".west").mkdir(); (stage / ".west/config").write_text("fixture")
        (stage / "zephyr").mkdir()
        with patch.object(sources, "run", return_value="zephyr"), patch.object(
                sources, "capture_sources", return_value=(self.manifest, self.record)), patch.object(
                Path, "rename", side_effect=PermissionError("folder in use")):
            with self.assertRaisesRegex(sources.VersionError, "Verified stage retained"):
                sources.complete_fresh_stage(root, stage, "v4.5.0", python, git)
        self.assertTrue((stage / sources.SOURCE_READY).is_file())
        self.assertFalse((root / "workspace").exists())
        with patch.object(sources, "capture_sources", return_value=(self.manifest, self.record)) as capture, \
                patch.object(sources, "_install") as install:
            result = sources.prepare_fresh(root, "v4.5.0", python, git)
        capture.assert_called_once()
        install.assert_not_called()
        self.assertEqual("source-prepared", result["status"])
        self.assertFalse(stage.exists())
        self.assertTrue((root / "workspace/.zew-source-ready").is_file())

    def test_stage_cwd_rejected_before_evidence_write(self):
        stage = self.parent / "stage"; stage.mkdir()
        with patch.object(Path, "cwd", return_value=stage), patch.object(sources, "capture_sources") as capture:
            with self.assertRaisesRegex(sources.VersionError, "Leave the staging directory"):
                sources.publish_stage(stage, self.target, "v4.5.0", self.python, self.git)
        capture.assert_not_called()
        self.assertFalse((stage / ".zew").exists())

    def test_incomplete_stage_is_not_silently_recloned(self):
        root = self.parent / "fresh"; root.mkdir()
        (root / ".zew-managed").write_text("source-only-win-x64-v1:v4.5.0\n")
        stage = root / ".zew-source-stage-retained"; stage.mkdir()
        with patch.object(sources, "_install") as install:
            with self.assertRaisesRegex(sources.VersionError, "No new clone"):
                sources.prepare_fresh(root, "v4.5.0", self.python, self.git)
        install.assert_not_called()
        self.assertTrue(stage.is_dir())

    def test_failed_clone_never_moves_staging_to_requested_destination(self):
        with patch.object(sources, "run", side_effect=sources.VersionError("offline")):
            with self.assertRaisesRegex(sources.VersionError, "offline"):
                sources.install("v4.5.0", self.target, self.current,
                                self.python, self.git, True)
        self.assertFalse(self.target.exists())
        self.assertEqual(1, len(list(self.parent.glob(".zew-source-stage-*"))))
        self.assertTrue(self.current.is_dir())

    def test_unchanged_candidate_verifies_without_sdk(self):
        self.target.mkdir()
        (self.target / ".zew").mkdir()
        (self.target / ".zew-source-ready").write_text("SOURCE_VERIFIED_ONLY\n")
        (self.target / sources.SOURCE_FROZEN).write_bytes(self.manifest.encode("utf-8"))
        (self.target / sources.SOURCE_LOCK).write_text(json.dumps(self.record))
        with patch.object(sources, "capture_sources", return_value=(self.manifest, self.record)):
            verified = sources.verify_candidate(self.target, self.python, self.git)
        self.assertEqual(ZEPHYR_45, verified["zephyr_commit"])
        (self.target / sources.SOURCE_FROZEN).write_text("tampered")
        with patch.object(sources, "capture_sources", return_value=(self.manifest, self.record)):
            with self.assertRaisesRegex(sources.VersionError, "differs"):
                sources.verify_candidate(self.target, self.python, self.git)

    def test_compare_does_not_rename_original_source_or_sdk(self):
        app = self.parent / "app"
        (app / ".zew").mkdir(parents=True)
        original = {"schema": 1, "zephyr": {"commit": ZEPHYR_44},
                    "modules": [{"name": "cmsis", "commit": MODULE_44}]}
        lock_path = app / ".zew" / "project-lock.json"
        lock_path.write_text(json.dumps(original))
        before = lock_path.read_bytes()
        with patch.object(sources, "verify_candidate", return_value=self.record):
            answer = sources.compare(app, self.target, self.python, self.git)
        self.assertEqual("source-comparison-only", answer["status"])
        self.assertEqual(["zephyr", "module:cmsis"], [x["item"] for x in answer["differences"]])
        self.assertFalse(answer["build_ready"])
        self.assertEqual(before, lock_path.read_bytes())


if __name__ == "__main__":
    unittest.main()
