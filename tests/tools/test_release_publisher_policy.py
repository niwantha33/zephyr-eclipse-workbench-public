# SPDX-License-Identifier: Apache-2.0
"""Regression guards for publishing a qualified, exact-source p2 update.

These are workflow policy tests, NOT device or installation verification.
"""
from pathlib import Path
import unittest

import yaml


ROOT = Path(__file__).resolve().parents[2]


class ReleasePublisherPolicyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.publisher = yaml.safe_load(
            (ROOT / ".github/workflows/private-update.yml").read_text(encoding="utf-8")
        )
        cls.pr_build = yaml.safe_load(
            (ROOT / ".github/workflows/build.yml").read_text(encoding="utf-8")
        )

    def test_publish_requires_both_real_linux_and_windows_jobs(self):
        jobs = self.publisher["jobs"]
        publish = jobs["publish"]
        self.assertEqual(
            set(publish["needs"]),
            {"build_and_verify", "windows_firmware_qualification"},
        )
        condition = publish["if"]
        self.assertIn("needs.build_and_verify.result == 'success'", condition)
        self.assertIn("needs.windows_firmware_qualification.result == 'success'", condition)
        self.assertIn("github.ref == 'refs/heads/main'", condition)
        self.assertEqual(jobs["build_and_verify"]["runs-on"], "ubuntu-24.04")

    def test_all_publication_jobs_require_public_repo_and_explicit_approval(self):
        for filename in ('private-update.yml', 'pages.yml', 'publish-first-preview.yml'):
            with self.subTest(workflow=filename):
                workflow = yaml.safe_load((ROOT / '.github/workflows' / filename).read_text(encoding='utf-8'))
                condition = workflow['jobs']['publish']['if']
                self.assertIn("&& toJSON(github.event.repository.private) == 'false' && vars.ZEW_PUBLICATION_APPROVED == 'true'", condition)
                self.assertNotIn('ZEW_PUBLICATION_APPROVED', str({k: v for k, v in workflow['jobs'].items() if k != 'publish'}))

    def test_private_version_reservation_uses_scoped_read_token(self):
        self.assertEqual(self.publisher['permissions'], {'contents': 'read'})
        job = self.publisher['jobs']['build_and_verify']
        self.assertNotIn('permissions', job)
        step = next(s for s in job['steps'] if s.get('id') == 'reserve')
        self.assertEqual(step['env']['GH_TOKEN'], '${{ github.token }}')
        self.assertIn('GIT_ASKPASS="$ASKPASS" git -c credential.helper= fetch', step['run'])
        self.assertIn('unset GH_TOKEN', step['run'])
        self.assertIn('GIT_TERMINAL_PROMPT=0', step['run'])
        self.assertNotIn('git push', step['run'])

    def test_first_channel_build_uses_authenticated_missing_ref_only(self):
        step = next(s for s in self.publisher['jobs']['build_and_verify']['steps']
                    if s.get('id') == 'reserve')
        commands = step['run']
        self.assertIn('ls-remote --exit-code --heads origin refs/heads/updates', commands)
        self.assertIn('2)', commands)
        self.assertIn('test ! -s "$RUNNER_TEMP/updates-ref"', commands)
        self.assertIn('*) exit "$status"', commands)
        self.assertIn('qualifier = stamp', commands)
        self.assertIn('previous is not None', commands)
        self.assertIn("github.repository == 'niwantha33/zephyr-eclipse-workbench-community'",
                      self.publisher['jobs']['publish']['if'])

    def test_first_publication_is_separately_approved_and_has_no_legacy_parent(self):
        publish = self.publisher['jobs']['publish']
        stage = next(s for s in publish['steps']
                     if s['name'] == 'Stage versioned release and recheck source and channel')
        self.assertEqual(stage['env']['FIRST_CHANNEL_APPROVED'],
                         '${{ vars.ZEW_FIRST_CHANNEL_APPROVED }}')
        commands = stage['run']
        self.assertIn('ls-remote --exit-code --heads origin refs/heads/updates', commands)
        self.assertIn('test "$FIRST_CHANNEL_APPROVED" = true', commands)
        self.assertIn('test ! -s "$RUNNER_TEMP/publish-updates-ref"', commands)
        self.assertIn('*) exit "$status"', commands)
        self.assertIn('git init --template= --initial-branch=updates "$RELEASE_ROOT"', commands)
        self.assertIn('rev-list --parents -n 1 HEAD', commands)
        self.assertIn('scripts/prepare_update.py', commands)
        self.assertIn('Refusing downgrade or same-version replacement', commands)
        push = next(s for s in publish['steps']
                    if s['name'] == 'Publish only the verified candidate with temporary authentication')['run']
        self.assertIn('git rev-parse refs/remotes/origin/main', push)
        self.assertIn('HEAD:refs/heads/updates', push)
        self.assertNotIn('--force', push)
        self.assertNotIn('git push', commands)

    def test_community_installer_and_pages_share_immutable_package(self):
        steps = self.publisher["jobs"]["publish"]["steps"]
        commands = "\n".join(s.get("run", "") for s in steps)
        self.assertIn("community-source.json", commands)
        self.assertIn("scripts/prepare_community_installer.py stage", commands)
        self.assertIn("scripts/verify_site.py --archive", commands)
        self.assertLess(commands.index("scripts/verify_site.py --archive"),
                        commands.index("HEAD:refs/heads/updates"))
        self.assertIn('gh release create "community-v$EXPECTED_RELEASE_VERSION"', commands)
        self.assertIn('gh api --method POST "repos/$GITHUB_REPOSITORY/git/refs"', commands)
        self.assertIn('--verify-tag --prerelease', commands)
        self.assertNotIn("gh release upload", commands)
        pages = yaml.safe_load((ROOT / ".github/workflows/pages.yml").read_text(encoding="utf-8"))
        publish = pages["jobs"]["publish"]
        self.assertIn("github.event_name == 'workflow_dispatch'", publish["if"])
        commands = "\n".join(s.get("run", "") for s in publish["steps"])
        self.assertIn("scripts/prepare_community_installer.py stage", commands)
        self.assertIn("scripts/prepare_community_installer.py verify-https", commands)
        self.assertIn("scripts/verify_site.py --site", commands)
        upload = next(s for s in publish["steps"] if "upload-pages-artifact@" in s.get("uses", ""))
        self.assertEqual(upload["with"]["path"], "${{ runner.temp }}/community-pages")

    def test_windows_build_is_exact_sha_and_has_no_qualification_bypass(self):
        job = self.publisher["jobs"]["windows_firmware_qualification"]
        self.assertEqual(job["runs-on"], "windows-2025")
        self.assertIn("github.ref == 'refs/heads/main'", job["if"])
        steps = job["steps"]
        checkout = next(step for step in steps if "actions/checkout@" in step.get("uses", ""))
        self.assertEqual(checkout["with"]["ref"], "${{ github.sha }}")
        self.assertIs(checkout["with"]["persist-credentials"], False)
        self.assertFalse(any(step.get("continue-on-error") for step in steps))
        commands = "\n".join(str(step.get("run", "")) for step in steps)
        self.assertIn("python scripts/test_core.py", commands)
        self.assertIn("python scripts/windows_firmware_matrix.py --root C:/zew-ci --setup-only", commands)
        self.assertIn("python scripts/windows_firmware_matrix.py --root C:/zew-ci --run-only", commands)
        self.assertIn(
            "python scripts/qualify_firmware_matrix.py "
            "--input windows-firmware-results.json --output windows-firmware-qualification.json",
            commands,
        )
        self.assertIn("PyYAML==6.0.3", commands)
        self.assertIn("JAVA_HOME_21_X64", commands)

    def test_linux_publisher_checks_packaged_site_and_installed_eclipse(self):
        job = self.publisher["jobs"]["build_and_verify"]
        steps = job["steps"]
        checkout = next(step for step in steps if "actions/checkout@" in step.get("uses", ""))
        self.assertEqual(checkout["with"]["ref"], "${{ github.sha }}")
        commands = "\n".join(str(step.get("run", "")) for step in steps)
        self.assertIn("scripts/test_core.py", commands)
        self.assertIn("scripts/verify_site.py", commands)
        self.assertIn("scripts/editor_smoke.py --native-workbench", commands)
        self.assertIn("scripts/site_tree_digest.py", commands)

    def test_pr_qualification_includes_windows_and_python_tests(self):
        jobs = self.pr_build["jobs"]
        self.assertEqual(
            set(jobs["evidence-qualification-gate"]["needs"]),
            {"package", "windows-firmware", "windows-installation", "evidence-pytest", "evidence-pytest39"},
        )
        self.assertEqual(jobs["windows-firmware"]["runs-on"], "windows-2025")
        commands = "\n".join(str(step.get("run", "")) for step in jobs["package"]["steps"])
        self.assertIn("scripts/test_core.py", commands)

    def test_windows_installation_requires_same_run_candidate(self):
        jobs = self.pr_build["jobs"]
        install = jobs["windows-installation"]
        self.assertEqual(install["runs-on"], "windows-2025")
        self.assertEqual(install["needs"], ["package"])
        self.assertNotIn("if", install)
        self.assertFalse(any(step.get("continue-on-error") for step in install["steps"]))
        checkout = next(step for step in install["steps"] if "actions/checkout@" in step.get("uses", ""))
        self.assertEqual(checkout["with"]["ref"], "${{ github.sha }}")
        restore = next(step for step in install["steps"] if "actions/download-artifact@" in step.get("uses", ""))
        self.assertEqual(restore["with"]["name"], "zephyr-eclipse-workbench-development-site")
        self.assertNotIn("run-id", restore["with"])
        self.assertEqual(jobs["package"]["outputs"]["site_sha256"], "${{ steps.seal-site.outputs.sha256 }}")
        commands = "\n".join(str(step.get("run", "")) for step in install["steps"])
        self.assertIn("scripts/site_tree_digest.py candidate-p2", commands)
        self.assertIn("Get-FileHash -Algorithm SHA512", commands)
        self.assertIn("scripts/windows_p2_install_smoke.py", commands)
        gate = jobs["evidence-qualification-gate"]["steps"][0]
        self.assertEqual(gate["env"]["WINDOWS_INSTALL_RESULT"], "${{ needs.windows-installation.result }}")
        self.assertIn('[ "$WINDOWS_INSTALL_RESULT" != "success" ]', gate["run"])


if __name__ == "__main__":
    unittest.main()
