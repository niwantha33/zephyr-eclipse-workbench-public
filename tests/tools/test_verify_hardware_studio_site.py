# SPDX-License-Identifier: Apache-2.0
"""Regression fixtures for the packaged Eclipse registration gate."""
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET

from scripts.verify_hardware_studio_site import verify_studio_registrations


class StudioRegistrationTests(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[2]
        self.plugin = ET.parse(root / 'plugins/io.github.niwantha33.zew.ui/plugin.xml').getroot()
        self.classes = {
            'io/github/niwantha33/zew/ui/' + name + '.class'
            for name in ('HardwareStudioView', 'ConfigurationHomeView',
                         'ConfigurationStudioView', 'DtsGraphView',
                         'HardwareStudioHandler', 'ConfigurationStudioHandler')
        }

    def verify(self):
        verify_studio_registrations(self.plugin, self.classes)

    def test_existing_source_contract(self):
        self.verify()

    def test_missing_physical_view(self):
        extension = self.plugin.find("./extension[@point='org.eclipse.ui.views']")
        extension.remove(extension.find("view[@id='io.github.niwantha33.zew.ui.physicalHardwareStudio']"))
        with self.assertRaisesRegex(ValueError, 'physicalHardwareStudio'):
            self.verify()

    def test_duplicate_configuration_home(self):
        extension = self.plugin.find("./extension[@point='org.eclipse.ui.views']")
        view = extension.find("view[@id='io.github.niwantha33.zew.ui.configurationHome']")
        extension.append(ET.fromstring(ET.tostring(view)))
        with self.assertRaisesRegex(ValueError, 'configurationHome'):
            self.verify()

    def test_changed_legacy_view_restore_flag(self):
        view = self.plugin.find("./extension[@point='org.eclipse.ui.views']/view[@id='io.github.niwantha33.zew.ui.dtsGraph']")
        view.set('restorable', 'false')
        with self.assertRaisesRegex(ValueError, 'dtsGraph'):
            self.verify()

    def test_missing_command(self):
        extension = self.plugin.find("./extension[@point='org.eclipse.ui.commands']")
        extension.remove(extension.find("command[@id='io.github.niwantha33.zew.projectConfiguration']"))
        with self.assertRaisesRegex(ValueError, 'projectConfiguration'):
            self.verify()

    def test_wrong_handler(self):
        handler = self.plugin.find("./extension[@point='org.eclipse.ui.handlers']/handler[@commandId='io.github.niwantha33.zew.physicalHardwareStudio']")
        handler.set('class', 'io.github.niwantha33.zew.ui.ConfigurationStudioHandler')
        with self.assertRaisesRegex(ValueError, 'physicalHardwareStudio'):
            self.verify()

    def test_missing_compiled_class(self):
        self.classes.remove('io/github/niwantha33/zew/ui/ConfigurationHomeView.class')
        with self.assertRaisesRegex(ValueError, 'ConfigurationHomeView'):
            self.verify()


if __name__ == '__main__':
    unittest.main()
