<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-08 — HP-04 comments say why, not what

Advisory, local source review. The rule flags narrow English paraphrases
or exact echoes of simple increments, decrements, zero assignments and
return statements (0/1) in trailing or immediately preceding line
comments. Doxygen-style line comments are not paraphrase candidates.
Additional explanation is not flagged by these patterns. No requirement
to comment self-explanatory statements.

A second review prompt identifies simple irq_lock/arch_irq_lock and
k_busy_wait statements without a same-line or immediately preceding
comment-only line. These operations merit review of protected invariants,
hardware timing and interrupt latency when not evident from the design.
Comment presence suppresses this prompt, not any reliability rule; it
does not establish that the rationale is useful, accurate or adequate.
A comment can be elsewhere, redundant, misleading or unnecessary.
Human review decides whether code or documentation should change.
No automatic edits, comment deletion, language scoring or AI authorship
inference. Existing severity/off configuration remains available.

Limitations: lexical source analysis only; simple single-line statements,
line comments and block-comment presence, ordinary quoted literals.
Conditional preprocessor regions, unsupported line splices/raw strings,
unclosed literals/comments, oversized lines/files are not assessed.
No macro expansion, semantic binding, cross-file rationale or call-graph
analysis. Non-English paraphrases and complex comments are outside scope.
No finding is not proof of comment quality or interrupt safety.

Trust boundary: untrusted source; bounded source and line size, no
execution, network, dependencies or user-source writes. Regression
fixtures cover exact and paraphrased comments, meaningful explanations,
comment/literal separation, timing prompts, malformed/unsupported input,
and config overrides. Full CI and native Eclipse qualification pending.
Rollback: revert RAC-08 commit. Existing security/sign-off gates unchanged.
