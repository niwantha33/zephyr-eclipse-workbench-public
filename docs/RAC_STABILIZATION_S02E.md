<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S02e — polling and ISR evidence boundaries

Targeted bug fixes for REL-02 and REL-06, not new features. Baseline
main aac9e5b58e27d6424fd417e329f4f3498e04c34f. Existing advisory severity and rule policies unchanged.

REL-02 previously rejected exact trailing backslashes, but missed
whitespace-extended line splices. GCC may combine such lines, including
continued comments, before tokenization. This produced a spurious
polling finding. Align the conservative unsupported-input boundary
with REL-06 for trailing whitespace, trigraph/digraph forms and raw
strings. This can decline entire files; it is not a preprocessing
implementation. The headless partial-observation status already
recognizes these forms. No finding must not be interpreted as a pass.

REL-06 previously treated registration-shaped calls to a same-file
definition with a Zephyr registration API name as ISR roots. Such
binding is not established by spelling. Skip these roots, matching
the existing conservative shadowed-API behavior of the call graph.
Actual dynamic registrations, direct ISR declarations, same-file
cycles and timeout behavior remain within the existing heuristic.

## Executed qualification

Linux JDK 21.0.12.1: verified original rule blobs
3c820da795667e8f446af1ad63b4c10ed1349323 and
d85f4b366b6109ffa76f7d19991b79ca649fbe1a, plus shared cleaner,
interface, finding and severity identities. The regression failed
against baseline on the continued-comment case. With only REL-02
patched it failed on the same-file ISR registration definition.
With both fixes, all 33 assertions passed. GCC 14.2 preprocessing
of the synthetic whitespace-extended comment removed the apparent
polling statement, confirming the lexical mismatch.

Patched/test blobs match locally executed source:
- REL-02 f27a88bb9f98291193a2fdf2e7a3ae942253c166
- REL-06 472485e9f7c43fb44ba0fa2d27677bd0cd6da761
- tests 78fd9b71d03f956f90dacadd9db9884e00cdc41e

Compile-only unused provenance/configuration types were used in the
isolated harness, not committed. Register regression in core runner.
Full engine, configuration integration, native Eclipse and exact-head
CI remain unverified; full checkout blocked by DNS. Timeout proof,
macro expansion, cross-file reachability, indirect calls and semantic
API binding remain outside these targeted tests. No new dependencies,
policy relaxation, settings change, merge or hardware action. PR #112
was pending when this separate main-targeted fix was prepared.
Rollback: revert this commit. Owner merge only.
