# SPDX-License-Identifier: Apache-2.0
"""Synthetic Ed25519 fixtures; never sign real project reviews."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

from scripts import review_signoff as gate


@unittest.skipUnless(shutil.which("openssl"), "OpenSSL required for signature fixtures")
class ReviewSignoffTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="zew-review-test-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.openssl = shutil.which("openssl")
        self.private = self.root / "private.pem"
        self.command("genpkey", "-algorithm", "ED25519", "-out", str(self.private))
        public = self.command("pkey", "-in", str(self.private), "-pubout", "-outform", "DER")
        self.trust = {"schema": 1, "reviewers": {"reviewer": public[-32:].hex()}, "revoked_statements": []}
        self.policy = {"profile": "strict"}
        self.report = {"schema": 1, "profile": "strict", "verdict": "BLOCKED",
                       "commit": "a" * 40, "base_commit": "b" * 40,
                       "policy": self.policy, "policy_sha256": gate.digest(gate.canonical(self.policy)),
                       "merge_authorized": False, "flash_authorized": False}
        self.evidence = gate.canonical(self.report)
        self.context = {"schema": 1, "purpose": "merge-review", "repository": "fixture/project",
                        "pull_request": 42, "commit": self.report["commit"], "base_commit": self.report["base_commit"],
                        "policy_sha256": self.report["policy_sha256"], "evidence_sha256": gate.digest(self.evidence),
                        "contributors": ["author", "agent"]}

    def command(self, *args):
        return subprocess.run([self.openssl, *args], check=True, capture_output=True, timeout=15).stdout

    def signed(self, context=None, trust=None, **changes):
        context = self.context if context is None else context
        trust = self.trust if trust is None else trust
        statement = {"schema": 1, "reviewer": "reviewer", "decision": "approve",
                     "issued_at": 100, "expires_at": 200,
                     "context_sha256": gate.digest(gate.canonical(context)),
                     "trust_sha256": gate.digest(gate.canonical(trust))}
        statement.update(changes)
        message = self.root / "message"
        message.write_bytes(gate.DOMAIN + gate.canonical(statement))
        return statement, self.command("pkeyutl", "-sign", "-rawin", "-inkey", str(self.private), "-in", str(message))

    def verify(self, context=None, trust=None, signed=None, evidence=None, now=150, **kwargs):
        context = self.context if context is None else context
        trust = self.trust if trust is None else trust
        statement, signature = signed or self.signed(context, trust)
        return gate.verify(context, trust, statement, signature, self.evidence if evidence is None else evidence,
                           self.openssl, now, **kwargs)

    def test_valid_review_remains_blocked(self):
        result = self.verify()
        self.assertTrue(result["signature_verified"])
        self.assertEqual(result["review_state"], "signed-approval")
        self.assertFalse(result["merge_authorized"])
        self.assertFalse(result["flash_authorized"])
        self.assertEqual(result["verdict"], "BLOCKED")
        self.assertEqual(self.verify(signed=self.signed(decision="reject"))["review_state"], "signed-rejection")

    def test_tampering_and_stale_identity(self):
        signed = self.signed()
        for changed in (dict(self.context, pull_request=43), dict(self.context, commit="c" * 40),
                        dict(self.context, base_commit="d" * 40), dict(self.context, repository="other/project"),
                        dict(self.context, policy_sha256="e" * 64)):
            with self.subTest(changed=changed), self.assertRaises(ValueError):
                self.verify(context=changed, signed=signed)
        with self.assertRaises(ValueError):
            self.verify(signed=(signed[0], bytes([signed[1][0] ^ 1]) + signed[1][1:]))
        with self.assertRaises(ValueError):
            self.verify(signed=(dict(signed[0], decision="reject"), signed[1]))
        with self.assertRaises(ValueError):
            self.verify(signed=signed, evidence=self.evidence + b" ")

    def test_independence_expiry_and_revocation(self):
        with self.assertRaises(ValueError):
            self.verify(context=dict(self.context, contributors=["author", "reviewer"]))
        for now in (99, 200, 201):
            with self.assertRaises(ValueError):
                self.verify(now=now)
        with self.assertRaises(ValueError):
            self.verify(signed=self.signed(expires_at=90000))
        signed = self.signed()
        for trust in ({"schema": 1, "reviewers": {"replacement": "a" * 64}, "revoked_statements": []},
                      dict(self.trust, revoked_statements=[gate.digest(gate.DOMAIN + gate.canonical(signed[0]))]),
                      dict(self.trust, reviewers={"reviewer": "a" * 64})):
            with self.assertRaises(ValueError):
                self.verify(trust=trust, signed=signed)
        with self.assertRaises(ValueError):
            self.verify(trust=dict(self.trust, reviewers={"reviewer": "a" * 64, "alias": "a" * 64}))

    def test_separate_flash_binding(self):
        artifact, build = b"synthetic firmware", b"synthetic build record"
        flash = dict(self.context, purpose="flash-review", artifact_sha256=gate.digest(artifact),
                     build_sha256=gate.digest(build), target_sha256=gate.digest(b"fixture-target"))
        del flash["pull_request"]
        signed = self.signed(flash)
        self.assertEqual(self.verify(context=flash, signed=signed, artifact=artifact, build=build)["purpose"], "flash-review")
        for context, image, record in ((flash, b"changed", build), (flash, artifact, b"changed"),
                                       (dict(flash, target_sha256="f" * 64), artifact, build)):
            with self.assertRaises(ValueError):
                self.verify(context=context, signed=signed, artifact=image, build=record)
        with self.assertRaises(ValueError):
            self.verify(context=flash, signed=self.signed(), artifact=artifact, build=build)
        with self.assertRaises(ValueError):
            self.verify(context=flash, signed=signed)

    def test_nonfinite_json_and_boolean_schema_rejected(self):
        for invalid in (b'{"x":NaN}', b'{"x":Infinity}', b'{"x":-Infinity}'):
            with self.assertRaises(ValueError):
                gate.parse(invalid)
        evidence = gate.canonical(dict(self.report, schema=True))
        with self.assertRaises(ValueError):
            self.verify(context=dict(self.context, evidence_sha256=gate.digest(evidence)), evidence=evidence)

    def test_untrusted_or_malformed_metadata(self):
        with self.assertRaises(ValueError):
            gate.parse(b'{"schema":1,"schema":1}')
        for changes in ({"reviewer": "unknown"}, {"issued_at": True}, {"expires_at": 100}, {"decision": "pass"}, {"extra": 1}):
            with self.assertRaises(ValueError):
                self.verify(signed=self.signed(**changes))
        report = dict(self.report, verdict="PASS", merge_authorized=True)
        evidence = gate.canonical(report)
        with self.assertRaises(ValueError):
            self.verify(context=dict(self.context, evidence_sha256=gate.digest(evidence)), evidence=evidence)


if __name__ == "__main__":
    unittest.main()
