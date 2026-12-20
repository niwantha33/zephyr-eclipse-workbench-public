<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-05 — REL-06 blocking in interrupt context

Advisory-first source review, not a proof of ISR reachability. Reuses the
existing engine, config and markers. Simple top-level function definitions
and explicit IRQ_CONNECT, IRQ_DIRECT_CONNECT, irq_connect_dynamic,
k_irq_connect_dynamic or ISR_DIRECT_DECLARE roots establish candidate
ISR paths. Follows direct same-file helper calls with a visited set.
Thread-only mutex and scheduler calls are reported even with K_NO_WAIT.
Selected semaphore, queue, FIFO/LIFO, memory slab and heap APIs are
checked at their documented arity and final timeout argument. Literal
K_NO_WAIT (including redundant parentheses) is not flagged for those APIs.
K_FOREVER is reported as unbounded; finite or unknown expressions are
reported as not established to be K_NO_WAIT. k_busy_wait is not classified
as a scheduler block, nor is work submission followed into worker context.

API references:
* https://docs.zephyrproject.org/latest/doxygen/html/irq_8h_source.html
* https://docs.zephyrproject.org/latest/doxygen/html/group__semaphore__apis.html
* https://docs.zephyrproject.org/latest/kernel/services/synchronization/mutexes.html
* https://docs.zephyrproject.org/latest/doxygen/html/group__fifo__apis.html
* https://docs.zephyrproject.org/latest/doxygen/html/group__mem__slab__apis.html
* https://docs.zephyrproject.org/latest/doxygen/html/group__heap__apis.html
* https://docs.zephyrproject.org/latest/kernel/services/data_passing/message_queues.html

No preprocessing, name binding, actual interrupt table, dynamic callback
resolution, inter-file call graph, branch feasibility, timeout value
propagation, C++ overloads or macro expansion. Inactive conditional code,
guarded calls and shadowed names can yield false positives; indirect
function pointers, external helpers and nonstandard declarations can
be missed. Unsupported lexical constructs, malformed delimiters,
duplicate definitions, files at/above 256 KiB and >512 functions are
not classified. At most 512 findings; completeness reporting deferred
to RAC-14. No finding is not proof of interrupt safety. Do not treat
advisory findings as measured latency or WCET.

Trust boundary: source is untrusted; no evaluation or execution,
no dependencies, network, automatic source edits or changed gates.
One-pass delimiter pairing and bounded source/argument/function limits;
graph traversal visits each defined function at most once. Tests cover
direct/indirect candidates, cyclic graphs, no-wait and unknown waits,
worker isolation, malformed and ambiguous source, and config overrides.
Exact-head CI and native UI/hardware qualification pending. Rollback:
revert RAC-05 commit. Owner review remains required.
