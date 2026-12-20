<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-06 — HP-01 one job per function

Advisory maintainability review for simple free-function definitions.
The rule reports one finding at the name line when either metric exceeds
its v1 default: 40 body code lines or a decision score of 10. Code lines
are distinct lines containing body tokens other than braces/semicolons,
after comment and ordinary literal cleaning. Decision score starts at 1
and adds 1 per if, for, while, case, catch, &&, || or ? token. It is a
lexical indicator, not exact cyclomatic complexity. Comments, blank lines,
and brace-only lines do not inflate the size metric. The thresholds are
engineering defaults chosen for initial review, not a Zephyr standard.
Existing .zew-rules can adjust severity or disable the rule; RAC-10 adds
numerical threshold configuration while preserving these defaults. See
[RAC-10](RAC10_CONTROL_NESTING.md).

A large function may legitimately have a single responsibility (e.g.
state machine, protocol parser or initialization sequence). Review
cohesion, error handling, timing and readability before refactoring.
No authorship inference, automatic source edit or change to behavior.

Simple free functions only: no semantic C/C++ parser, namespace/class
traversal, full attribute/declarator support or preprocessing. Files
with conditional directives, unsupported raw strings/line splices,
malformed delimiter balance or >=256 KiB are skipped; macros, C++
operators, lambdas and unusual declarations can mislead lexical metrics.
No finding is not proof of maintainability. Coverage/unknown reporting
and qualified AST metrics remain future work.

Trust boundary: untrusted source text; bounded input, one-pass token
pairing, no network, execution, dependencies or user-source writes.
Tests cover threshold boundaries, compact complexity, excluded comments
and strings, function isolation, unsupported/malformed input and config.
Exact-head CI and native Eclipse qualification remain pending.
Rollback: revert RAC-06 commit. Existing security/sign-off gates unchanged.
