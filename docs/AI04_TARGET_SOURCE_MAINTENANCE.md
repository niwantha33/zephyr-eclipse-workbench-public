<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P04 — target source staging and reversible AI maintenance

This increment adds optional, independently reviewed target runtime
source archive acquisition, plus reversible whole-root maintenance
for the AI host environment and target archive staging directories.
It does not change existing managed Zephyr versions or their SDKs.

## Target archive staging

Run from a trusted checkout and independent review Python, using
the selected source-prepared Zephyr root and its managed Python/Git.

Prepare an independent reviewed JSON manifest:
- schema: 1; kind: ai-reviewed-target-manifest;
- release, sdk_candidate, zephyr_commit, manifest_sha256: exact selected
  source-prepared identity and candidate SDK;
- scope: local-cpu-build-use; reviewer and review_date;
- archives: a list of distinct candidate runtime records. Each contains
  name, exact 40-character lowercase Git commit, url, exact size in
  bytes, SHA-256, review=approved-build-use, mandatory_fees=false,
  cpu_only_reviewed=true, rationale and license_files (path and SHA-256
  records, relative to the archive's single top-level directory).

Only the named ExecuTorch, CMSIS-NN, CMSIS-DSP and TensorFlow Lite
Micro upstream GitHub repositories and their exact commit codeload
tar.gz URLs are supported. An independent reviewer must obtain and
verify the exact archive identity, inspect its complete contents
and applicable notices, assess provenance and compatibility, and
record the decision. Do not treat these fields as signed proof or
automated licence approval. No upstream artifact is approved here.

    python scripts/ai_target_source_stage.py --source-root <root> --python <managed-python> --git <managed-git> --destination <new-absolute-root> --manifest <reviewed.json>

Review the plan and repeat with --execute --approve-plan <plan-sha256>.
The plan is bound to the selected Zephyr commit, frozen manifest and
review manifest. Downloads are exclusive and exact-size/hash checked.
Archives are inspected without extraction or executing code; unsafe
paths, duplicate members, symlinks, hard links and special files are
refused. Bounds: 512 MiB compressed, 4 GiB expanded and 200,000 members
per archive. Applicable notice hashes must match. Upstream archives
containing unsupported entries require separate review; no bypass.

The receipt SOURCE_ARCHIVES_STAGED_ONLY does not mean a usable
runtime installation. Archive-to-commit provenance is an independent
review obligation; GitHub archives do not supply complete submodule
closure. No extraction, target build integration, source patching,
submodule acquisition, inference, firmware or hardware qualification
is performed. A separate reviewed integration plan must address
exact compatibility and complete dependency closure before any
runtime can be built. No redistribution is approved.

## Reversible uninstall / restore

The following backend handles only independent AI roots reserved by
the host installer or target staging command. Stop the installer,
IDE, AI Python processes, builds and every other writer first.
Run from independent trusted Python and checkout, not from the
root being moved. Prepare an explicit complete known-reference
inventory with schema 1, complete_known_inventory=true, scope
(nonempty list of descriptions), unresolved=[], active_jobs=[] and
references (list of project/path-list records, with absolute paths).
This is owner-provided evidence, not automatic machine-wide discovery.
Any known overlapping project reference blocks quarantine.

    python scripts/ai_environment_maintenance.py plan --root <AI-root> --references <references.json> --output <new-plan.json>

Review the complete inventory and returned digest.

    python scripts/ai_environment_maintenance.py quarantine --record <plan.json> --confirm-plan <digest> --offline-maintenance

The root is moved into a fresh sibling quarantine directory with
an immutable-by-convention receipt; no payload is deleted. Restore
only to the exact original, absent path:

    python scripts/ai_environment_maintenance.py restore --record <quarantine-receipt.json> --confirm-plan <digest> --offline-maintenance

Restore rechecks ownership, bytes and reference inventory. Existing
destinations, changed references, unexpected root members, embedded
Eclipse projects, unsupported links or mounted members (Linux) are
refused. Linux uses the existing atomic no-replace rename; Windows
uses native no-overwrite rename and the existing regular-file
inventory. File content integrity is checked; this is not an ACL,
extended attribute or adversarial filesystem security attestation.
Neither implementation purges payloads. Reinstallation is a separate
fresh reviewed install at the original path after quarantine. Roots
with incomplete ownership records require manual investigation.
No reference migration or automatic cleanup occurs.

Seven regression tests are added for archive evidence, refusal
paths and native reversible maintenance fixtures. Test execution,
real upstream acquisitions, complete runtime integration and native
acceptance remain required. Existing release and qualification gates
are unchanged.
