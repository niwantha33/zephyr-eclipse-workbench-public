<!-- SPDX-License-Identifier: Apache-2.0 -->
# 1.3.0 source exposure review — 17 December 2026

Observed community main `5f8cfd0ca778ae2b046ec18874846022433cff4a`, tree `dbc9dee7f85b6efc249b7a91c0618b4cf74c2df1`; compared with snapshot root `103260c842e2`. Both GitHub recursive tree responses were complete. This is a private review record, not authorization to publish.

| Check | Observed result |
| --- | --- |
| Current and snapshot-root tracked files | 1,422 and 1,036 |
| Credential/key/local-directory/capture filename triage | No matches in either tree; not a content scan |
| SVD, pack, native binary and archive filename triage | No matches in either tree; not an archive-content or rights determination |
| Nonregular entries | None in either tree |
| Previously retired source blobs (17) | None present in either tree |
| Pending rights worksheet entries | All 20 exact blobs still present in both trees; owner rights unverified |
| Root, core, UI, feature LICENSE and scoped notices | Present; Apache-2.0 LICENSE blob identical in both trees; candidate package bytes not inspected |
| Community branch inventory | 159 branch tips observed across two pages; not a full history scan |
| Community tags and GitHub releases | None returned by matching-ref and releases APIs |

Targeted code search identified redundant personal display-name data in three files. This change removes the duplicate name field from the rights worksheet and provenance ledger (retains author account, original commit and URL), and uses the public account for About attribution. No copyright or upstream licence notice is removed. A third-party email embedded in the upstream MIT copyright notice remains unchanged. Tests cover the data-minimization contract. Historical objects, Git commit metadata, PR and issue surfaces, attachments, retained workflow logs and cached copies remain outside the completed content review.

## Release decision

Do not make the existing repository public while the full exposure and ownership reviews are open. The source rights worksheet is not a legal declaration; the 20 items require evidence of authority from the actual rights holders, or exclusion from a separately reviewed source snapshot. Excluding a current file alone does not erase earlier commits. Do not rewrite or delete repository history as a substitute for a separate, authorized migration. The old repository stays private and is outside this candidate review. Preserve upstream notices and attribution in any new snapshot.

The existing Gitleaks and full-history privacy checks were not executed in this connector session. A historical zero-finding scan does not qualify the current candidate. Re-run existing scanners on a complete authorized mirror with all exposed refs, and separately inspect GitHub-only surfaces and exact release artifacts. Independent review, rights-holder evidence and final publication approval remain open. No publication control has been changed.
