# SPDX-License-Identifier: Apache-2.0
"""Synthetic p2 director orchestration; no Java, installation or network."""
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from scripts import headless_p2_smoke as smoke


class HeadlessP2SmokeTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix='zew-p2-test-')
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)

    def site(self, name, version):
        site = self.root / name
        features = site / 'features'
        features.mkdir(parents=True)
        jar = features / ('io.github.niwantha33.zew.feature_' + version + '.jar')
        with zipfile.ZipFile(jar, 'w') as archive:
            archive.writestr('feature.xml', '<feature version="' + version + '"/>')
        return site

    def test_exact_root_not_prefix_or_log_substring(self):
        root = smoke.FEATURE
        smoke.verify_installed_root('Other/1.0.0\n' + root + '/0.1.2\n', '0.1.2')
        for output in (root + '/0.1.20', 'message: ' + root + '/0.1.2',
                       root + '/0.1.2\n' + root + '/0.1.20', ''):
            with self.subTest(output=output), self.assertRaises(RuntimeError):
                smoke.verify_installed_root(output, '0.1.2')

    def test_native_candidate_install_targets_exact_version(self):
        site = self.site('candidate', '0.1.21.202611301400')
        (_, version), = smoke.provisioning_steps([site])
        feature = smoke.FEATURE
        candidate = feature + '/' + version
        expected = ['-repository', site.resolve().as_uri(), '-installIU', candidate]
        for listed in ('', 'other.feature/1.0.0', candidate):
            with self.subTest(listed=listed):
                self.assertEqual(smoke.candidate_install_arguments(site, version, listed), expected)
        older = feature + '/0.1.21.202611291400'
        newer = feature + '/0.1.21.2026113014000'
        listed = '\n'.join([candidate, older, newer, older, 'other.feature/1.0.0'])
        self.assertEqual(smoke.candidate_install_arguments(site, version, listed),
                         expected + ['-uninstallIU', ','.join(sorted([older, newer]))])
        # Same strict validation is called after install and each restart:
        # even a successful director invocation cannot hide another root.
        for stage in ('provisioning', 'first exit', 'second exit'):
            with self.subTest(stage=stage):
                smoke.verify_installed_root(candidate, version)
                with self.assertRaises(RuntimeError):
                    smoke.verify_installed_root(candidate + '\n' + older, version)
                with self.assertRaises(RuntimeError):
                    smoke.verify_installed_root(newer, version)

    def test_preflight_rejects_missing_duplicate_and_same_version(self):
        a = self.site('old', '0.1.2')
        b = self.site('same', '0.1.2')
        with self.assertRaises(ValueError):
            smoke.provisioning_steps([a, b])
        with self.assertRaises(ValueError):
            smoke.provisioning_steps([a], True)
        with self.assertRaises(ValueError):
            smoke.provisioning_steps([self.root / 'absent'])
        invalid = self.site('invalid', 'not-a-version')
        with self.assertRaises(ValueError):
            smoke.provisioning_steps([invalid])
        (a / 'features/io.github.niwantha33.zew.feature_extra.jar').touch()
        with self.assertRaises(ValueError):
            smoke.provisioning_steps([a])

    def test_upgrade_then_explicit_restore_commands(self):
        old = self.site('old', '0.1.2')
        new = self.site('new', '0.1.20')
        eclipse = self.root / 'eclipse'
        (eclipse / 'plugins').mkdir(parents=True)
        (eclipse / 'plugins/org.eclipse.equinox.launcher_fixture.jar').touch()
        (eclipse / 'configuration').mkdir()
        config = eclipse / 'configuration/config.ini'
        config.write_text('eclipse.p2.profile=fixture\n', encoding='utf-8')
        java = self.root / 'java'
        feature = smoke.FEATURE
        outputs = []
        for version in ('0.1.2', '0.1.20', '0.1.2'):
            outputs.extend([subprocess.CompletedProcess([], 0, 'installed'),
                            subprocess.CompletedProcess([], 0, feature + '/' + version + '\n')])
        with patch.object(smoke.subprocess, 'run', side_effect=outputs) as run:
            smoke.smoke(eclipse, java, [old, new], restore_first=True)
        self.assertEqual(run.call_count, 6)
        first, upgrade, restore = [run.call_args_list[i].args[0] for i in (0, 2, 4)]
        # Windows TEMP may use an 8.3 alias; the director receives canonical URIs.
        self.assertEqual(first[-4:], ['-repository', old.resolve().as_uri(), '-installIU', feature + '/0.1.2'])
        self.assertEqual(upgrade[-6:], ['-repository', new.resolve().as_uri(), '-installIU', feature + '/0.1.20',
                                         '-uninstallIU', feature + '/0.1.2'])
        self.assertEqual(restore[-6:], ['-repository', old.resolve().as_uri(), '-installIU', feature + '/0.1.2',
                                         '-uninstallIU', feature + '/0.1.20'])
        destination = Path(first[first.index('-destination') + 1])
        self.assertNotEqual(destination, eclipse)
        self.assertFalse(destination.exists())
        self.assertEqual(config.read_text(encoding='utf-8'), 'eclipse.p2.profile=fixture\n')

    def test_preflight_failure_does_not_launch_director(self):
        with patch.object(smoke.subprocess, 'run') as run:
            with self.assertRaises(ValueError):
                smoke.smoke(self.root, self.root / 'java', [], restore_first=True)
            run.assert_not_called()


if __name__ == '__main__':
    unittest.main()
