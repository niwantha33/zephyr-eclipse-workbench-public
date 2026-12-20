<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S03c — Java execution and evidence integrity

Baseline main 799f551422a53ab694fbbb9bab3bfa8f4e5d787a includes S03b. Stabilization only.

## Corrections

Inherited JAVA_TOOL_OPTIONS, JDK_JAVA_OPTIONS and _JAVA_OPTIONS
can alter the selected JVM invocation or cause startup failure. Use a
child-local environment without these options or CLASSPATH for both
version and engine invocations. Preserve the caller's environment and
the existing explicitly selected JDK. The version and engine retain
their 15-second and 120-second timeouts.

Reject symlinked class-package components, bound actual class reads to
the existing aggregate inspection budget, and compare the class digest
again after the engine exits. A changed classpath cannot produce an
accepted result. This check covers the existing selected core class
inventory only; it is not a sandbox, a proof of trusted execution, or
protection against files changing and being restored during execution.
The independently trusted tool installation and execution environment
remain necessary. No policy or authorization changes.

## Executed targeted regression

Linux, Python 3.13.5, OpenJDK 21.0.12.1.
Full Git checkout remains blocked by DNS. Reconstructed and hash
verified the exact main-branch Java execution functions and protocol
functions/constants in a local test module. Unrelated imports and
provenance/assessment functions were not exercised.

Baseline execution excerpt Git blob 3da17776f23499cb9da0dc5bda41cb1a17121f7d.
Protocol excerpt Git blob c82d50440698c043f8b0ff7efd7b38024d993f46.
Baseline synthetic JVM test: three inherited-option startup errors
and two failed assertions (mutated classpath and symlinked package).
Patched: 6/6 test methods passed, including the three launcher-option
subtests, valid protocol, changed classpath, nonzero exit, incomplete
output, real subprocess timeout and symlinked package.
The timeout test asserts the production limit and substitutes a
shorter deadline for a sleeping synthetic Java process. It does not
wait for the full production timeout. No actual Zephyr application
or full Java rule engine was executed.

Patched execution excerpt e1db5453aa4c97998aa629c5bce6346eddc6c2a7
matches the excerpt of uploaded script blob
d6ec88d11c27733f815d6b6ec09fc52174c8fe60.
New regression blob b07b63eca9c141d9ded013ed0093ceb1ded876f2 matches
the locally executed file. Existing tests/tools discovery includes
the new regression. A JDK is required for these tests; the symlink
case is skipped if the host cannot create directory symlinks.

## Remaining qualification

Full combined rule engine, provenance-to-CLI-to-Studio round trip,
CI, Windows and installed Eclipse qualification remain open. Main
protection remains inactive. No new dependency, features, gate
relaxation, merge, permission changes or physical action.
Owner review/merge only. Rollback: revert this stabilization commit.
