<!-- SPDX-License-Identifier: Apache-2.0 -->
# REL06-P04 — Installed Eclipse host inventory

**Purpose:** identify the installed open-source Eclipse host components and distinguish them from our own packages. External host use is not host redistribution.
See [community licensing policy](LICENSING.md) and [release checklist](LICENSE_AUDIT.md).
**Historical evidence collection — 1 December 2026.**
Baseline main `7faf66b0b3eb8ca4c3a24c7fdd24054d222e772e`. The existing pinned
Eclipse Platform 4.41, CDT 12.6.0 and SimRel repositories and the installed
Linux/Windows qualification procedures are unchanged. This task does not
install Trace Compass, alter a user IDE, introduce new downloads, or bundle
any host component.

## Evidence contract

The audit previously described the declared target and the inspected
Workbench-only candidate. Those are not a resolved installed dependency
inventory. The new offline `scripts/eclipse_host_inventory.py` collects
evidence after the existing installed Linux native smoke and Windows
headless p2 provisioning jobs.

| Evidence | Method | Boundary |
|---|---|---|
| Installed p2 IUs | Read the latest numeric SDKProfile snapshot (.profile or .profile.gz), validate its ID, timestamp and unit count; record exact IU IDs/versions, artifact keys, licence URLs and text hashes | Local self-contained disposable profile only; not p2 history rollback |
| Installed bundles/features | Inspect actual plugins/ and features/ JARs and unpacked directories; capture identity and version from MANIFEST.MF or feature.xml, hashes and size | Filesystem inventory, not a runtime resolved/active OSGi wiring graph |
| Licence evidence | Record declared Bundle-License, Bundle-Vendor, Bundle-DocURL, Eclipse-SourceBundle, licence XML and hashes of about.html, about_files, licence/notice/copyright files | No inferred SPDX expression, legal approval or assertion that a declaration is complete |
| Native content | Hash named native payloads in JARs, directories and immediate installation root, record Bundle-NativeCode | No OS/system dependency graph, JNI linkage or executable execution |
| Workbench candidate | Require the feature and two bundle identities/versions in the profile and filesystem; record exact installed JAR byte matches separately from unpacked feature/directory identity matches | Do not treat a changed JAR or an unpacked feature as byte-identical |
| Host-only components | Distinguish noncandidate host components and other Workbench versions; associate p2 artifact keys with actual component identity | Not an approval to redistribute the host |
| Trace Compass | Report present or not-observed from actual component names | Optional installation remains separately unqualified when absent |

The output includes the exact CI checkout commit, platform and architecture,
relative component paths, p2 profile SHA-256, source project reference URLs,
manifest dependency declarations, notice/native hashes, and explicit
`licence_review: pending` / `redistribution_approved: false`. Source project
URLs are reference pointers, not corresponding-source delivery or a verified
per-version source revision. The report does not contain the licence file
contents, raw profile properties, workspace files, local absolute installation
paths or environment settings. Eclipse metadata can carry arbitrary strings;
only run and retain these reports on approved disposable CI installations.

## Reproduction

Use the same verified, disposable Eclipse and candidate p2 site used by the
existing qualification. Do not point this tool at an arbitrary user install or
shared bundle pool. No Java process, target operation or network request is
performed by the collector.

```sh
python scripts/eclipse_host_inventory.py --eclipse <disposable-eclipse> \
  --site <candidate-p2-site> --commit <40-character-checkout-SHA> \
  --output <new-report.json>
python -m unittest discover -s tests/tools -p test_eclipse_host_inventory.py -v
```

Output must not already exist. The profile parser accepts UTF-8/ASCII XML,
rejects DTD/entity declarations, duplicate identities and ambiguous latest
snapshots. Archive metadata reads, per-file size and cumulative hashed bytes
are bounded. Component paths must stay inside the selected roots; links and
Windows junctions below those roots are refused. Nested JARs are hashed but
not recursively inventoried. The inventory is a single post-provisioning
snapshot; it assumes CI has stopped the installation before inspecting it.

The existing required jobs retain separate JSON artifacts:
`zew-eclipse-host-linux` and `zew-eclipse-host-windows`, seven-day retention.
The existing qualification gate still requires both jobs. Six synthetic
regressions exercise profile selection, missing candidate identities, byte
mismatch, licence/native metadata, duplicate/unsafe XML and size/link checks.
These tests are committed, not locally executed: local GitHub checkout failed
DNS resolution. Exact-head CI and actual artifacts are required before
claiming Windows/Linux inventory evidence.

## Review and closure

1. Download both exact-head CI artifacts and associate them with the workflow
   run and candidate digest; record actual component counts and SHA-256s.
2. Inspect actual per-unit licence/notice bytes and source availability against
   upstream versions, including transitive native/JDK/OS dependencies where
   applicable. Resolve missing/ambiguous declarations and nested JARs.
3. Obtain a separate optional Trace Compass installation inventory with exact
   versions and notices; do not infer its presence or approve its distribution
   from the Workbench integration.
4. Keep host-only components out of the Workbench payload unless separately
   reviewed and authorised. Independently inspect final source/p2/CLI
   distribution inventories and applicable notices.

P04 technical collector proposed; full installed-host licence closure remains
open. No licence text, dependency approval, release permission or gate is
changed. G0 remains open; owner and independent reviewer decide acceptance.
Rollback by reverting this test/evidence increment.

## Exact-main evidence and review queue — 2 December 2026

Successful [main qualification run 46978448442](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/46978448442) at `a4cc574a577e83c94bd080b4bf5b87215fddec00` produced the following observed evidence (counts from job logs; archive digests from GitHub artifact metadata, not independently rehashed):

| Platform | Installed IUs | Components | Artifact ID | Archive SHA-256 |
|---|---:|---:|---|---|
| Linux | 294 | 262 | 15659531697 | `ff8e1e60c9f4daa9ac28bdc40ec3cb8fcc058448cff7a1233eb49660e5a700ae` |
| Windows | 297 | 265 | 15660620676 | `586ee52ec2b6a6368cf005d10147834e9671b7a9ed4535fc4280410667954b56` |

All six prior synthetic collector tests passed in the Linux package job. The archives were not independently opened or reviewed in this increment. Retain the artifact references before expiry. The corresponding publication workflow completed with its publish job skipped; this is not a release approval.

The collector now proposes an additive `review_queue`: one pending decision per installed component, exact identity/digest, most specific known upstream family, associated profile IUs, declaration and notice evidence counts, nested JAR/native gaps, and unmatched profile artifact keys. Metadata-only IUs and root native/notice files are listed separately. Missing local notices or unmatched artifact keys are review prompts, not automatic licence violations; aggregate upstream notices and legitimate p2 binary/configuration artifacts may explain them. All decisions remain pending. No new network calls, host dependencies or publication paths. Two synthetic regression tests added; exact-head CI and human review of actual licence/source bytes required. Trace Compass remains optional and requires a separately installed inventory to establish actual versions and terms. Do not close P04 or G0 based on these counts.

## Current community interpretation

Apply upstream licence conditions to what is actually distributed. Missing evidence is a review item, not proof that an open-source licence prohibits redistribution. This technical record does not impose new terms on recipients. Existing project release checks remain unchanged. [Historical wording and evidence](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/REL06_ECLIPSE_HOST_INVENTORY.md).
