<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S02g — comment and security source-rule accuracy

Baseline main aac9e5b58e27d6424fd417e329f4f3498e04c34f. No new rule IDs, severity overrides,
dependencies or authorization changes.

HP-04 now rejects the alternative preprocessing token %: (including
%:%:) consistently with its existing unsupported lexical-form guard.
This declines a file, not just the inactive branch. It does not
perform preprocessing. The corresponding headless partial-observation
fix is separate in S02f (#115); do not infer coverage from absent findings.

R-02 now recognizes complete ordinary quoted literals containing
escaped characters, and the same secret-name pattern in simple []
and decimal-sized array initializers. The existing eight-source-
character threshold is retained, including the escape spelling.
Short candidates do not stop the search for another candidate on
the same line. Possessive repetition avoids recursive regex
backtracking over long literal bodies. Existing PEM and Bearer checks,
one finding per line, required severity and redacted messages remain.
The check is lexical: macros, concatenated literals, alternative
encodings, semantic binding, runtime values and general secret
discovery are not qualified. Do not equate an empty scan with safety.

R-03 and its version 1.0 nine-entry policy are unchanged. Tested its
supported direct and std-qualified call shapes, exclusions, finding
cap, and existing capacity, conversion and parser-state guidance.
Semantic library binding and full coverage remain outside the scope.

## Executed qualification

Linux JDK 21.0.12.1. Reconstructed exact baseline HP-04, R-02, R-03,
UnsafeApiPolicy, shared function structure, cleaner, rule interface,
finding, severity and configuration sources; checked Git blob hashes.
Unused compile-only CodeProvenance parameter stub is not committed.
Baseline regression failed eight assertions (four comment cases,
three secret candidate cases and one source-location case).
Patched regression passed 63/63 checks, including 100,000-character
complete and incomplete literals and redaction of synthetic fixtures.
All nine policy entries tested; no real credentials used.

Patched/test Git blob identities match locally compiled sources:
- HP-04 63758ceaf9cb6b6c720a8a073caf68daea9e0728
- R-02 62d74538b57af58e72c96f535ee7debd0fd42c3d
- regression d826024e8d7535e7d11cb8a5476ab75b0835cada

Test registered in the existing core runner. This is targeted
source-rule qualification, not full engine, native Eclipse or CI
qualification. Full checkout unavailable in earlier DNS attempts;
full checkout was not repeated for this increment. PRs #112, #114
and #115 remain separate, with possible shared runner reconciliation.
No automatic merge, flash or hardware action. Owner review/merge only.
Rollback: revert this commit.
