<!-- SPDX-License-Identifier: Apache-2.0 -->
# REL-06 — Public repository readiness

**3 December 2026. Current decision: keep private.** The community IDE remains free, Apache-2.0, with separate upstream licences. Commercial-grade refers to quality, not a paid product. This document distinguishes reopening source history from publishing new packages. No source-history rewrite, deletion, visibility change or release is authorised by this record.

## Evidence actually inspected

- Main: `4a88aead00f54f79560bd9c9b3ecb31b33712606`, including merged #375, #376 and #377. The owner-confirmation checklist and pyserial upstream notice are present. The existing publication hold is unchanged.
- The GitHub comparison API reported that `d2c48a94439da9318e62511edc875833e412cbc4` is an ancestor of main (111 commits ahead, zero behind). Both recursive trees were complete. Thirteen known historical paths have been removed or replaced; the earlier blobs remain reachable from main. See [exact identities](public-history-review.json).
- The branch listing was paged: 100 + 100 + 16 = 216 branch tips before creation of this audit branch. One tag, v0.1.21-preview.1, was observed through git refs/tags. No full scan of all those refs, PR refs, issue/PR attachments or retained Actions logs is asserted.
- Updates branch is still `03aceb021c162f7a7fc9ebe9b39dc80d3ca34b95`. Its 318 retained versions are not all inspected.

### Historical SVD comparison

Read the actual four old fixture texts and referenced upstream XML. Compared complete register blocks after normalising CRLF and inter-element whitespace; compared embedded licenseText after CR removal and trimming.

| Historical file | Upstream observation | Remaining question |
|---|---|---|
| STM32F103 | BCR1 block matches modm-io/cmsis-svd-stm32 blob 42e761bc67d40ffbece950c772cfd8e1ef23826d; pinned mirror revision e79021accd49bf19bd0b16065f5471fb073ff3ac declares Apache-2.0 in README and LICENSE.md blob 007a5d519e1063c0ba3031aeeb61b1f2c225fa | Official ST source grant/notice chain not independently verified; XML header itself has no licenseText |
| ATSAMD21G18A | CTRLA block and embedded 2018 Microchip Apache-2.0 notice match EmbeddedNim/svd2nim blob f20cca2154c1b18147cc58b81558b51cb9604f7d; observed mirror revision e116d6319df269e479a8f834cd04372b56375f68 | Official DFP and applicable additional notices not checked; mirror repository MIT licence does not replace the XML's Apache terms |
| nRF52840 | Pinned official nrfx blob 739949b39ab286ece4cd6c54919d70238dc1a957; complete BSD-3-Clause licenseText and CODEPAGESIZE match | OUT block now matches after selecting its one retained PIN0 field (follow-up below); full historical-file review remains separate |
| RP2040 | Pinned official pico-sdk blob 4c4e249ca06f6c5750c7bf5d3dd40eeb7ecab24e; CS block and short BSD-3-Clause declaration match | Establish that full BSD notice accompanied the relevant old distributions |

