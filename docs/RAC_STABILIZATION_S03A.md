<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S03a — headless protocol integrity

Baseline main 041d083e4fe775ccb6919cc0abedf971e0e0dbe5 includes S02h.
No new rules, features, dependencies or policy changes.

## Reproduced defects

The existing stdout parser accepted record separators not emitted by
the Java adapter, a missing terminal newline, noncanonical signed,
padded or underscored decimal fields, and inconsistent finding-limit
state. It could also accept invalid expected counts or profiles.
In particular, exactly 512 findings could be labelled as an ordinary
lexical observation even though the current producer always marks
that boundary truncated.

Validate the expected file count and profile, accept normal LF and
CRLF line endings, reject other controls and incomplete framing,
validate canonical bounded decimal fields, and require the current
producer's truncated state to agree with the finding count. Malformed
protocol output follows the existing ERROR/exit-2 collection contract.
This is protocol consistency, not authentication of the producer,
semantic coverage, or proof of a complete scan.

## Executed targeted regression

Linux Python 3.13.5. Full GitHub checkout failed DNS resolution.
Extracted the exact parser function and constants from the baseline
script, preserving their source text; compared the excerpt's Git
blob hash (17ab0897def69b5fe5fbddde6d3c78ee513c00d6) with the
connector-derived excerpt. Ran the new test file using an isolated
module loader for that excerpt (the unrelated provenance import
was a placeholder; no provenance or real Java execution exercised).
Baseline: five methods with 18 failed assertions/subtests.
Patched: 5/5 methods passed, including LF, CRLF, canonical integer
fields, incomplete/malformed records and the 511/512/513 boundaries.
Patched parser excerpt hash 41910ba22c9ec78fa0f2b630c3a1c2bfac21cb8b
matches the same excerpt taken from the uploaded script blob
caf1d85b64b0d3adc9a8d12f0a7e6463744627bf.
New regression file blob 867ba16b082e80168757352c8649e422d18c256c
matches the locally executed test file. Registered through existing
tests/tools discovery; full CLI execution and real Java/Studio
round trip are NOT verified by these isolated parser tests.

## Remaining qualification

Baseline exact-head check-runs reported 16 failures and two skipped
checks. CI cause remains unestablished. Full Java/CLI/Git integration,
full suite, Windows native execution and installed Eclipse qualification
remain open. Main branch protection remains inactive. Strict reports
remain BLOCKED and advisory reports REVIEW_REQUIRED when successfully
collected. Neither authorizes operations. No CI bypass, new permissions,
release, merge or hardware operation. Owner review/merge only.

Rollback: revert this stabilization commit.
