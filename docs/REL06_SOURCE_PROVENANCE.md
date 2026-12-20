<!-- SPDX-License-Identifier: Apache-2.0 -->
# REL06-P02 — Source ownership, licence and provenance review

**Purpose:** keep upstream credits and known source origins, and replace specific material whose sharing rights cannot be established.
See [community licensing policy](LICENSING.md) and [release checklist](LICENSE_AUDIT.md).
**Historical source inventory — 1 December 2026.** Owner direction: retain Apache-2.0, and do not bundle vendor material with unverified sharing rights; use independently authored alternatives where feasible. Never replace actual hardware descriptions with invented runtime register maps.

## Evidence baseline

Current main at task start: `d2c48a94439da9318e62511edc875833e412cbc4`, Git tree `27a9839e7064829f70f7b795a4065120fd4b249c`. The complete recursive Git tree returned **982 tracked non-directory entries**, not truncated. No symlink or submodule entries were returned. This is the baseline before the changes in this PR, not a count of its final tree.

| Area | Tracked entries |
|---|---:|
| plugins | 415 |
| tests | 272 |
| docs | 163 |
| zew_evidence | 38 |
| scripts | 32 |
| examples | 21 |
| .github | 13 |
| firmware | 8 |
| features | 5 |
| releng | 3 |
| schemas | 1 |
| Root files | 11 |
| Total | 982 |

The baseline contained six SVD files, no tracked .pack, .pdsc, native executable, wheel or SDK archive under those extensions, and two PNG icons plus a marketing SVG. Extensions are a triage aid, not proof of content. The root and feature/core/UI licence files and example RTOS licence share Git blob `137069b823873b8bcf42979bcf8e9371052d26a2` (Apache-2.0). No root licence change is proposed.

## Remediation of specific source exceptions

| Historical path removed from the candidate tree | Exact former blob | Replacement / reason |
|---|---|---|
| tests/fixtures/vendor-svd/stm32f103.svd | 2b149e2ab0fce8bb89c0768fbd3349b8cc280e1f | Unpinned mirror; independently authored synthetic parser and PDSC test |
| tests/fixtures/vendor-svd/atsamd21g18a.svd | 9000f84f9163be3a639dcce44a1ae08b3a1a3da5 | Unverified mirror chain; synthetic parser and identity test |
| tests/fixtures/vendor-svd/nrf52840.svd | 67a6f3ea1ec091a6311e6be15bd6d6e0477e27cc | Redundant unpinned subset; use synthetic tests and the separate pinned BSD fixture |
| tests/fixtures/vendor-svd/rp2040.svd | 07413bcc4d27b6b4c08c7ff40e100b2032a71423 | Redundant unpinned subset; use synthetic tests and the separate pinned BSD fixture |

The existing Nordic and RP2040 files in `tests/fixtures/svd-vendors/` retain their exact blob IDs and original notices. Direct comparison against the two source commits recorded in that directory's README confirmed all 3 Nordic and 4 RP2040 selected peripheral element substrings and both embedded licenceText elements matched after CRLF normalization and trimming outer whitespace. The RP2040 licenceText is a short declaration, so the complete pinned upstream LICENSE.TXT is included beside it. No claim that uninspected vendor packs are cleared. These genuine subsets are offline parser inputs, not product payloads. The replacement test generates explicitly fictional registers only under a temporary test directory; it checks exact identifiers, wrong-device rejection, address arithmetic, field enums, derivedFrom and PDSC selection. It is **not** evidence of authentic STM32 or SAMD21 XML compatibility. Their real-device qualification remains pending using lawfully obtained local files. No runtime parser, discovery, target commands or package licence changes. Historical commits and distributed copies remain as they were; this PR does not rewrite history.

## Whole-tree evidence and repeatable review

`docs/source-provenance-ledger.json` binds the known exceptions and source/asset review gaps to exact Git object IDs (including historical removed paths). It is not a blanket declaration of ownership. The per-file review record identifies source, origin, declared licence, disposition and scope; unknown entries remain unreviewed. Review the derived Nordic ADC overlay separately (preserved copyright), icon/marketing assets, TI pin-data references, Trace Compass XML, Quick Help and experimental Zephyr patch material. Complete contributor/employment and third-party source rights still require human evidence.

Run from the repository checkout:

```sh
python scripts/source_provenance.py --check-device-data > source-provenance.json
```

The script reads the committed HEAD tree, not the dirty worktree, author emails, or untracked local source. It enumerates every tracked object path, type, size and Git identity, including submodules and symlinks if introduced; hashes eligible blob bytes with SHA-256 and inspects bounded initial header lines for SPDX-like declarations and copyright markers. Blobs above 2 MiB and gitlinks are explicitly not inspected; the batch is limited to 64 MiB of blob bytes. Missing declarations are not evidence of no licence. Observed SPDX labels are neither validated licence expressions nor ownership proof. The report carries the exact scanned commit, matching or stale ledger records, absent historical records, unknown status counts and policy violations. No file content or contributor contact data is emitted. Source/ownership review still needs a human per-file decision with supporting source/notice evidence, reviewer and date. Do not automatically label a whole directory original or approved.

