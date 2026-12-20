<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-04 — REL-05 resource lifetime and cleanup

Proposed, advisory-first, not a proof of resource ownership. The existing
build diagnostics and Problems markers classify known GCC analyzer
diagnostic options for memory, file and descriptor leaks, repeated release,
use after release and release of non-heap memory. GCC use-after-free and
free-nonheap-object warnings are also accepted. Clang thread-safety-analysis
is limited to recognized lock-state mismatch wording; unrelated guarded
data access warnings are left untouched. Compiler messages are retained.
The existing .zew-rules configuration can disable the REL-05 annotation
or promote its marker severity, never suppress compiler errors or modify
the build result. Source-only scan explicitly reports missing build evidence.

Review matching acquisition/release operations, successful acquisition,
ownership transfer and all return, error and cancellation paths. GCC
analyzer checks require a build using -fanalyzer; Clang lock diagnostics
require relevant capability annotations and -Wthread-safety. This change
does not change user compiler flags, execute new commands, or inject
annotations. Zephyr-specific k_mutex_lock/unlock, irq_lock/unlock,
semaphores, drivers and custom resource APIs are not independently
modeled. Uncompiled translation units, missing warnings, aliases and
unsupported APIs remain unknown. Generic pairing and strict evidence
coverage remain outstanding; lack of warnings is not a pass.

Trust boundary: existing build output is untrusted. Classifier limits
messages to 8192 characters and recognizes single-line option suffixes.
Output may be forged and is not authenticated approval. No new dependency,
network access, source modifications or merge/flash enforcement.

Local JDK 21: the standalone classifier and regression test compiled and
passed 30 checks. GCC 14.2 -fanalyzer reproduced memory/file leaks on
early error returns and double-free; Clang 17 -Wthread-safety reproduced
an annotated mutex left held on an error path and a release without
acquisition. Balanced cleanup examples emitted no warnings in these
isolated fixtures. This is host evidence only; full reactor, native
Eclipse, exact-head CI and hardware qualification remain pending.

Integration: based on the open RAC-03 PR head, target main directly to
avoid losing changes through a feature-branch-only merge. Review the
cumulative diff and prior PR before owner merge. Rollback: revert RAC-04
commit (retains RAC-02/03 in the branch). Existing gates unchanged.
