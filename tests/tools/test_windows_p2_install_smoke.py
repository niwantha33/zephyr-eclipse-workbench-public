# SPDX-License-Identifier: Apache-2.0
"""Mock director commands; actual Windows provisioning is the separate CI job."""
from pathlib import Path
import subprocess
import json
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from scripts import windows_p2_install_smoke as smoke


class WindowsP2InstallSmokeTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix='zew Windows p2 Ω ')
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.eclipse = root / 'eclipse'
        (self.eclipse / 'plugins').mkdir(parents=True)
        (self.eclipse / 'plugins/org.eclipse.equinox.launcher_fixture.jar').touch()
        (self.eclipse / 'configuration').mkdir()
        (self.eclipse / 'configuration/config.ini').write_text(
            'eclipse.p2.profile=SDKProfile\n', encoding='utf-8')
        self.java = root / 'java.exe'
        self.site = root / 'candidate'
        (self.site / 'features').mkdir(parents=True)
        self.version = '0.1.21.202611301438'
        self.candidate = smoke.FEATURE + '/' + self.version
        with zipfile.ZipFile(self.site / 'features' /
                             ('io.github.niwantha33.zew.feature_' + self.version + '.jar'), 'w') as jar:
            jar.writestr('feature.xml', '<feature version="' + self.version + '"/>')

    @staticmethod
    def result(stdout='', code=0):
        return subprocess.CompletedProcess([], code, stdout)

    def test_fresh_install_and_two_independent_root_checks(self):
        with patch.object(smoke.subprocess, 'run', side_effect=[
                self.result('other.feature/1.0.0'),
                self.result('installed'),
                self.result(self.candidate),
                self.result(self.candidate)]) as run:
            smoke.smoke(self.eclipse, self.java, self.site)
        self.assertEqual(run.call_count, 4)
        self.assertEqual(run.call_args_list[1].args[0][-4:],
                         ['-repository', self.site.resolve().as_uri(), '-installIU', self.candidate])
        for i in (0, 2, 3):
            self.assertEqual(run.call_args_list[i].args[0][-1], '-listInstalledRoots')
            self.assertTrue(run.call_args_list[i].kwargs['check'])

    def test_recovery_uninstalls_then_reinstalls_exact_candidate(self):
        baseline = 'org.eclipse.cdt.core/12.6.0'
        installed = baseline + '\n' + self.candidate
        evidence = self.eclipse.parent / 'recovery.json'
        outputs = [baseline, 'installed', installed, installed,
                   'removed', baseline, baseline, 'installed', installed, installed]
        with patch.object(smoke.subprocess, 'run',
                          side_effect=[self.result(value) for value in outputs]) as run:
            report = smoke.smoke(self.eclipse, self.java, self.site,
                                 recovery=True, evidence=evidence)
        self.assertEqual(run.call_count, 10)
        self.assertEqual(run.call_args_list[4].args[0][-2:], ['-uninstallIU', self.candidate])
        self.assertEqual(run.call_args_list[7].args[0][-4:],
                         ['-repository', self.site.resolve().as_uri(), '-installIU', self.candidate])
        self.assertEqual([stage['stage'] for stage in report['stages']],
                         ['fresh-install', 'uninstall', 'reinstall'])
        self.assertEqual(report['status'], 'passed')
        self.assertEqual(report['cross_version'], 'not-tested')
        self.assertEqual(report, json.loads(evidence.read_text(encoding='utf-8')))

    def test_recovery_blocks_unrelated_root_drift_and_retains_incomplete_evidence(self):
        baseline = 'org.eclipse.cdt.core/12.6.0'
        installed = baseline + '\n' + self.candidate
        evidence = self.eclipse.parent / 'recovery.json'
        outputs = [baseline, 'installed', installed, installed, 'removed', '']
        with patch.object(smoke.subprocess, 'run',
                          side_effect=[self.result(value) for value in outputs]) as run:
            with self.assertRaisesRegex(RuntimeError, 'Unrelated'):
                smoke.smoke(self.eclipse, self.java, self.site, recovery=True, evidence=evidence)
        self.assertEqual(run.call_count, 6)
        self.assertEqual(json.loads(evidence.read_text(encoding='utf-8'))['status'], 'incomplete')

    def test_previous_site_upgrade_and_restore(self):
        prior = self.eclipse.parent / 'prior'
        (prior / 'features').mkdir(parents=True)
        old = '0.1.20'
        with zipfile.ZipFile(prior / 'features/io.github.niwantha33.zew.feature_0.1.20.jar', 'w') as jar:
            jar.writestr('feature.xml', '<feature version="0.1.20"/>')
        base = 'org.eclipse.cdt.core/12.6.0'
        old_root = smoke.FEATURE + '/' + old
        states = [old_root, self.candidate, None, self.candidate, old_root, self.candidate]
        outputs = [self.result(base)]
        for root in states:
            listed = base + ('\n' + root if root else '')
            outputs.extend([self.result('provisioned'), self.result(listed), self.result(listed)])
        with patch.object(smoke.subprocess, 'run', side_effect=outputs) as run:
            report = smoke.smoke(self.eclipse, self.java, self.site,
                                 recovery=True, previous_site=prior)
        self.assertEqual(run.call_count, 19)
        self.assertEqual(run.call_args_list[4].args[0][-2:], ['-uninstallIU', old_root])
        self.assertEqual(run.call_args_list[13].args[0][-2:], ['-uninstallIU', self.candidate])
        self.assertEqual(report['stages'][-1]['version'], self.version)
        self.assertEqual(report['cross_version'], 'upgrade-and-explicit-prior-site-reprovisioning')
        self.assertEqual(report['p2_history_rollback'], 'not-tested')

    def test_history_checkpoint_numeric_order(self):
        directory = self.eclipse / "p2/org.eclipse.equinox.p2.engine/profileRegistry/SDKProfile.profile"
        directory.mkdir(parents=True)
        with self.assertRaisesRegex(ValueError, "No local"):
            smoke.history_checkpoint(self.eclipse, "SDKProfile")
        for name in ("9.profile", "10.profile.gz", "999.profile.backup"):
            (directory / name).touch()
        self.assertEqual("10", smoke.history_checkpoint(self.eclipse, "SDKProfile"))
        with self.assertRaises(ValueError):
            smoke.history_checkpoint(self.eclipse, "../escape")

    def test_history_rollback_uses_saved_checkpoint_then_reinstalls(self):
        baseline = 'org.eclipse.cdt.core/12.6.0'
        installed = baseline + '\n' + self.candidate
        states = [installed, baseline, installed, baseline, installed]
        outputs = [self.result(baseline)]
        for state in states:
            outputs.extend([self.result('provisioned'), self.result(state), self.result(state)])
        with patch.object(smoke, 'history_checkpoint', side_effect=['100', '200']), patch.object(
                smoke.subprocess, 'run', side_effect=outputs) as run:
            report = smoke.smoke(self.eclipse, self.java, self.site, recovery=True,
                                 history_rollback=True)
        self.assertEqual(run.call_count, 16)
        self.assertEqual(run.call_args_list[4].args[0][-2:], ['-revert', '100'])
        self.assertEqual(report['p2_history_rollback'], 'passed')
        self.assertEqual(report['rollback_checkpoint'], '100')
        self.assertEqual(report['desktop_restart'], 'not-tested')
        self.assertEqual([s['stage'] for s in report['stages']],
                         ['fresh-install', 'history-rollback', 'candidate-after-history-rollback',
                          'uninstall', 'reinstall'])

    def test_history_rollback_requires_new_checkpoint_and_verified_state(self):
        baseline = 'org.eclipse.cdt.core/12.6.0'
        installed = baseline + '\n' + self.candidate
        for times, states, message in (
                (['100', '100'], [], 'No newer'),
                (['100', '200'], [self.result('revert'), self.result(installed)], 'root remains')):
            with self.subTest(times=times):
                outputs = [self.result(baseline), self.result('install'),
                           self.result(installed), self.result(installed), *states]
                with patch.object(smoke, 'history_checkpoint', side_effect=times), patch.object(
                        smoke.subprocess, 'run', side_effect=outputs):
                    with self.assertRaisesRegex(RuntimeError, message):
                        smoke.smoke(self.eclipse, self.java, self.site, recovery=True,
                                    history_rollback=True)

    def test_not_fresh_refuses_install(self):
        with patch.object(smoke.subprocess, 'run',
                          return_value=self.result(self.candidate)) as run:
            with self.assertRaises(RuntimeError):
                smoke.smoke(self.eclipse, self.java, self.site)
            self.assertEqual(run.call_count, 1)

    def test_provisioning_failure_not_success(self):
        with patch.object(smoke.subprocess, 'run', side_effect=[
                self.result(), self.result('failed', 1)]) as run:
            with self.assertRaises(subprocess.CalledProcessError):
                smoke.smoke(self.eclipse, self.java, self.site)
            self.assertEqual(run.call_count, 2)

    def test_wrong_root_or_second_check_drift(self):
        for invalid in ('', self.candidate + '0', self.candidate + '\n' + smoke.FEATURE + '/0.1.0'):
            with self.subTest(invalid=invalid):
                with patch.object(smoke.subprocess, 'run', side_effect=[
                        self.result(), self.result(), self.result(self.candidate),
                        self.result(invalid)]):
                    with self.assertRaises(RuntimeError):
                        smoke.smoke(self.eclipse, self.java, self.site)


if __name__ == '__main__':
    unittest.main()
