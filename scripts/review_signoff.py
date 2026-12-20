#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Verify R-05 review evidence, never execute a merge or flash operation."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
import time

MAX_JSON = 16 * 1024 * 1024
MAX_ARTIFACT = 128 * 1024 * 1024
MAX_VALIDITY = 86400
HEX64 = re.compile(r"[0-9a-f]{64}\Z")
OID = re.compile(r"(?:[0-9a-f]{40}|[0-9a-f]{64})\Z")
PRINCIPAL = re.compile(r"[a-z0-9][a-z0-9_.-]{0,63}\Z")
DOMAIN = b"ZEW-RAC15-REVIEW-V1\0"


def canonical(value):
    return json.dumps(value, sort_keys=True, ensure_ascii=True,
                      separators=(",", ":"), allow_nan=False).encode("ascii")


def digest(value):
    return hashlib.sha256(value).hexdigest()


def unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate-json-key")
        result[key] = value
    return result


def read_bytes(path, limit):
    with path.open("rb") as stream:
        data = stream.read(limit + 1)
    if len(data) > limit:
        raise ValueError("input-size-limit")
    return data


def reject_constant(value):
    raise ValueError("nonfinite-json-number")


def parse(data):
    return json.loads(data.decode("utf-8"), object_pairs_hook=unique,
                      parse_constant=reject_constant)


def match(pattern, value):
    return isinstance(value, str) and pattern.fullmatch(value) is not None


def fields(value, names):
    if not isinstance(value, dict) or set(value) != set(names.split()) or type(value.get("schema")) is not int or value["schema"] != 1:
        raise ValueError("invalid-schema")


def validate_context(context):
    common = "schema purpose repository commit base_commit policy_sha256 evidence_sha256 contributors"
    purpose = context.get("purpose") if isinstance(context, dict) else None
    if purpose == "merge-review":
        fields(context, common + " pull_request")
        if type(context["pull_request"]) is not int or not 1 <= context["pull_request"] <= 2**31 - 1:
            raise ValueError("invalid-pr-number")
    elif purpose == "flash-review":
        fields(context, common + " artifact_sha256 build_sha256 target_sha256")
        if not all(match(HEX64, context[key]) for key in ("artifact_sha256", "build_sha256", "target_sha256")):
            raise ValueError("invalid-flash-binding")
    else:
        raise ValueError("invalid-purpose")
    if not match(re.compile(r"[a-z0-9_.-]{1,100}/[a-z0-9_.-]{1,100}\Z"), context["repository"]):
        raise ValueError("invalid-repository")
    if not all(match(OID, context[key]) for key in ("commit", "base_commit")):
        raise ValueError("invalid-commit")
    if not all(match(HEX64, context[key]) for key in ("policy_sha256", "evidence_sha256")):
        raise ValueError("invalid-evidence-identity")
    contributors = context["contributors"]
    if (not isinstance(contributors, list) or not 1 <= len(contributors) <= 256
            or not all(match(PRINCIPAL, item) for item in contributors)
            or len(set(contributors)) != len(contributors)):
        raise ValueError("invalid-contributor-set")


def validate_trust(trust):
    fields(trust, "schema reviewers revoked_statements")
    reviewers, revoked = trust["reviewers"], trust["revoked_statements"]
    if (not isinstance(reviewers, dict) or not 1 <= len(reviewers) <= 128
            or not all(match(PRINCIPAL, name) and match(HEX64, key) for name, key in reviewers.items())
            or len(set(reviewers.values())) != len(reviewers)):
        raise ValueError("invalid-reviewer-trust")
    if (not isinstance(revoked, list) or len(revoked) > 4096
            or not all(match(HEX64, item) for item in revoked)
            or len(set(revoked)) != len(revoked)):
        raise ValueError("invalid-revocation-list")


def bind_report(context, evidence):
    if digest(evidence) != context["evidence_sha256"]:
        raise ValueError("evidence-changed")
    report = parse(evidence)
    if (not isinstance(report, dict) or type(report.get("schema")) is not int
            or report.get("schema") != 1
            or report.get("profile") != "strict" or report.get("verdict") != "BLOCKED"
            or report.get("commit") != context["commit"] or report.get("base_commit") != context["base_commit"]
            or report.get("policy_sha256") != context["policy_sha256"]
            or not isinstance(report.get("policy"), dict)
            or digest(canonical(report["policy"])) != context["policy_sha256"]
            or report.get("merge_authorized") is not False or report.get("flash_authorized") is not False):
        raise ValueError("report-binding-mismatch")


