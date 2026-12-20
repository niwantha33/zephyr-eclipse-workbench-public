<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-14 — headless responsible-code assurance

Reuse the existing Java rule engine, rule configuration and committed
source inventory. Run scripts/test_core.py with JDK 21 to compile the
core, then select that class directory explicitly:

```sh
python scripts/code_assurance.py --classes build-core-tests --profile strict --base-commit FULL_BASE_SHA --expected-head FULL_HEAD_SHA
```

The optional --root argument selects a local Git checkout. Use a
trusted, independently selected implementation and JDK/classes;
candidate-controlled code and reports are not trusted evidence.
No automatic Git fetch or source execution. The existing CI package
job publishes an **advisory** report for its exact checkout (PR merge
commit on PR runs, with the supplied PR base). Push runs without a base
report that limitation. Report generation errors fail the step; advisory
exit zero means the report was generated, not that code passed review.
No existing required release checks or merge/flash controls are relaxed.

## Policy and evidence

Strict is the default profile. REL-01 through REL-06 and R-01 through
R-05 are required; human-pattern rules remain advisory unless explicitly
raised. Strict ignores disabled rules, naming exceptions and relaxed
readability limits, raises required severity floors and reports those
deviations. Invalid/unknown config and nested .zew-rules are unresolved.
These are conservative initial engineering defaults. No exception
authorization is implemented. Advisory uses the existing IDE config.
The report includes the effective rule states, limits, root config hash,
canonical policy SHA-256, pack versions, Git/Python/JDK versions and
compiled core class identities. It records exact HEAD, selected base,
path/blob/SHA-256 identities, findings (rule, severity, line, path),
unassessed/truncated inputs, coverage and R-01/R-04 evidence states.
Source text, raw messages, prompts, arbitrary config warnings and
reviewer records are deliberately not exported. File names and hashes
remain project metadata; inspect the report before external sharing.

Only committed C/C++ suffixes are scanned; with a base, only changed
surviving paths are scanned and removals are listed. Without a base,
tracked C/C++ paths are considered. No working-tree content, symlink
or submodule traversal, preprocessing, compilation, build execution
or external model calls. Bound input to 256 files, 256 KiB minus one
per file, 16 MiB total, 4096 characters per line, 64 KiB config, 512
reported findings per file; existing scanner-specific bounds may be
stricter. Unsupported/budget-limited inputs never establish coverage.
The binary stdin adapter uses bounded frames and fixed ASCII records;
the Python wrapper validates complete policy, finding and file records.

No lexical scan proves semantic coverage. REL-03/04/05 and HP-05 need
trusted build evidence; R-01/R-04 metadata is unauthenticated; R-05
independent sign-off is not authenticated. Consequently strict exits
1 with BLOCKED even for an otherwise clean report, until later work
provides these missing trust/coverage contracts. Collection/protocol
errors exit 2 with ERROR. Advisory exits 0 with REVIEW_REQUIRED for a
successfully collected report, never a PASS. Both explicitly set merge
and flash authorization false. This is intentionally not an enforced
merge gate. RAC-15 must bind trusted review to exact commit, policy
and evidence identities; RAC-17 must qualify the complete path.

Regression fixtures exercise strict floors, advisory compatibility,
deviations, incomplete protocol, malformed records, real temporary Git
snapshots, stale HEAD and redacted errors. Full repository clone is
blocked by DNS in the execution environment; actual full test and CI
qualification are unverified. Rollback: revert RAC-14 commit. Existing
licence, provenance, source scanner and release gate behavior retained.
