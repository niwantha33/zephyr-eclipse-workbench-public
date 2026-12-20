<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-17 — qualification and release boundary

Status: qualification candidate, NOT qualified. Source baseline main
6e346f214c00f51dcc6bd9f4e6726dcec0da702f (2026-12-08), includes RAC-16.
All prior increments are present in main. This increment does not close
G0, authorize releases, enable branch protection or permit automatic
merge or flashing. Owner-only merge and physical testing are unchanged.

## Corrections and regression additions

The headless adapter now labels preprocessing, known unsupported lexical
forms, unbalanced delimiters, unterminated comments/literals and oversized
lines as partial-observation. Exact finding-cap boundaries are reported
as potentially truncated because upstream rules also cap their results.
Findings remain visible. These conservative checks do not prove parsing
coverage for other files, and may over-report uncertainty (including
ordinary include directives). The Python protocol and Studio recognize
the new state; strict evaluation remains blocked. The Studio can show
more than 256 observed source paths including skipped inputs, up to its
existing overall JSON and per-array budgets; excessive reports are
still rejected rather than silently dropping paths. Nonfinite JSON
and boolean schema versions are rejected by the review verifier.

Added scripts/test_rac17_roundtrip.py to the existing Java core test
runner after compilation. A real temporary Git repository contains C
conditional code, C++ unsafe API use, a size-limited source and weakened
.zew-rules. The test drives the actual CLI and Java engine, verifies the
exact committed snapshot rather than dirty/untracked content, checks
strict/advisory exit semantics, suppression and downgrade evidence,
stale HEAD and absent trusted evidence, and imports the actual JSON
into the same Java model used by the Studio. No fake engine results
are used in this round trip. Run on both existing Linux and Windows
core test jobs; no new dependencies or CI permissions. No source
compilation for Zephyr targets is implied by these host fixtures.

## Acceptance matrix

| Evidence area | Status / test |
| --- | --- |
| Known lexical scope and cap boundaries | 26/26 standalone Java 21 checks passed locally; new helper/test blob identities match locally compiled sources |
| Strict policy/config bypass, stale HEAD, incomplete coverage | Real CLI round-trip and existing protocol tests wired; execution pending |
| C/C++ findings and exact committed bytes | Real Git/Java/CLI/Studio round-trip wired; execution pending |
| Provenance missing/stale/unknown and licence evidence | Existing RAC-12/13 fixtures; full-suite execution pending |
| Independent signed review, self-review, tampering, expiry, revocation, altered firmware/build/target | Existing RAC-15 synthetic signature fixtures; new malformed JSON cases added; exact-head execution pending |
| Native Eclipse navigation and imported review | Existing RAC-16 model and installed-workbench smoke; full visual/navigation qualification pending |
| Windows/Linux managed builds and representative Zephyr applications | Existing release matrix plus owner qualification required; not established by host fixtures |
| Actual GitHub approval/required-check enforcement | NOT ACTIVE: main branch endpoint reports protected=false; separate trusted identities and owner configuration required |
| Physical firmware authorization and hardware testing | NOT ACTIVE / not tested; owner-only controlled qualification required |

At baseline inspection the GitHub check-runs endpoint reported 16 failed
checks, including package, security and Evidence qualification, and two
skipped publication/provisioning checks. The failure cause is not
established by these summaries. Do not equate any previous billing
problem with proof of current failure cause. Local full checkout failed
with "Could not resolve host: github.com". The locally available JDK
21.0.12.1 compiled and ran the isolated new helper/tests; no local
full reactor, full CI, native Eclipse or end-to-end pass is claimed.

## Owner deployment checklist (still open)

1. Obtain passing exact-head Linux/Windows test and native UI evidence.
   Inspect failures and rerun the real regression matrix after fixing
   the cause; do not bypass CI.
2. Provide independently produced build/configuration/translation-unit
   coverage and complete legal/provenance evidence; strict still
   blocks on missing trusted coverage. Approving a blocked report
   cannot override these blockers.
3. Arrange separate authorized human reviewer and agent identities,
   an independently controlled verification environment, current
   trust/revocation state, and trusted CI on exact PR head/base.
   Validate stale, dismissed, replayed and self-review rejection.
4. Owner configures and tests supported GitHub rulesets on a disposable
   branch, not main; verify required check identity and owner merge
   authority. No permission/visibility changes by this PR.
5. Owner integrates artifact/build/target verification immediately
   before an explicitly authorized physical flash; test stale artifact,
   disconnected/changed target, cancellation and replay. No physical
   testing by agents.

Rollback: revert RAC-17 commit. Existing release gates, provenance
inventory, policy floors, local review and owner controls remain.
Roadmap implementation progress is not a qualification percentage.
