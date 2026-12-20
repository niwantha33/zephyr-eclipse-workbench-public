<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S02d — REL-01 standalone call accuracy

Targeted bug fix, no new rule or policy. Baseline main aac9e5b58e27d6424fd417e329f4f3498e04c34f.
The greedy bare-call regex consumed later calls and operators on a
line, and rejected genuine discarded calls containing dereferences or
multiplication. Reproduced baseline regression failure on
spi_read(buf) + fallback();. The existing remediation incorrectly
assumed a universal nonzero error return, including pointer APIs.

Match a direct call prefix, use iterative balanced-delimiter scanning
to find the actual closing parenthesis, and require exactly a trailing
semicolon. Typed declarations, checked results, compound expressions,
malformed delimiters, comments and strings remain outside this narrow
pattern. Preserve required severity, finding locations and the
existing function-name fragment policy. Guidance now asks the developer
to check the actual API return contract without repeating the call.

## Executed targeted qualification

Linux JDK 21.0.12.1. Exact baseline rule blob
5396769bde5444febe3be2e45a76385e6cffaa79 and shared cleaner, interface,
finding and severity identities checked. Baseline regression failed.
Patched rule cdc01e49efd7d61fb02db955e6914ec1a74c000d and test
ce3425d5cf65c184f1d778c9e9bdc796232a08f4 match executed files.
31/31 targeted assertions passed, including direct calls with pointer
arguments, arithmetic, nested calls, compound literals, exclusions,
line location and 10,000 nested parentheses. Compile-only empty
provenance/configuration types satisfy unused interface parameters;
not committed and not exercised. Registered test in core runner.

This is a lexical heuristic, not semantic return-value analysis.
Multi-line calls, multiple statements on a line, qualified/member
calls, macro expansion and API binding remain outside qualification;
the existing name-fragment heuristic can still produce false positives.
Not finding a warning does not establish correctness. Full engine,
configuration integration, native Eclipse and exact-head CI unverified;
local checkout blocked by DNS. No new dependencies, policy changes,
release or hardware operations. Owner review/merge only.
Rollback: revert this commit.
