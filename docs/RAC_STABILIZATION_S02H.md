<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S02h — provenance and configuration integration

Baseline main aac9e5b58e27d6424fd417e329f4f3498e04c34f. No new rule, dependency, severity policy,
merge authority or feature.

## Reproduced defects

The local provenance range model could overflow signed line indices,
including replacing the last representable line, and could exceed its
500-range cap by splitting a recorded range. Noncanonical empty edit
intervals could also shift the wrong ranges. Normalize empty intervals,
validate the new extent and surviving shifted extents before committing
an edit, and compute tail indices in long arithmetic. After merging,
enforce the existing range cap. Excess ranges are discarded and therefore
read as UNKNOWN, not assigned a fabricated origin. This can lose a prior
label when the cap is reached; local sign-off is not authenticated review
or permission to merge/flash. R-04 continues to report unknown origins.
Do not infer safety from absent local findings.

The config loader silently accepted nonpositive versions. Reject these
as invalid, warn, retain the previous valid version and continue loading
valid settings. The registry also threw NullPointerException for a retired
ID with no replacement, although its documented contract allows this.
Use an immutable defensive map supporting null replacement values while
rejecting null IDs. Retirement and active-rule policies remain unchanged.

## Executed targeted qualification

Linux JDK 21.0.12.1. Full checkout still fails GitHub DNS resolution.
Reconstructed and hash-verified the complete 11-rule executable source
engine and its relevant shared classes from the exact baseline, without
stubs. This is a targeted compilation of the source engine, not the
whole Maven reactor or all of tests/core. Earlier pending stabilization
PRs #112, #114, #115 and #116 are not included in this baseline.

- ProvenanceBoundaryTests: original maximum-line replacement threw
  IllegalArgumentException. Patched 14/14 checks passed (overflow,
  cap, deletion/replacement, normalized insertion, ordering, R-04).
- EngineConfigIntegrationTests: five failures with the original
  loader/registry. Patched 20/20 checks passed against the actual 11
  source rules (version handling, retired IDs, immutability, severity,
  rule exclusions, finding order/locations, warning propagation,
  provenance, deterministic scan, catalogue/source distinction).
- Both suites executed together after the final three source patches.
  Tested blob identities match uploaded files:
  CodeProvenance 409e683cbb003f7527eb44c30f2f451e9deaa127,
  CodeRuleRegistry a40856f56f3ff40ab7b805afdfa53dcc2284c8a5,
  CodeRuleConfigLoader 86ae9246e21cabde315f68300501b1f73f4ffb29,
  provenance test 1a93884aad885508b17268dac7e333b37f9606bf,
  integration test b45a2a38adac200c5b5dad12783a6f3d346f63c2.

Registered both regressions in the existing core runner. Full existing
suite, combined pending PRs, native Eclipse, Windows and exact-head CI
remain unqualified. This does not establish semantic C/C++ coverage,
trusted build evidence or independent approval. No merge or hardware
operation. Owner review/merge only. Rollback: revert this commit.
