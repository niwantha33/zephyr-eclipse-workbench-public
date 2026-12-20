# SPDX-License-Identifier: Apache-2.0
"""Project-only command registration contract; native Eclipse smoke is separate."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "plugins/io.github.niwantha33.zew.ui"
NS = "io.github.niwantha33.zew."


class ProjectContextMenuTests(unittest.TestCase):
    def test_rebuild_and_properties_use_existing_handlers_and_root_selection(self):
        plugin = ET.parse(UI / "plugin.xml").getroot()
        popup = next(m for m in plugin.iter("menuContribution")
                     if m.get("locationURI") == "popup:org.eclipse.ui.popup.any?after=additions")
        for command, handler, label in (
                ("rebuild", "ZephyrBuildHandler", "Rebuild Project (Pristine)"),
                ("projectSettings", "ZephyrProjectSettingsHandler", "Project Properties...")):
            with self.subTest(command=command):
                entry = next(c for c in popup.findall("command") if c.get("commandId") == NS + command)
                self.assertEqual(entry.get("label"), label)
                guard = entry.find("visibleWhen/with")
                self.assertEqual(guard.get("variable"), "activeMenuSelection")
                self.assertEqual(guard.find("count").get("value"), "1")
                self.assertEqual(guard.find("iterate/test").get("property"), NS + "ui.isZephyrProjectRoot")
                registered = next(h for h in plugin.iter("handler") if h.get("commandId") == NS + command)
                self.assertEqual(registered.get("class"), NS + "ui." + handler)
        tester = next(p for p in plugin.iter("propertyTester") if p.get("namespace") == NS + "ui")
        self.assertIn("isZephyrProjectRoot", tester.get("properties").split(","))

    def test_rebuild_keeps_existing_pristine_west_contract(self):
        source = (UI / "src/io/github/niwantha33/zew/ui/ZephyrBuildHandler.java").read_text(encoding="utf-8")
        self.assertIn('endsWith(".rebuild")', source)
        self.assertIn('Map.of("zew.pristine", "true", "zew.expectedBuild", expectedBuild)', source)
        self.assertIn('SelectedProject.fromMenuOrActive(event)', source)


if __name__ == "__main__":
    unittest.main()
