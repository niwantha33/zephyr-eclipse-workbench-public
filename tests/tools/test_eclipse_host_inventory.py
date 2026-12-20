# SPDX-License-Identifier: Apache-2.0
import gzip
import hashlib
from pathlib import Path
import tempfile
import unittest
import zipfile

from scripts import eclipse_host_inventory as audit


class EclipseHostInventoryTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="zew eclipse inventory ")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name) / "host"
        self.site = Path(temp.name) / "site"
        for base in (self.root, self.site):
            for folder in ("plugins", "features"):
                (base / folder).mkdir(parents=True)
        self.version = "0.1.21.test"
        self.profile_dir = self.root / "p2/org.eclipse.equinox.p2.engine/profileRegistry/SDKProfile.profile"
        self.profile_dir.mkdir(parents=True)
        self.units = []
        for component in ("core", "ui"):
            part = audit.WORKBENCH + component
            name = part + "_" + self.version + ".jar"
            jar = self.site / "plugins" / name
            self.bundle(jar, part, self.version)
            (self.root / "plugins" / name).write_bytes(jar.read_bytes())
            self.units.append((part, self.version, "osgi.bundle", part))
        feature = audit.WORKBENCH + "feature"
        self.feature = self.site / "features" / (feature + "_" + self.version + ".jar")
        with zipfile.ZipFile(self.feature, "w") as archive:
            archive.writestr("feature.xml", f'<feature id="{feature}" version="{self.version}"/>')
        # An unpacked installed feature is not claimed to match the JAR bytes.
        unpacked = self.root / "features" / (feature + "_" + self.version)
        unpacked.mkdir()
        (unpacked / "feature.xml").write_text(
            f'<feature id="{feature}" version="{self.version}"/>', encoding="utf-8")
        self.units.append((feature + ".feature.group", self.version, "", ""))
        self.units.append((feature + ".feature.jar", self.version, "org.eclipse.update.feature", feature))
        self.host_jar = self.root / "plugins/org.eclipse.swt.fixture_1.0.0.jar"
        self.bundle(self.host_jar, "org.eclipse.swt.fixture", "1.0.0", {
            "about.html": b"notice", "about_files/upstream.txt": b"license terms",
            "lib/fixture.dll": b"native", "lib/libfixture.so.1": b"native2",
            "nested.jar": b"synthetic nested jar bytes",
        })
        self.units.append(("org.eclipse.swt.fixture", "1.0.0", "osgi.bundle", "org.eclipse.swt.fixture"))
        (self.root / "eclipse.exe").write_bytes(b"synthetic launcher")
        self.write_profile()

    def bundle(self, path, name, version, members=None):
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("META-INF/MANIFEST.MF",
                             f"Manifest-Version: 1.0\r\nBundle-SymbolicName: {name};singleton:=true\r\n"
                             f"Bundle-Version: {version}\r\nBundle-License: https://example.invalid/\r\n"
                             " EPL\r\n\r\nName: ignored\r\nSHA-256-Digest: x\r\n")
            for key, value in (members or {}).items():
                archive.writestr(key, value)

    def write_profile(self, stamp=123, compressed=True):
        parts = [f'<profile id="SDKProfile" timestamp="{stamp}"><units size="{len(self.units)}">']
        for name, version, classifier, artifact in self.units:
            parts.append(f'<unit id="{name}" version="{version}">')
            if classifier:
                parts.append(f'<artifacts size="1"><artifact classifier="{classifier}" id="{artifact}" version="{version}"/></artifacts>')
            parts.append('<licenses size="1"><license uri="https://example.invalid/license">terms</license></licenses></unit>')
        parts.append("</units></profile>")
        data = "".join(parts).encode("utf-8")
        path = self.profile_dir / (str(stamp) + ".profile" + (".gz" if compressed else ""))
        path.write_bytes(gzip.compress(data) if compressed else data)
        return path

    def collect(self):
        return audit.collect(self.root, self.site, "a" * 40)

    def test_complete_inventory_and_boundary(self):
        report = self.collect()
        self.assertEqual(len(report["profile"]["units"]), 5)
        self.assertEqual(len(report["components"]), 4)
        self.assertEqual(len(report["candidate_matches"]), 3)
        self.assertEqual(sum(m["jar_bytes_match"] for m in report["candidate_matches"]), 2)
        host = next(row for row in report["components"] if row["id"] == "org.eclipse.swt.fixture")
        self.assertEqual(host["boundary"], "host-only-not-in-candidate")
        self.assertEqual(host["profile_artifact_iu_ids"], ["org.eclipse.swt.fixture"])
        self.assertEqual(host["headers"]["Bundle-License"], "https://example.invalid/EPL")
        self.assertEqual(host["sha256"], hashlib.sha256(self.host_jar.read_bytes()).hexdigest())
        self.assertEqual({row["kind"] for row in host["related_files"]}, {"notice", "native", "nested-jar"})
        self.assertEqual(len(host["related_files"]), 5)
        self.assertEqual(report["root_native_and_notices"][0]["path"], "eclipse.exe")
        self.assertEqual(report["families"]["SWT"]["status"], "present")
        self.assertEqual(report["families"]["Trace Compass"]["status"], "not-observed")
        self.assertFalse(report["redistribution_approved"])

    def test_review_queue_keeps_all_components_pending(self):
        queue = self.collect()["review_queue"]
        self.assertEqual(queue["summary"]["components_pending"], 4)
        self.assertEqual(queue["summary"]["unmatched_artifacts"], 0)
        self.assertEqual(queue["summary"]["metadata_only_units"], 1)
        host = next(r for r in queue["components"] if r["id"] == "org.eclipse.swt.fixture")
        self.assertEqual(host["family"], "SWT")
        self.assertEqual(host["notice_files"], 2)
        self.assertEqual(host["nested_jars"], 1)
        self.assertEqual(host["native_files"], 2)
        self.assertIn("nested-jar-terms-unreviewed", host["review_gaps"])
        self.assertIn("native-terms-and-linkage-unreviewed", host["review_gaps"])
        self.assertTrue(host["licence_declaration_observed"])
        self.assertTrue(all(r["decision"] == "pending" and not r["redistribution_approved"]
                            for r in queue["components"]))

    def test_unmatched_artifact_and_absent_notice_are_review_gaps(self):
        self.units.append(("fixture.missing", "1.0.0", "osgi.bundle", "fixture.missing"))
        self.bundle(self.host_jar, "org.eclipse.swt.fixture", "1.0.0")
        self.write_profile(125)
        queue = self.collect()["review_queue"]
        self.assertEqual(queue["summary"]["unmatched_artifacts"], 1)
        self.assertEqual(queue["profile_artifacts_unmatched"][0]["id"], "fixture.missing")
        host = next(r for r in queue["components"] if r["id"] == "org.eclipse.swt.fixture")
        self.assertIn("no-component-local-notice-file", host["review_gaps"])
        self.assertFalse(host["redistribution_approved"])

    def test_latest_profile_and_ambiguous_generation(self):
        self.write_profile(124, compressed=False)
        self.assertEqual(self.collect()["profile"]["snapshot"], "124.profile")
        self.write_profile(124)
        with self.assertRaisesRegex(ValueError, "Ambiguous"):
            self.collect()

    def test_missing_candidate_and_missing_iu_are_rejected(self):
        candidate = next((self.root / "plugins").glob(audit.WORKBENCH + "core*.jar"))
        value = candidate.read_bytes()
        candidate.unlink()
        with self.assertRaisesRegex(ValueError, "Candidate missing"):
            self.collect()
        candidate.write_bytes(value)
        self.units = [u for u in self.units if u[0] != audit.WORKBENCH + "core"]
        self.write_profile(125)
        with self.assertRaisesRegex(ValueError, "bundle absent"):
            self.collect()

    def test_changed_jar_not_reported_as_exact_bytes(self):
        name = audit.WORKBENCH + "core"
        path = next((self.root / "plugins").glob(name + "*.jar"))
        self.bundle(path, name, self.version, {"extra.txt": b"changed"})
        match = next(m for m in self.collect()["candidate_matches"] if m["id"] == name)
        self.assertFalse(match["jar_bytes_match"])

    def test_host_metadata_rejects_entities_and_duplicate_headers(self):
        with self.assertRaisesRegex(ValueError, "Unsupported XML"):
            audit.safe_xml(b'<!DOCTYPE profile [<!ENTITY x "y">]><profile>&x;</profile>')
        with self.assertRaisesRegex(ValueError, "Duplicate manifest"):
            audit.manifest_headers(b"Bundle-Version: 1.0.0\nBundle-Version: 2.0.0\n")
        self.units.append(self.units[0])
        self.write_profile(125)
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            self.collect()

    def test_budget_and_external_symlink(self):
        with self.assertRaisesRegex(ValueError, "budget"):
            audit.record_file(self.host_jar, [1])
        with self.assertRaisesRegex(ValueError, "limit"):
            import io
            audit.bounded_read(io.BytesIO(b"xx"), limit=1)
        link = self.root / "plugins/linked.jar"
        try:
            link.symlink_to(self.host_jar)
        except (OSError, NotImplementedError):
            self.skipTest("Symlinks unavailable on this runner")
        with self.assertRaisesRegex(ValueError, "Linked installation"):
            self.collect()


if __name__ == "__main__":
    unittest.main()
