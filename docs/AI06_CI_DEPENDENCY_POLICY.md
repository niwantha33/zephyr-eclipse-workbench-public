<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P06 — automated AI dependency review checks

The separate AI dependency evidence workflow runs on every pull request
and push to main, and can be dispatched explicitly. It uses the existing
pinned checkout action, Git and Python standard library; no AI runtime
or new third-party scanner is installed. Existing qualification gates,
branch protection and release decisions are unchanged.

The initial ai/dependency-review.json register is empty. No AI dependency
is currently enabled for managed default acquisition, and none is
approved for distribution. The register is a policy evidence input,
not the acquisition manifest or a signed approval. Actual P04
installation still requires its independent exact manifest and review.

Each register record contains a unique id, kind (host-wheel,
target-source, model, dataset, template or vendor-pack), version,
scope (optional-external or local-cpu-build-use), review (pending or
approved-build-use), managed_default (boolean) and
distribution_approved=false. Unknown optional, unshipped components
remain review items and do not by themselves fail the core source
check. Vendor packs must be optional external.

A managed default requires an exact artifact filename, SHA-256, supported
upstream URL, CPU-only independent review, mandatory_fees=false,
reviewer/date, review_evidence_sha256, obligations and source_availability
statements, a recognised licence expression, and applicable nonempty
notice snapshots under ai/notices with exact SHA-256. Target archives
also require the exact commit and matching approved upstream codeload
path. The initial managed-default licence allowlist is conservative
and deliberately limited to simple permissive expressions. Other
expressions require independent policy review rather than automatic
exclusion from open-source use. Accelerator-associated names are
excluded from the default CPU path; names alone cannot prove absence
of accelerator code. The human reviewer must inspect actual dependencies
and native payloads. A changed managed identity, licence, notice or
obligation cannot reuse the previous review evidence digest.

The check reads the exact committed Git tree and verifies the register
and applicable notices against Git blobs. Only the register, README
and registered notice snapshots are allowed under ai/. Report additions,
removals and changes relative to the locally available exact base
commit. Source outside ai/ remains subject to existing project policy.
The existing p2 vendor boundary and CLI packager now also reject
recognised model, data, wheel and pack suffixes, designated AI payload
directories, the local register and selected model magic bytes in
actual archive members. Existing packaging checks still run.

Run locally after committing the candidate:

    python scripts/ai_ci_policy.py --base <exact-local-base-commit>
    python -m unittest discover -s tests/tools -p test_ai_ci_policy.py

The result AI_POLICY_CHECKED is not a claim of licence compliance.
This is a bounded file/metadata policy check, not a full source scanner,
SBOM validator or proof of dependency closure. It does not verify
upstream archive bytes, independent review authenticity, every possible
embedded model representation, native runtime or firmware linkage.
The exact evidence digest is a reviewer-supplied reference; retain and
inspect the actual evidence separately. Never publish private evidence
or unresolved AI payloads. Existing REL-06 notices and release
qualification remain applicable.

Seven regression tests are committed, not executed in this session.
Native packaging, exact-head CI and independent review remain pending.
No automatic merge or release.
