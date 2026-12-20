<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S02 — diagnostic classifier input validation

Targeted qualification of REL-05 and HP-05, not full Java engine
qualification. No new rules or feature work.

Baseline main 2eecad09dbd8e6ab6573172f4665c3e3b4c40e65. Reconstructed the two exact Java sources and
verified Git blob identities (REL-05 75470c9499ae420fc6eefa48c8e732d2d6f7e542,
HP-05 34265b530030785613dcd5f74174299b8d4efd29). Reproduced acceptance
of whitespace-only message bodies and embedded Unicode line separators.
The new regression failed against baseline before patching.

Reject blank message bodies, ISO control characters except horizontal
tab, and Unicode line/paragraph separators. Keep ordinary Unicode
compiler quotations and whitespace, recognized warning options and
all existing severity and build policy unchanged. This remains
diagnostic classification, not authenticated compiler evidence.

Executed locally with Java 21.0.12.1: 28/28 new assertions passed.
Patched source and test blobs match locally compiled files:
- REL-05 738a8a0ffd3d3e265df4ef71f050ed49cdc55f62
- HP-05 26be41050bfdaca78ee0f01b704ca92aecef8916
- tests b66db0505f10ac5bc68a58f44e2088eb98a3afca

Compiled a synthetic C fixture using GCC 14.2 with -fanalyzer and
Clang 17 with -Wall -Wextra. Passed actual compiler diagnostic message
bodies through the patched classifiers: one resource leak warning
and two unused-function warnings recognized. No target execution.

Added the regression to the existing core runner. Other classifiers
and the full Java/core/IDE suites still require qualification; this
PR deliberately limits changes to the two locally tested classifiers.
Full checkout remains blocked by DNS. Exact-head CI and native
Eclipse build are unverified. S01 PR #108 was still open when this
independent main-targeted fix was prepared. No gate or settings
changes, no merging, no hardware action. Rollback: revert this commit.
