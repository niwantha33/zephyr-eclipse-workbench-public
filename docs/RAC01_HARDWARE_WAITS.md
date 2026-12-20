<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-01 — REL-02 direct hardware wait review

Advisory by default, consistent with the new-rule compatibility policy.
Existing .zew-rules can raise REL-02 to required or turn it off. This is
not an enforced merge/flash gate. REL-02 is deliberately a source heuristic,
not an AST/control-flow or termination proof.

Recognized: direct while conditions using a small allowlist of Zephyr
sys_read, GPIO read and UART IRQ readiness APIs; optional negation,
simple bitmask/comparison; multiline expressions; empty or delay-only bodies
receive a no-visible-timeout finding. Other bodies receive an explicit
termination-unknown review finding. Compound conditions (including
retry/deadline guards) are not classified as direct waits; their
correctness is not established. Generic service loops are not flagged.
Comments, normal strings, character literals and directive lines are
excluded. A while after a closing brace is conservatively skipped to
avoid misclassifying braced do/while. Unbraced do/while, inactive
preprocessor branches, macro-expanded or wrapped APIs, shadowed API names,
for loops, complex conditions, control flow and infinite blocking API
timeouts are not semantically resolved. C++ raw strings and line splices
cause the rule to skip the file; files at/above the 256 KiB source bound
and expressions beyond 128 tokens are not classified. No finding is not
proof of bounded execution. Explicit coverage/unknown reporting for
skipped input is deferred to RAC-14.

Trust boundary: untrusted C/C++ text is processed in memory; no source
execution, network, external dependency or writes to user source.
Bounds limit scanning and delimiter traversal. Regression fixtures cover
direct and bounded-looking guards, service loops, comments, macros,
malformed text, unknown flow, configuration and source/expression limits.
Full native editor responsiveness, actual hardware and exact-head CI
remain unqualified until independently reviewed. Rollback: revert RAC-01
commit; existing rule IDs and release gates remain unchanged.
