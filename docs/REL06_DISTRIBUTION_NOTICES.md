<!-- SPDX-License-Identifier: Apache-2.0 -->
# REL06-P03 — Distribution notices and attribution verification

**Purpose:** include licence and attribution information so recipients can freely share the Workbench under its applicable licences.
See [community licensing policy](LICENSING.md) and [release checklist](LICENSE_AUDIT.md).
**Historical implementation evidence — 1 December 2026.** Branch cut from main `8ce3fff2ec79257c0ec09ecaabb5dee20ee920b4`. Owner decision: retain Apache-2.0; exclude vendor files with unverified sharing rights. No change to existing grants, upstream notices, dependency approvals or release settings.

## Evidence and scope

The REL-06 inspected p2 and CLI artifacts included LICENSE files but no dedicated attribution document. Their historical inventory remains unchanged. The new package contract is:

| Distribution | Required member paths | Checked source |
|---|---|---|
| Feature JAR | LICENSE, THIRD_PARTY_NOTICES.md | root LICENSE; feature notice |
| Core JAR | LICENSE, THIRD_PARTY_NOTICES.md | root LICENSE; core notice (Quick Help references and SVD catalogue boundary) |
| UI JAR | LICENSE, THIRD_PARTY_NOTICES.md, tools/setup-licences.txt | root LICENSE; UI notice (host, TI references, trace XML, managed tools); original setup record |
| CLI pyz | LICENSE, THIRD_PARTY_NOTICES.md | root LICENSE; notices/cli/THIRD_PARTY_NOTICES.md (external semantic tools) |
| Source tree | THIRD_PARTY_NOTICES.md index, existing per-file notices, RP2040 complete upstream BSD terms | repository paths; pinned pico-sdk revision 079c6f39023649b154152db30f1d781e884879bc |

The three PDE build.properties include the corresponding notice. The root source-tree index does not imply that the source-only vendor fixtures or ADC example are packaged as binaries. The complete Raspberry Pi upstream LICENSE.TXT is retained in tests/fixtures/svd-vendors/LICENSE-RP2040.txt; its exact content also appears in the separate P02 branch. Existing fixture copyright and SPDX notices remain intact. P03 is independent of P02's removal of uncleared mirror excerpts.

## Validation

The existing `python scripts/verify_site.py` checks notices inside all three JARs in the update-site archive; `--site` verifies the exploded site used by the isolated publisher. `python scripts/package_cli.py --output <new-file.pyz>` checks the CLI notice before returning a digest. A verification failure removes the newly created CLI file under the existing cleanup contract. The ZIP/JAR member checks are offline, bounded for notice reads, reject duplicate/case-ambiguous members and compare against the checked-out exact source. CLI text uses its established deterministic LF normalization. The existing package integrity and runtime tests are retained.

Focused test command (from repo root):

```sh
python -m unittest discover -s tests/tools -p test_distribution_notices.py -v
```

Six tests passed locally on 1 December against byte-identical copies of the committed helper (Git blob 83bd1a572acdc2794f814fc71d97b1d2deaf06c5) and tests (d7d564bc66fab779f68f811b6d543d5a1cc7d920). Tests exercise all four scopes, missing/duplicate/case aliases, same-size alterations, wrong scopes, empty/oversized sources and CLI normalization. Existing deterministic CLI integration test also asserts actual notice inclusion. A local checkout could not be fetched (GitHub DNS resolution failure), so full integration and rebuilt package verification await exact-head CI. No local Tycho or Windows test pass claimed.

After CI, download the exact-head p2 and CLI artifacts, record SHA-256 and enumerate their notice member paths and hashes. Confirm that the notice content matches the scoped source and that no unreviewed upstream payload has been added. Record the independent reviewer/date. Use the existing artifact retention and qualification procedures.

## Outstanding review

- Review every third-party source/asset origin and original copyright notice, including current source-only fixtures, icons, referenced pin data, Quick Help and Trace Compass analysis XML; preserve upstream NOTICE texts if applicable. P02 and P03 do not clear unverified material.
- Resolve actual installed Eclipse/CDT/Equinox/SWT/p2/Trace Compass bundles, Python/SDK/toolchain dependency graphs and linked firmware (P04/P05/P06). Collect exact upstream licence, notice and source-availability evidence where distribution is contemplated. Links and external build-use records are not corresponding-source delivery or permission to redistribute.
- Inspect historical release artifacts and source archives separately. G0 remains open, legal and owner review required. No release publication or automated merge. Rollback by reverting this PR; assess loss of the new notice controls before shipping.

This is a packaging inclusion and integrity check, not a general licence scanner, ownership determination or legal opinion.

## Current community interpretation

Apply upstream licence conditions to what is actually distributed. Missing evidence is a review item, not proof that an open-source licence prohibits redistribution. This technical record does not impose new terms on recipients. Existing project release checks remain unchanged. [Historical wording and evidence](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/REL06_DISTRIBUTION_NOTICES.md).

## 3 December source minimisation follow-up

The two licensed Nordic/RP2040 SVD subsets are no longer present in the current source tree. Their historical attribution and complete RP2040 notice remain; the current committed device-data policy prohibits vendor SVD/DFP files. No change to package notice checks or runtime dependency handling.
