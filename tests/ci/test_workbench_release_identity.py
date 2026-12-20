# SPDX-License-Identifier: Apache-2.0
"""Keep Maven, OSGi and p2 source identities aligned for every release train."""
from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
CORE = "io.github.niwantha33.zew.core"
UI = "io.github.niwantha33.zew.ui"
FEATURE = "io.github.niwantha33.zew.feature"


class WorkbenchReleaseIdentityTests(unittest.TestCase):
    def test_maven_osgi_p2_identities_agree(self):
        parent = ET.parse(ROOT / "pom.xml").getroot()
        version = parent.findtext("m:version", namespaces=NS)
        self.assertRegex(version, r"^[0-9]+\.[0-9]+\.[0-9]+-SNAPSHOT$")
        base = version.removesuffix("-SNAPSHOT")
        modules = parent.findall("m:modules/m:module", NS)
        self.assertGreaterEqual(len(modules), 5)
        for module in modules:
            path = ROOT / module.text
            with self.subTest(module=module.text):
                pom = ET.parse(path / "pom.xml").getroot()
                self.assertEqual(version, pom.findtext("m:parent/m:version", namespaces=NS))
                manifest = path / "META-INF" / "MANIFEST.MF"
                if manifest.is_file():
                    text = manifest.read_text(encoding="utf-8")
                    self.assertIn("Bundle-Version: " + base + ".qualifier", text.splitlines())
                feature = path / "feature.xml"
                if feature.is_file():
                    self.assertEqual(base + ".qualifier", ET.parse(feature).getroot().get("version"))
                consumer = path / ".tycho-consumer-pom.xml"
                if consumer.is_file():
                    generated = ET.parse(consumer).getroot()
                    self.assertEqual(version, generated.findtext("m:version", namespaces=NS))
                    for dep in generated.findall("m:dependencies/m:dependency", NS):
                        if dep.findtext("m:groupId", namespaces=NS) == "io.github.niwantha33.zew":
                            self.assertEqual(version, dep.findtext("m:version", namespaces=NS))
        ui = (ROOT / "plugins" / UI / "META-INF" / "MANIFEST.MF").read_text(encoding="utf-8")
        match = re.search(re.escape(CORE) + r';bundle-version="\[([0-9.]+),([0-9.]+)\)"', ui)
        self.assertIsNotNone(match)
        parts = lambda value: tuple(int(x) for x in value.split("."))
        self.assertLessEqual(parts(match.group(1)), parts(base))
        self.assertLess(parts(base), parts(match.group(2)))


if __name__ == "__main__":
    unittest.main()
