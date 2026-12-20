<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-S03 — Process lifecycle and cancellation reliability

The shared ProcessRunner now validates timeout conversion before launch and
checks the same elapsed-time budget through launch preparation, process
wait, owned-child grace, output drain and final successful cleanup.
Cancellation and direct Java interruption are checked throughout these
phases; the direct interrupt flag is preserved. An output-handler Error
cannot silently produce a successful result. On failure, interrupt the
output reader and attempt existing identity-aware process termination.
Known surviving PIDs and a reader that fails to terminate are explicit
cleanup errors; retain the primary failure and attach cleanup diagnostics
as suppressed exceptions rather than replacing cancellation or timeout.

The existing bounded line-reader behavior and selected environment policy
are retained. An uncooperative callback may remain alive temporarily;
Java cannot safely force-stop arbitrary code. Do not synchronously close
a stream still owned by such a reader. ProcessHandle discovery is
best-effort, not Windows Job Object / Linux cgroup containment. A rapidly
detached or undiscovered process may escape it. Native launch, process
enumeration, OS calls, arbitrary cancellation suppliers and cleanup are
not a hard real-time deadline. The timeout is a success acceptance budget,
not a promise that cleanup completes within it.

Regression: ProcessLifecycleTests uses real Java subprocesses for
cancellation after parent exit, timeout during output drain, direct
interruption, overflow validation, callback Error, noncooperative reader,
known descendant termination and subsequent successful reuse. It is
invoked by the existing cross-platform core suite.

Local Linux JDK 21.0.12.1: compiled ProcessRunner, ProcessEnvironment,
ProcessFixture and ProcessLifecycleTests (all four Git blob hashes
matched the committed branch sources) and ran the final lifecycle suite
three times successfully. Full repository clone was unavailable in the
local environment; complete core suite, Windows, installed Eclipse and
exact-head CI remain pending. No gate change, no new dependency.
Rollback: revert ECO-S03.