Sources: [STM32 mirror](https://github.com/modm-io/cmsis-svd-stm32/tree/e79021accd49bf19bd0b16065f5471fb073ff3ac), [SAMD21 mirror](https://github.com/EmbeddedNim/svd2nim/blob/e116d6319df269e479a8f834cd04372b56375f68/tests/ATSAMD21G18A.svd), [Nordic](https://github.com/nordicsemi/nrfx/blob/5822caf07442042310103c391dd91cbcaaaa1beb/bsp/stable/mdk/nrf52/nrf52840/nrf52840.svd), [RP2040](https://github.com/raspberrypi/pico-sdk/blob/079c6f39023649b154152db30f1d781e884879bc/src/rp2040/hardware_regs/RP2040.svd). Positive matches provide provenance evidence, not blanket clearance; these four files stay removed from the current tree.

### Actual retained October preview

Retrieved the repository's binary ZIP as base64 from the exact updates commit; decoded 472,600 bytes. Computed SHA-256 `c3f136023ace85432e54a95691ffadad92abcafaab7fe26e9d827a40788a1e65`, matching the GitHub release asset metadata and retained checksum file. Git blob 56921c97bdd338d7695c4637ae7efb39855e80f5. Decompressed all eight outer members and all five inner JARs, verified uncompressed lengths and CRC32. All eight member SHA-256 values match the historical channel_snapshot in release-provenance.json. This is the retained copy, not a separately downloaded GitHub release asset.

| Product JAR | Non-directory members | License | Dedicated notices | Python cache members |
|---|---:|---|---|---:|
| Feature | 3 | LICENSE | Not observed | 0 |
| Core | 44 | LICENSE | Not observed | 0 |
| UI | 109 | LICENSE | Not observed | 10 |

All three LICENSE byte hashes equal 074e6e32c86a4c0ef8b3ed25b721ca23aca83df277cd88106ef7177c354615ff. No queried vendor/native extensions or PE/ELF signatures were observed in those JARs. No claim of complete licence obligations is inferred from that check. Cache members are in tools/__pycache__ (nine) and tools/rtos_analysis/__pycache__ (one). Current #376 package reinspection in #377 established zero caches and scoped notices; it did not retroactively change these old bytes. Historical cache presence is a packaging defect, not by itself a licence violation.

## Remaining decisions before reopening the existing repository

1. Maintainer confirms the original contributions and rights to release them, including any AI-assisted contributions, employer/client obligations, confidentiality and all third-party material. See [specific declaration](REL06_OWNER_CONFIRMATION.md). The ten identified integration files and nine replacements remain under review; Git author fields alone are insufficient. If a specific file is not shareable, replace/exclude it.
2. Review the exact historical objects, including all versions of removed/replaced files, all reachable refs, sensitive information and licences. Check release/tag archives, the updates channel, public-facing PR/issue text/attachments and retained artifacts/logs. Do not assume a local clone includes all GitHub surfaces.
3. Finish historical archive inspection locally using the existing read-only inventory. Confirm actual obligations against contents; missing a separate NOTICE filename is not automatically a licence violation. If unresolved historical distributions cannot be shared again, keep the existing repository private and consider a separate reviewed clean-history source repository. Do not simply delete branches or force-push; that does not ensure PR refs, forks, cached objects or prior copies disappear. Any destructive remediation requires a separately approved plan.
4. Record exact reviewed candidate, reviewer, evidence, known exclusions and explicit maintainer decision. Do not enable automatic publication as part of source visibility change. Existing engineering gates remain unchanged; CI billing does not establish or prevent legal rights.

A clean-history source repository can avoid republishing the existing repository's unresolved history and old update artifacts. It does not establish ownership of current source or erase earlier public distribution. Retain original copyright and licence notices, commit attribution where applicable and provenance references; do not represent others' work as original. No new repository has been created.

## Offline review (no hosted CI charges)

For a complete local mirror, obtain the authorised private remote with normal Git credentials (do not put credentials in command lines or evidence). Run the read-only history script from a separate reviewed source checkout:

```text
python scripts/public_history_inventory.py --repo <local-mirror> --output history-review.json
python scripts/historical_release_inventory.py --root <checkout-with-updates-ref> --output historical-release-inventory.json
```

The first utility checks exact known blob reachability from local refs (including renamed copies) and reports current main matches. It is not a secret scanner, a complete historical content/notice inventory, or a legal decision. Use an ordinary local checkout for the second utility, which reads the root LICENSE. Optionally supply an independently downloaded preview ZIP using --release-archive. The historical audit script already exists; its full 318-version run and local Git mirror are not available in this connector session. The new utility is not wired into required CI. No hosted workflow rerun was requested.

## 3 December follow-up: sampled historical product packages

The complete, untruncated updates tree at `03aceb021c162f7a7fc9ebe9b39dc80d3ca34b95` contains 318 version directories and 2,544 version files. Every version has exactly the expected eight paths. Six additional versions were selected to span the retained history (including a fixed 1980 qualifier, several intermediate versions, the largest UI JAR and the final channel version). The qualifier is a build identifier, not a claim that anything was released in 1980.

All 18 product JARs were retrieved as base64, decoded, and every member decompressed with size and CRC32 verification. Returned Git blob identities and byte lengths matched the tree listing. Each contains a LICENSE member; no dedicated NOTICE or THIRD_PARTY_NOTICES filename and no queried vendor/native extension or PE/ELF signature were observed. These checks do not establish that all licence text and attribution requirements were met. Exact object identities and member counts are in [historical-package-samples.json](historical-package-samples.json).

| Version | UI cache members | Paths still subject to source review |
|---|---:|---|
| 0.1.14.198002010000 | 6 | None of the queried paths |
| 0.1.21.20261030205748 | 13 | graphics, timeline |
| 0.1.21.20261106165501 | 28 | graphics, timeline |
| 0.1.21.20261124074242 | 48 | graphics, timeline, quick-help |
| 0.1.21.20261201200334 | 50 | graphics, timeline, quick-help, hardware-ui |
| 0.1.21.20261202130230 | 0 | graphics, timeline, quick-help, hardware-ui |

The 1 December largest UI archive contains 50 cache members. The last retained 2 December channel version contains zero, but still has the old review-target paths and no dedicated notice filenames. Those older archives are not retroactively fixed by #375–#377. The October preview examined in #378 is a different version. Thus seven of 318 versions have had their three product JARs opened; 311 remain uninspected. The six new samples do not include their two metadata JARs or xz contents. No old package was modified, deleted or republished.

The local historical inventory now adds exact Git source-blob identity matches (including renamed members), SHA-256 and path evidence for review-target resources, and notice-file hashes. It distinguishes a path match from a byte match; neither proves rights. Run on a complete local checkout with the updates commit fetched, without paid hosted runners. A synthetic regression test covers a renamed exact old blob and a modified resource at the original path. Full 318-version run remains outstanding.

### Nordic historical source comparison resolved

Read the full pinned official nrfx XML at commit 5822caf07442042310103c391dd91cbcaaaa1beb, blob 739949b39ab286ece4cd6c54919d70238dc1a957. The old CODEPAGESIZE register matches. The previously non-matching OUT register has only PIN0; removing the other 31 fields from the unique upstream OUT register makes the complete register block match after CRLF and inter-element whitespace normalization. The full embedded BSD-3-Clause notice matched in the earlier comparison. This establishes the observed register derivation and explains the prior mismatch, not all historical file versions or compliance for unrelated material.

The official ST STM32CubeF1 additional terms identify CMSIS Device as Apache-2.0 ([ST terms](https://www.st.com/content/ccc/resource/legal/legal_agreement/additional_license_terms/group0/50/e3/28/10/05/5a/49/ae/additional-license-terms-for-stm32cubef1/files/additional-license-terms-for-stm32cubef1.html/jcr%3Acontent/translations/en.additional-license-terms-for-stm32cubef1.html)). This does not establish the licence chain of the specific historic SVD in a separate mirror. The [official Microchip pack catalogue](https://packs.download.microchip.com/) and [SAMD21 pack listing](https://www.keil.arm.com/packs/samd21_dfp-microchip/overview/) confirm the pack family/version 3.8.270, but the original historical DFP bytes were not obtained (local external DNS unavailable). Do not infer the exact historical SVD grant from these listings. All four former SVD excerpts remain excluded from current source.

## 3 December source-minimisation follow-up

PR #381 removed the two previously retained BSD SVD excerpts. The derived ADC overlay is replaced in the candidate by a new internal-supply diagnostic. The exact historical object review register now includes all three former blobs, while preserving the earlier 13-object observation and baseline. No history was rewritten; a fresh full-ref scan is still required. Prior licences and attribution are retained.

The historical trace patcher blob is also recorded in the exact-object register. Its embedded upstream anchor/replacement snippets were replaced in the current candidate by a local-source edit recipe, with unchanged expected generated outputs. The old blob remains in history; retain attribution.


## 3 December — isolated source candidate preparation

Observed main `3d0dbe7632e82b85d708dbfe13e414e1fd662fdf` (1,032 tracked blobs, complete tree); none of the 17 exact retired blobs occur in its current tree. GitHub branch pages contained 100 + 100 + 24 = 224 branch tips; one tag and one release with five assets; updates remains at the historical 318-version snapshot. Existing history is NOT cleared. Do not make this existing repository public on that basis.

For the separate local candidate, use the new script from a reviewed source checkout, with your exact reviewed commit and your chosen Git author identity:

```text
python scripts/prepare_clean_source_repository.py --source <private-local-checkout> --commit <exact-reviewed-commit> --destination <new-local-bare-repo> --author-name <name> --author-email <email>
```

It copies only the committed tree and blob objects, retains licence/notice files and records the original source commit in the new root commit. It rejects known retired blob IDs anywhere in the tree, symlinks/submodules and unsupported entries, refuses existing destinations, verifies a single parentless commit, exact tree equality, object closure, a single main ref, no remote and Git fsck. No tags, old commits, updates branch, working-tree edits, untracked files, GitHub release assets, repository settings or credentials are copied. A failure may leave an incomplete local destination; do not use it. No remote or publication action exists in the script. Source ownership, current-content secret scanning, private links/configuration and fresh CI remain separate review requirements. A new repository will require separately reviewed workflows, settings and publication targets before any push. Retain all required upstream attribution; do not claim prior public copies are erased. No historical branches, release assets or old commits were deleted.
