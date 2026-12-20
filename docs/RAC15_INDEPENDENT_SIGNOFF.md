<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-15 — independent sign-off evidence

This is a fail-closed verification increment for R-05, not an enabled
merge or flashing gate. The existing editor sidecars are local review
notes and never independent authorization. The GitHub main branch
endpoint reported protected=false at this increment's inspection.
No repository settings, reviewer accounts, credentials or hardware
operation are changed. See MAIN_BRANCH_POLICY.md for owner-only rollout.

## Trust boundary

Run scripts/review_signoff.py from independently reviewed tooling
outside the candidate checkout. A trusted operator must independently
select a current context, complete contributor identities (including
agents), trust policy and OpenSSL 3 executable; the candidate may not
supply or replace any of those trusted inputs. Keep private signing
keys outside Git, the workspace and the agent's access. Public keys
must be independently enrolled by the owner after confirming distinct
human custody. Key possession is not proof of a human review or
different people behind account labels. No automatic enrollment,
signing, approval or external request. The CLI rejects context/trust/tool
paths resolved inside the supplied candidate workspace, but this is
only a guardrail: an independently controlled caller and execution
environment are required. Trust the operating system, clock, tool
installation, OpenSSL configuration and environment; do not run
candidate-controlled scripts in the trusted review process.

## Context and trust files (schema 1)

The independently obtained context is a JSON object with exactly:
schema (1), purpose (merge-review or flash-review), repository (lowercase
owner/name), commit and base_commit (full Git object IDs), policy_sha256
and evidence_sha256 (lowercase hex), contributors (distinct lowercase
principal labels, including PR authors and all contributing agents).
Merge review adds pull_request (positive integer). Flash review instead
adds artifact_sha256, build_sha256 and target_sha256. Target identity
must be independently established by the operator; no physical target
discovery or hardware communication is performed here. The exact
RAC-14 strict BLOCKED report bytes must match evidence_sha256, commit,
base and canonical policy hash. The verifier does not authenticate
the producer of that report. Flash inputs must match actual image
and build-record bytes; their provenance remains unverified.

The external trust JSON has exactly schema (1), reviewers (mapping
of distinct authorized principal labels to 32-byte lowercase hex
Ed25519 public keys), and revoked_statements (list of lowercase
SHA-256 digests). Never use a candidate-selected trust store.
Duplicate key material across principals is rejected. Any trust change
invalidates previously bound statements; removal of a key and updates
to the revocation list require new reviews under the current trust.
A reviewer whose principal appears in the contributor set is rejected.

## Signed statement

The independent reviewer signs a JSON object with exactly schema (1),
reviewer, context_sha256, trust_sha256, decision (approve or reject),
issued_at and expires_at (UTC Unix seconds, integers). A validity period
cannot exceed 24 hours. Future or expired statements fail. The two
SHA-256 values bind canonical context and trust JSON, using sorted
keys, compact separators and ASCII escaping, with no trailing newline.
The signed bytes are the ASCII domain ZEW-RAC15-REVIEW-V1 followed by
one zero byte and canonical statement JSON. The signature is a separate
raw 64-byte Ed25519 signature. A revocation digest is SHA-256 of those
signed bytes. Use an independently managed signing workflow; the
verifier never creates signatures or accesses private keys.

Example verifier invocation (illustrative paths, replace explicitly):

```sh
python /trusted/tools/review_signoff.py \
  --workspace /candidate/project \
  --context /trusted/review/context.json \
  --trust /trusted/review/trust.json \
  --statement /review/statement.json \
  --signature /review/statement.sig \
  --evidence /review/strict-evidence.json \
  --openssl /usr/bin/openssl
```

For flash-review provide --artifact and --build as well. A valid
signature yields signature_verified true and signed-approval or
signed-rejection. Invalid or missing input yields unverified.
All verdicts remain BLOCKED with exit code 1, merge_authorized false
and flash_authorized false. A signed approval cannot clear required
findings, unknown coverage or missing trusted build evidence. No
automatic merge, flash, GitHub review submission or branch protection
configuration. This verifier is not called by release operations yet;
RAC-16/17 and trusted operator integration must complete the chain,
including live PR head/reviewer state, revocation freshness, exact
artifact/target verification immediately before use and replay control.

## Verification and limitations

Local Python 3.13/OpenSSL 3.5.5 standalone discovery ran all five
synthetic Ed25519 test methods successfully. Cases include valid
approval and rejection, altered signature/decision, repository/PR/
commit/base/policy/evidence mismatch, contributor self-review, future
and expired statements, changed trust and revocation, key aliases,
separate flash review and altered image/build/target. Tests generate
only temporary synthetic private keys; no real review signed.
Tests use the existing tests/tools discovery suite (skip when OpenSSL
is unavailable). This does not qualify the full reactor, Windows
execution, exact-head CI, a trusted signer deployment or physical
flashing. Input sizes bounded, duplicate JSON keys rejected, fixed
argument arrays, no shell execution, temporary public verification
files only. Output does not disclose source or evidence contents.
Rollback: revert RAC-15 commit; no live settings or approvals changed.
