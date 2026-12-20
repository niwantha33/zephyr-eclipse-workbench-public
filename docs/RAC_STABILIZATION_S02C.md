<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S02c — HP-03 numeric token accuracy

Targeted bug fix, no new rule or policy. Baseline main df8a6f1d4016193c68fd6490852e5696da229f35.
HP-03 explicitly excludes floating-point literals but its original
regex could report exponent digits or fragments of hexadecimal and
decimal floats as integer magic numbers. Reproduced the failure on
sample(1e-3) using the exact main-branch rule.

Consume complete preprocessing-number-shaped tokens before checking
the existing decimal/hex integer pattern. Preserve the existing
one-finding-per-line behavior, locations, integer suffix handling,
named-constant and array heuristics, advisory severity, and shared
comment/literal cleaning. Possessive quantifiers avoid recursive
backtracking on long tokens. This is not full C/C++ lexical parsing:
binary literals, C++ digit separators, complex preprocessing and
user-defined literal suffixes remain outside supported classification.

## Executed targeted qualification

Linux JDK 21.0.12.1. Baseline HP-03 source hash
c5acbc6747f7b83423191ac73b34df6010751351; regression failed on 1e-3.
The shared cleaner, rule interface, finding and severity sources
were also reconstructed and checked against their main Git blob IDs.
Compile-only empty CodeProvenance and CodeRuleConfig types were used
for unused interface parameters; neither is exercised by this test,
and neither is committed.

Patched rule c2d74395b840507dab5534bbe190c72f0bb3c1dc and test
b5cc214f6392516961da03560e7b742477c4be9f match locally executed files.
35/35 assertions passed: decimal, scientific and hexadecimal floats,
integer tokens and suffixes, existing exemptions, first finding and
line location, adjacent arithmetic, and a 100,000-digit float token.
New regression registered in existing core test runner. No full
engine, configuration, reactor, Windows, native Eclipse or CI
qualification claimed. Local full checkout still fails DNS.
Remaining source rules require separate qualification.

No new dependencies, no policy or authorization change, no merge
or hardware operation. Rollback: revert this commit.
