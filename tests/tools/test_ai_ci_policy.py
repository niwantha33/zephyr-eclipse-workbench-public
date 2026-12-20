# SPDX-License-Identifier: Apache-2.0
import hashlib
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import ai_ci_policy as policy


class AIPolicyTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        (self.root / "ai/notices").mkdir(parents=True)
        self.doc = {"schema": 1, "kind": "ai-dependency-review-register", "records": []}

    def approved(self):
        raw = b"synthetic licence fixture"
        path = "ai/notices/example.txt"
        (self.root / path).write_bytes(raw)
        return {"id": "example", "kind": "host-wheel", "version": "1.0",
                "artifact": "example-1.0-py3-none-any.whl",
                "url": "https://files.pythonhosted.org/packages/example-1.0-py3-none-any.whl",
                "sha256": "a" * 64, "scope": "local-cpu-build-use",
                "review": "approved-build-use", "managed_default": True,
                "distribution_approved": False, "cpu_only_reviewed": True,
                "mandatory_fees": False, "licence_expression": "MIT",
                "reviewer": "synthetic reviewer", "review_date": "2026-12-05",
                "obligations": "retain applicable notices",
                "source_availability": "synthetic source statement",
                "review_evidence_sha256": "b" * 64,
                "notices": [{"path": path, "sha256": hashlib.sha256(raw).hexdigest()}]}

    def test_empty_baseline_and_optional_unknown(self):
        self.assertEqual(policy.validate_register(self.doc, self.root)["default_candidates"], [])
        self.doc["records"] = [{"id": "candidate", "kind": "model", "version": "unselected",
                                "scope": "optional-external", "review": "pending",
                                "managed_default": False, "distribution_approved": False}]
        result = policy.validate_register(self.doc, self.root)
        self.assertEqual(result["optional_nondefault"], ["candidate"])
        self.assertEqual(result["default_candidates"], [])

    def test_reviewed_default_and_bad_evidence(self):
        row = self.approved()
        self.doc["records"] = [row]
        self.assertEqual(policy.validate_register(self.doc, self.root)["default_candidates"], ["example"])
        for field, value in (("review", "pending"), ("licence_expression", "NOASSERTION"),
                             ("mandatory_fees", True), ("cpu_only_reviewed", False),
                             ("sha256", "bad"), ("source_availability", ""),
                             ("obligations", ""), ("notices", []),
                             ("distribution_approved", True), ("id", "nvidia-cuda"),
                             ("url", "https://example.invalid/example.whl"),
                             ("artifact", "different.whl")):
            self.doc["records"] = [dict(row, **{field: value})]
            with self.subTest(field=field), self.assertRaises(ValueError):
                policy.validate_register(self.doc, self.root)

    def test_notice_bytes_changed(self):
        self.doc["records"] = [self.approved()]
        (self.root / "ai/notices/example.txt").write_bytes(b"changed")
        with self.assertRaises(ValueError):
            policy.validate_register(self.doc, self.root)

    def test_dependency_change_detection(self):
        row = self.approved()
        before = {"records": [row, dict(row, id="removed")]}
        with self.assertRaises(ValueError):
            policy.changes(before, {"records": [dict(row, sha256="c" * 64)]})
        after = {"records": [dict(row, sha256="c" * 64, review_evidence_sha256="d" * 64),
                             dict(row, id="added")]}
        self.assertEqual(policy.changes(before, after),
                         {"added": ["added"], "removed": ["removed"], "changed": ["example"]})

    def test_unregistered_ai_file_or_missing_notice(self):
        def blob(raw):
            return "100644", "blob", hashlib.sha1(b"blob " + str(len(raw)).encode() + b"\0" + raw).hexdigest()
        raw = json.dumps(self.doc).encode()
        (self.root / policy.REGISTER).write_bytes(raw)
        rows = {policy.REGISTER: blob(raw)}
        summary = policy.validate_register(self.doc, self.root)
        self.assertEqual(policy.check_tree(self.root, rows, self.doc, summary), self.doc)
        rows["ai/model.pte"] = blob(b"fixture")
        with self.assertRaises(ValueError):
            policy.check_tree(self.root, rows, self.doc, summary)

    def test_exact_git_checkout_and_unregistered_commit(self):
        def command(*args):
            subprocess.run(["git", "-C", str(self.root), *args], check=True,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        command("init")
        command("config", "core.autocrlf", "false")
        path = self.root / policy.REGISTER
        path.write_text(json.dumps(self.doc), encoding="utf-8")
        command("add", "ai")
        command("-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                "-c", "commit.gpgsign=false", "commit", "-m", "fixture")
        self.assertEqual(policy.audit(self.root)["status"], "AI_POLICY_CHECKED")
        path.write_text(json.dumps(self.doc, indent=2), encoding="utf-8")
        with self.assertRaises(ValueError):
            policy.audit(self.root)

    def test_packaged_payload_and_signature_rejected(self):
        for name, raw in (("models/model.pte", b"fixture"), ("external/runtime.whl", b"fixture"),
                          ("ai-models/weights.dat", b"fixture"), ("opaque.dat", b"GGUFfixture"),
                          ("opaque2.dat", b"xxxxTFL3fixture"), ("dependency-review.json", b"{}")):
            stream = io.BytesIO()
            with zipfile.ZipFile(stream, "w") as archive:
                archive.writestr(name, raw)
            with zipfile.ZipFile(stream) as archive, self.subTest(name=name), self.assertRaises(ValueError):
                policy.reject_packaged_ai(archive, "fixture")
        stream = io.BytesIO()
        with zipfile.ZipFile(stream, "w") as archive:
            archive.writestr("scripts/ai_helper.py", b"# original source")
        with zipfile.ZipFile(stream) as archive:
            policy.reject_packaged_ai(archive, "fixture")


if __name__ == "__main__":
    unittest.main()