The existing required package job generates and retains this JSON as the `zew-source-provenance` CI artifact; retention seven days. It rejects unreviewed committed device-data paths (SVD/PDSC/pack extensions) except the two exact documented offline fixtures; a changed blob requires explicit ledger review. The matching RP2040 full notice is required when that fixture is retained. This is a narrowly scoped path/identity policy, not a general content-based detector for disguised device files, copied code, archives or IP misuse. CI is not an ownership or legal determination. Keep existing package, security, installation and hardware gates. New scanner tests run in the established tests/tools discovery suite; actual candidate CI required.

## Remaining closure

- Confirm all 982 baseline entries and new candidate entries against source rights, individual derivation, copyright, modification notices and independent review. Git metadata is not ownership proof.
- Complete asset/firmware/third-party notice, contributor and employment review, installed dependency and actual linked firmware audit in P02/P03/P04/P05/P06. Any unresolved vendor data must be excluded or replaced with independently authored data, never re-labelled as original vendor content.
- Owner decision to retain Apache-2.0 recorded; no licence text, existing rights, production publication or visibility change. The existing project release decision remains separate.
- Revert this PR to roll back the technical changes only after assessing the reintroduced historical fixture risk. Do not reintroduce unverified material in a distributed candidate.

Evidence: [baseline Git tree](https://api.github.com/repos/niwantha33/zephyr-eclipse-workbench/git/trees/27a9839e7064829f70f7b795a4065120fd4b249c?recursive=1), [fixture source links](../tests/fixtures/svd-vendors/README.md), [audit](LICENSE_AUDIT.md), [machine-readable ledger](source-provenance-ledger.json).

## Current community interpretation

Apply upstream licence conditions to what is actually distributed. Missing evidence is a review item, not proof that an open-source licence prohibits redistribution. This technical record does not impose new terms on recipients. Existing project release checks remain unchanged. [Historical wording and evidence](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/REL06_SOURCE_PROVENANCE.md).

## 3 December owner-directed source minimisation

The two previously documented BSD vendor SVD excerpts were removed despite their verified licences. Historical attribution and upstream BSD notice remain. The committed device-data policy now rejects all listed device-data suffixes, even previously allowlisted exact blobs. Original synthetic tests replace the removed fixtures. Runtime discovery of external vendor files is unchanged. The prior statements above describe historical snapshots. No history rewrite or claim of full source rights clearance.

## 3 December ADC source replacement

The Nordic-derived ADC overlay was removed from the current source tree by replacing its contents with a new single-channel internal VDD diagnostic. Historical copyright and upstream source identity remain recorded in THIRD_PARTY_NOTICES.md and the ledger. The replacement uses the pinned installed Zephyr bindings, not copied vendor sample text. The 12-bit ADC configuration, gain, reference, acquisition time and logical channel were checked against the pinned source interfaces. Actual exact-head firmware compilation and physical verification remain pending.


## FINAL-01B community snapshot reconciliation — 12 December 2026

Read the complete recursive Git tree of community main `223ce887a768ae0f5c1be41329f12c5d06eb28a1` (1,409 non-tree entries), and the community snapshot root `103260c842e2` (1,036 non-tree entries). Neither response was truncated. Compared all 17 historical retired blob IDs in [public-history-review.json](public-history-review.json) against all paths in both trees: **zero matches** in either tree, including renamed copies of those exact bytes. No listed device-data suffix, symlink or gitlink was observed in the current tree. Root LICENSE, NOTICE and THIRD_PARTY_NOTICES.md are present in both trees with matching Git blob identities. This is an object/extension comparison, not a content scan or whole-history audit.

Of 27 ledger rows, six retired SVD paths are absent, 20 present paths originally matched, and one present path was stale: firmware/trace/zephyr44/README.md. Compared old full blob `4eed910b681d66bd069740fa5cd42e4a6671bb46` from the legacy repository against current `24417c8f077b05c11dfebc61a5480ed6f6dac821`: two documentation lines changed, describing input/output Git blob checks and clarifying upstream source attribution. Refreshed only this record while retaining the historical identity and unresolved rights status. After reconciliation 21 of 21 present ledger paths match; 1,388 current tree entries were outside this focused ledger, not individually cleared. The six removed paths and their original records remain preserved as history.

The exact-file [maintainer review worksheet](REL06_OWNER_CONFIRMATION.md#final-01b--exact-file-maintainer-review-worksheet-12-december-2026) now covers all 20 outstanding items (10 integration files and 10 replacement items including the ADC overlay). The remaining present ledger entry is the documented BSD notice; its presence is not approval of any broader distribution. Observed Apache-2.0 declarations: apply_pinned_backend.py, both experimental .conf files, both tracing_backend_zew C files, zew_trace_frame.c, zew_trace_frame.h, and hardware-studio/package.html (eight files). The firmware README and Trace Compass XML did not show an SPDX declaration in the inspected initial lines. These are observations only, not a grant or licence change. The experimental firmware notices identify five pinned upstream Zephyr files; the current patch recipe obtains upstream source locally, with SEGGER RTT outside the Workbench distribution. No blanket clearance of code, XML, data or assets is asserted.

Remaining: receive item-specific maintainer confirmations, review remaining source and all community refs/history and exposed surfaces, independently review exact candidate content, and inspect actual packaged notices and payload. No source or licence text, runtime behaviour or publication gate was changed. No Git history was rewritten. The old repository's retained versions remain separate. Source rights and release approval remain open.
