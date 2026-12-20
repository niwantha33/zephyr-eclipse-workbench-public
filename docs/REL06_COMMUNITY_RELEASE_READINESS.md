<!-- SPDX-License-Identifier: Apache-2.0 -->
# REL06-P10 — Community release preparation

3 December 2026 — preparation record, not a release approval.

The project is a free Apache-2.0 community IDE. Recipients may exercise rights
already granted by the applicable licences. This record is an internal
maintainer checklist for a specific future distribution, not extra terms for
users, commercial certification, or a replacement for existing engineering
gates.

## Observed baseline

Main inspected: `b54c22d98bf3a12a8454a7a34dfa9f036f81fe3c`.
PRs #375 through #379 are merged (GitHub PR metadata). P01–P09 implementation
is merged, but outstanding evidence and rights questions are not cleared.

| Exact-main workflow | Observed result |
|---|---|
| [Development update site](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47098744859) | Failed; package, Windows firmware, three Python jobs and evidence gate failed; fresh Windows p2 provisioning skipped |
| [Java security analysis](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47098744713) | Failed |
| [Secure development checks](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47098744861) | Failed; security gate failed |
| [Build/publish p2](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47098744636) | Build and Windows qualification failed; publisher skipped |

The job summaries expose no failing step for the selected failed jobs.
The package and Java job-log download endpoints returned 404 BlobNotFound.
Root cause is unverified; no source-code failure or account billing diagnosis
is inferred. Check the Actions run annotations and account runner eligibility
before attempting a rerun. Do not bypass jobs or remove required checks.
These observations apply to the stated SHA, not to this document's future PR head.

## Candidate review sequence

| Review item | Required evidence | Present state |
|---|---|---|
| Source rights | [Owner confirmation](REL06_OWNER_CONFIRMATION.md), [source provenance](REL06_SOURCE_PROVENANCE.md); retain upstream terms and exclude unresolved material | Owner declaration outstanding |
| New p2 and CLI packages | Exact-head successful qualification artifacts, SHA-256 of downloaded bytes, source-matched notices and vendor-boundary checks | Earlier inspection exists; no qualified new candidate selected |
| External host tools | [Eclipse](REL06_ECLIPSE_HOST_INVENTORY.md), [managed tools](REL06_MANAGED_TOOL_INVENTORY.md), [vendor boundary](REL06_VENDOR_BOUNDARY.md); distinguish external installation from actual bundled payload | External evidence gaps remain; do not imply redistribution of these tools |
| Firmware | [Firmware evidence](REL06_FIRMWARE_LICENCE_EVIDENCE.md); actual linked content and source/notice obligations when firmware is distributed | No blanket firmware clearance |
| Historical source and releases | [Public readiness](REL06_PUBLIC_READINESS.md); inspect actual history and prior release packages before reopening existing history | Seven of 318 versions sampled; 311 uninspected; historical rights and wider exposure review open |
| Engineering qualification | [CI qualification](CI_QUALIFICATION.md), native installation, security, appropriate release acceptance; hardware evidence separately | Latest observed main failed; physical testing not asserted |
| Owner release decision | Exact reviewed candidate and independent review; explicit scope and decision | Not granted |

For a new package candidate, use a clean checkout at the exact qualified
commit. Run the existing site verifier on its downloaded site artifact (or
exploded site with the existing --site mode), and use the existing CLI
packaging/notice tests. Recompute SHA-256 locally on the exact downloaded
archives. Do not substitute locally rebuilt bytes for the CI candidate or
reuse an earlier candidate's checks. Record the enclosing artifact hash and
inner distributed archive hashes separately. Review source archive contents
and scope too, including any separately shipped firmware or tool packages.
Use the existing historical inventory on the full updates checkout for the
historical review; avoid paid hosted reruns solely to repeat an offline audit.

## Candidate record (copy for each proposed release)

- Exact source commit and tree:
- Qualification run URLs and exact-head conclusions:
- Artifact IDs, filenames, sizes and independently calculated SHA-256:
- Notice and package-boundary evidence:
- Source rights decision and upstream attribution evidence:
- Distribution scope and exclusions (host-only tools/firmware):
- Historical exposure decision (existing history versus separately reviewed snapshot):
- Independent reviewer and date:
- Hardware evidence or explicit not-tested status:
- Maintainer approval, date and authorised publication scope:

Empty fields are unresolved, not passes. A changed source commit or artifact
requires matching new evidence. A separate clean-history source snapshot is
a possible owner decision, not authorisation to delete history or conceal
earlier obligations. No new repository, publication, visibility or workflow
change is made here.

## Release controls

Keep G0 open and the existing publication hold in place. Do not set
`ZEW_PUBLICATION_APPROVED`, publish artifacts, or reopen visibility from
this record. Existing engineering gates and branch protection remain
unchanged. Only the maintainer can approve publication after applicable
rights and exact-candidate qualification review. Hardware testing remains
separate and is not claimed completed.

## Final source readiness follow-up — 3 December 2026

Owner has stated ownership of the project and directed removal of copied/questionable material. That statement is recorded, not expanded into an unprovided per-file employer/client or third-party rights declaration. PRs #381–#386 merged. The exact main `85a94955e2448d5b632db9c17cd4aba22f80a0d9` has 1,034 tracked blobs in a complete tree, zero matches to 17 known retired blobs, no paths matching the queried credential/private-key filename patterns, and root LICENSE, NOTICE and THIRD_PARTY_NOTICES.md. Filename checks do not establish content safety. The repository remains private. All four exact-main push runs failed: [development](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47108291559), [Java security](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47108295444), [p2 publisher](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47108291581), [secure development](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47108292168). Development job summaries show failures with no detailed failing steps. Cause unverified. Existing publication predicates still require public visibility and explicit owner opt-in; live variable values were not inspected.

After preparing the local bare source candidate using the procedure in REL06_PUBLIC_READINESS.md, run:

```text
python scripts/check_clean_source_candidate.py --source <private-checkout> --commit <exact-reviewed-commit> --candidate <isolated-bare-repo> --gitleaks <trusted-local-executable>
````

Use independently obtained Gitleaks 8.30.1 (the same version pinned in security.yml); verify its upstream download independently. The check revalidates exact tree, parentless commit, object store, refs, no remotes and fsck, then runs the scanner with explicit default rules and empty ignore file. It reports only finding count; no raw findings or logs, no installation, no upload. A zero count is not complete clearance. New scanner regression and actual candidate scan are not executed in this session. No change to publication controls or required gates. Historical 311 unsampled versions remain private. Separate repository workflows/URLs and release targets must be reviewed before any push. G0 remains open.