def verify_ed25519(openssl, key, payload, signature):
    # Fixed RFC 8410 SubjectPublicKeyInfo encoding for a 32-byte Ed25519 public key.
    with tempfile.TemporaryDirectory(prefix="zew-review-") as temp:
        folder = Path(temp)
        public = folder / "public.der"
        message = folder / "message"
        sig = folder / "signature"
        public.write_bytes(bytes.fromhex("302a300506032b6570032100" + key))
        message.write_bytes(payload)
        sig.write_bytes(signature)
        result = subprocess.run([str(openssl), "pkeyutl", "-verify", "-rawin", "-pubin",
                                 "-keyform", "DER", "-inkey", str(public), "-in", str(message),
                                 "-sigfile", str(sig)], capture_output=True, timeout=15, check=False)
        return result.returncode == 0


def verify(context, trust, statement, signature, evidence, openssl, now,
           artifact=None, build=None):
    validate_context(context)
    validate_trust(trust)
    bind_report(context, evidence)
    fields(statement, "schema reviewer context_sha256 trust_sha256 decision issued_at expires_at")
    reviewer = statement["reviewer"]
    if not match(PRINCIPAL, reviewer) or reviewer not in trust["reviewers"] or reviewer in context["contributors"]:
        raise ValueError("reviewer-not-independent-or-trusted")
    if statement["context_sha256"] != digest(canonical(context)) or statement["trust_sha256"] != digest(canonical(trust)):
        raise ValueError("review-context-or-trust-changed")
    start, end = statement["issued_at"], statement["expires_at"]
    if (type(start) is not int or type(end) is not int or not 0 <= start <= now < end
            or end - start > MAX_VALIDITY):
        raise ValueError("review-expired-or-invalid-time")
    if statement["decision"] not in ("approve", "reject") or len(signature) != 64:
        raise ValueError("invalid-decision-or-signature")
    payload = DOMAIN + canonical(statement)
    if digest(payload) in trust["revoked_statements"]:
        raise ValueError("review-revoked")
    if context["purpose"] == "flash-review":
        if artifact is None or build is None or digest(artifact) != context["artifact_sha256"] or digest(build) != context["build_sha256"]:
            raise ValueError("firmware-or-build-changed")
    elif artifact is not None or build is not None:
        raise ValueError("unexpected-flash-input")
    if not verify_ed25519(openssl, trust["reviewers"][reviewer], payload, signature):
        raise ValueError("signature-invalid")
    return {"schema": 1, "rule": "R-05", "signature_verified": True,
            "review_state": "signed-approval" if statement["decision"] == "approve" else "signed-rejection",
            "purpose": context["purpose"], "context_sha256": statement["context_sha256"],
            "commit": context["commit"], "base_commit": context["base_commit"],
            "policy_sha256": context["policy_sha256"], "evidence_sha256": context["evidence_sha256"],
            "statement_sha256": digest(payload), "trust_sha256": statement["trust_sha256"],
            "reviewer": reviewer, "expires_at": end, "merge_authorized": False,
            "flash_authorized": False, "verdict": "BLOCKED",
            "blockers": ["trusted-build-and-coverage-not-established", "operation-enforcement-not-configured"]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("workspace", "context", "trust", "statement", "signature", "evidence", "openssl"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--artifact", type=Path)
    parser.add_argument("--build", type=Path)
    args = parser.parse_args()
    try:
        workspace = args.workspace.resolve(strict=True)
        # External context/trust/tool are selected by the trusted operator, never by the PR.
        for path in (args.context, args.trust, args.openssl):
            if path.resolve(strict=True).is_relative_to(workspace):
                raise ValueError("trusted-input-inside-candidate-workspace")
        openssl = args.openssl.resolve(strict=True)
        result = verify(parse(read_bytes(args.context, 65536)), parse(read_bytes(args.trust, 1048576)),
                        parse(read_bytes(args.statement, 8192)), read_bytes(args.signature, 64),
                        read_bytes(args.evidence, MAX_JSON), openssl, int(time.time()),
                        read_bytes(args.artifact, MAX_ARTIFACT) if args.artifact else None,
                        read_bytes(args.build, MAX_JSON) if args.build else None)
    except (ValueError, KeyError, TypeError, RecursionError, OSError, subprocess.SubprocessError):
        result = {"schema": 1, "rule": "R-05", "signature_verified": False,
                  "review_state": "unverified", "merge_authorized": False, "flash_authorized": False,
                  "verdict": "BLOCKED", "blockers": ["review-evidence-invalid-or-unavailable"]}
    print(json.dumps(result, indent=2, sort_keys=True))
    return 1  # Review evidence is not an operation authorization.


if __name__ == "__main__":
    raise SystemExit(main())
