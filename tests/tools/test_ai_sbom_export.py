# SPDX-License-Identifier: Apache-2.0
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

REPO = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO))
sys.path.insert(0, str(REPO / "scripts"))
import ai_sbom_export as sbom


def digest(data):
    return hashlib.sha256(data).hexdigest()


def report(kind, status, **fields):
    return {"schema": 1, "kind": kind, "status": status, "release": "v4.5.0",
            "licence_approved": False, **fields}


def host_report():
    def row(name):
        return {"artifact": {"name": name, "version": "1.0",
                            "file": name + "-1.0-py3-none-any.whl", "sha256": "a" * 64},
                "notices": [{"path": "LICENSE", "sha256": digest(b"synthetic terms")}],
                "declared_license_expression": "MIT"}
    return report("ai-host-wheel-evidence", "REVIEW_REQUIRED", rows=[row("core"), row("helper")],
                  dependency_graph={"edges": [{"from": "@root", "to": "core"},
                                               {"from": "core", "to": "helper"}]})


class SbomTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        self.output = self.root / "export"

    def test_host_packages_and_relationships_are_candidate_only(self):
        packages, relations, _ = sbom.host_export(host_report())
        doc = sbom.document("host", packages, relations, "a" * 64)
        self.assertEqual(doc["spdxVersion"], "SPDX-2.3")
        self.assertEqual(len(doc["packages"]), 2)
        self.assertTrue(all(p["licenseDeclared"] == p["licenseConcluded"] == "NOASSERTION"
                            for p in packages))
        self.assertEqual([r["relationshipType"] for r in doc["relationships"]].count("DEPENDS_ON"), 1)

    def test_west_membership_is_not_a_link_dependency(self):
        r = report("ai-source-licence-evidence", "PARTIAL_SOURCE_GRAPH",
                   nodes=[{"id": "zephyr", "scope": "zephyr-source", "commit": "a" * 40,
                           "evidence": None},
                          {"id": "west:core", "scope": "west-membership", "commit": "b" * 40,
                           "evidence": None}],
                   edges=[{"from": "zephyr", "to": "west:core", "kind": "west-membership"}])
        packages, relations, notices = sbom.source_export(r)
        self.assertEqual(len(packages), 2)
        self.assertEqual(relations, [])
        self.assertEqual(notices, [])

    def test_notice_bundle_exact_bytes_missing_and_no_overwrite(self):
        notice_root = self.root / "notices"
        notice_root.mkdir()
        sha = digest(b"synthetic terms")
        (notice_root / sha).write_bytes(b"synthetic terms")
        receipt = sbom.export("host", host_report(), self.output, notice_root=notice_root)
        self.assertEqual(receipt["missing_notice_snapshots"], 0)
        self.assertFalse(receipt["complete_sbom"])
        self.assertFalse(receipt["licence_approved"])
        self.assertEqual((self.output / "notice-by-sha256" / sha).read_bytes(), b"synthetic terms")
        with self.assertRaises(ValueError):
            sbom.export("host", host_report(), self.output, notice_root=notice_root)
        missing = sbom.export("host", host_report(), self.root / "missing")
        self.assertEqual(missing["missing_notice_snapshots"], 2)

    def test_notice_tampering_blocks_export(self):
        notice_root = self.root / "notices"
        notice_root.mkdir()
        (notice_root / digest(b"synthetic terms")).write_bytes(b"modified")
        with self.assertRaises(ValueError):
            sbom.export("host", host_report(), self.output, notice_root=notice_root)
        self.assertFalse(self.output.exists())

    def test_release_exact_outer_artifact(self):
        artifact_root = self.root / "artifacts"
        artifact_root.mkdir()
        path = artifact_root / "candidate.zip"
        path.write_bytes(b"synthetic bytes")
        r = {"schema": 1, "kind": "ai-workbench-release-artifacts", "source_commit": "a" * 40,
             "artifacts": [{"path": path.name, "size": path.stat().st_size,
                            "sha256": digest(path.read_bytes())}]}
        receipt = sbom.export("release", r, self.output, artifact_root=artifact_root)
        self.assertFalse(receipt["complete_sbom"])
        doc = json.loads((self.output / "candidate.spdx.json").read_bytes())
        self.assertIn("nested contents not inventoried", doc["packages"][0]["comment"])
        path.write_bytes(b"other")
        with self.assertRaises(ValueError):
            sbom.export("release", r, self.root / "changed", artifact_root=artifact_root)

    def test_firmware_preserves_upstream_bytes_without_claiming_linkage(self):
        build = self.root / "build"
        (build / "zephyr").mkdir(parents=True)
        (build / "spdx").mkdir()
        elf = b"synthetic elf"
        (build / "zephyr/zephyr.elf").write_bytes(elf)
        raw = b"SPDXVersion: SPDX-2.3\n"
        (build / "spdx/build.spdx").write_bytes(raw)
        r = report("ai-asset-provenance-evidence", "REVIEW_REQUIRED",
                   assets=[{"id": "firmware", "kind": "firmware", "size": len(elf),
                            "sha256": digest(elf), "licence_evidence": []}])
        upstream = {"images": [{"documents": [{"document": "build", "state": "observed",
                     "format": "spdx2", "provenance": {"sha256": digest(raw)}}]}]}
        with patch("zew_evidence.spdx.inspect_build", return_value=upstream), patch(
                "zew_evidence.link_audit.audit", return_value={"status": "fixture"}):
            receipt = sbom.export("firmware", r, self.output, artifact_root=build)
            self.assertEqual(receipt["upstream_documents"], 1)
            self.assertFalse(receipt["complete_sbom"])
            self.assertEqual((self.output / "upstream-spdx/build.spdx").read_bytes(), raw)
            self.assertFalse((self.output / "candidate.spdx.json").exists())
            observed = json.loads((self.output / "firmware-observation.json").read_bytes())
            self.assertFalse(observed["upstream_bound_to_elf"])
            self.assertFalse(observed["linked_inputs_complete"])
            (build / "zephyr/zephyr.elf").write_bytes(b"changed")
            with self.assertRaises(ValueError):
                sbom.export("firmware", r, self.root / "changed", artifact_root=build)

    def test_bad_report_and_dangling_relationship_refused(self):
        r = host_report()
        r["licence_approved"] = True
        with self.assertRaises(ValueError):
            sbom.host_export(r)
        r = host_report()
        r["dependency_graph"]["edges"][1]["to"] = "unknown"
        with self.assertRaises(KeyError):
            sbom.host_export(r)


if __name__ == "__main__":
    unittest.main()
