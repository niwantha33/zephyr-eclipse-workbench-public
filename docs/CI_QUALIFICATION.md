# CI qualification and owner review
Baseline: d098bf4e4d6f9b3d0ee1826369823e08df91efcc. Publication, Windows firmware qualification, CodeQL and Pages completed successfully on that SHA. This is development-preview evidence, not physical-device certification.

| Task | Implementation / remaining evidence |
| --- | --- |
| CI-01 | Preserve tested bounded Tycho retry; add exact-input Maven repository cache to packaging and publishing. Verify cold and warm runner behaviour. |
| CI-02 | Run full pre-merge qualification on pushes to main as well as PRs. Confirm exact SHA after approved merge. |
| CI-03 | Decode upstream Java extraction telemetry; fail below 85% for either metric or if evidence is missing. Confirm actual metrics on PR. |
| CI-04 | Owner must enable main protection; currently disabled. A repository workflow cannot enforce review on its own. |
| CI-05 | Keep existing core, native UI, Python and firmware tests; add CI evidence negative/positive tests. Full feature inventory and physical regression still pending. |
| CI-06 | Pin Pages actions and enforce direct action/container pins. Existing package integrity checks retained. Transitive dependency inventory, vulnerability review and licence audit still required. |
| CI-07 | Cache Maven artifacts keyed to dependency inputs; no test removed. Measure cold and warm duration before claiming savings. |
| CI-08 | Add exact-SHA qualification, CodeQL metrics and publication summaries to Actions. Hardware status explicitly not tested; no production approval. |

## Owner-only repository protection
Open Settings → Branches (or Rules → Rulesets). Target main only, require a pull request and one independent approval, dismiss stale approvals, require approval of the latest reviewable push and resolved conversations, require up-to-date branches and the checks `Evidence qualification gate` and `CodeQL (Java)` from GitHub Actions. Disable force pushes and deletions and do not allow bypass, including administrators. Verify the check names on the PR before saving. Do not apply these rules to the updates branch used by the isolated publisher. Ensure an independent reviewer is available: authors cannot approve their own pull requests. Do not merge until settings and exact-head checks are verified.

The Actions summaries are per-run evidence, not an aggregated live product dashboard. Physical hardware needs separate board/firmware/commit-bound evidence. G0 remains open.

## Temporary private development / community release preparation (2 December 2026)

This hold is a maintainer release control, not a restriction on rights already granted by open-source licences. See [community licensing](LICENSING.md).

After PR #363, run 46962586058 passed Linux package and Windows firmware qualification but the isolated staging job failed with unauthenticated Git fetch (exit 128). Private development keeps all existing PR/main build, security and qualification jobs enabled. The version reservation uses a temporary read-only job token to read the existing updates channel without persisting credentials. The p2 publisher, Pages deployment and legacy preview publication on this revision require both an explicitly public repository and repository Actions variable `ZEW_PUBLICATION_APPROVED=true` (unset/false by default). Do not set this variable until REL-06 and owner release approval; G0 stays open and no release is approved by a skipped publisher. Existing immutable releases are untouched. Older branches/tags and queued runs can retain earlier workflow definitions; owner must disable obsolete publication workflows/cancel queued publication runs if necessary and review existing Pages/release visibility separately. Resume only from a reviewed current revision after clearance; do not remove exact-SHA, archive or Windows gates.

## Private SAST licence remediation (2 December 2026)

The CodeQL CLI is not licensed for ordinary private-repository CI without applicable GitHub Code Security rights (https://github.com/github/codeql-cli-binaries/blob/main/LICENSE.md). Private visibility selects Opengrep v1.33.1 (LGPL-2.1; https://github.com/opengrep/opengrep/tree/v1.33.1), as an external CI-only scanner. Linux x86_64 binary digest is pinned from the upstream release (https://github.com/opengrep/opengrep/releases/tag/v1.33.1); no binary or upstream rule pack is bundled. The independently authored Workbench rules are Apache-2.0. No remote rules, paid service, or scanner result upload is required. Every tracked Java/Python source file is explicitly targeted; scanner failures, missing coverage, fixture failure and findings block the applicable check. Scanner version/rule count and file coverage are reported without source snippets. The historical required check names remain stable for branch protection, but private passes explicitly mean Opengrep, not CodeQL. Public CodeQL analysis, Java telemetry thresholds, other qualification gates and publication hold remain in place. Unknown visibility fails. This limited initial ruleset does not provide equivalent CodeQL analysis or prove security; review findings and expand coverage before release. Exact-head CI and independent review remain required. GitHub Actions runner usage may still be subject to account limits. No legal approval or G0 closure.
