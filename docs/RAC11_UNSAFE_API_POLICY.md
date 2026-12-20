<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-11 — R-03 unsafe API policy v1.0

Advisory-first, exact-name review of call-shaped tokens in the shared
bounded simple-function recognizer. Immutable policy v1.0 has nine
entries: gets, strcpy, strcat, sprintf, vsprintf, atoi, atol, atoll,
strtok. The risk and suggested review action are specific to each API.
The policy does not declare every use exploitable or prove its replacement
safe. Bounds-aware calls such as snprintf, memcpy and strncpy still
require length, return-value, termination and lifetime review under
the relevant rules; they are not blanket-banned here.

Use actual destination capacity (bytes, not pointer size), check formatted
output errors and truncation, validate integer conversions, and consider
reentrancy and explicit state. Availability of alternatives depends on
the selected Zephyr libc/toolchain; verify before any code change.
No automatic replacement, library installation or source modification.
Existing severity/off config remains available. The new rule starts
advisory per catalogue compatibility policy, although the original
rule intent is required. Strict policy and exception enforcement are
deferred to RAC-14/15; no release or sign-off gate change.

Source-only lexical scope: direct unqualified names and simple std::
qualification inside recognized free functions. No binding of libc
symbols, overload resolution, preprocessor expansion, global initializers,
function pointers, explicit global qualification or complete C++ coverage.
Local declarations with the same spelling can be false positives.
Conditional directives, malformed delimiter pairs, unsupported raw
strings/line splices and files above the shared limit are not assessed.
At most 512 findings per file; coverage accounting is future work.
Absence of findings is not a safety verdict.

Trust boundary: source is untrusted text; no execution, dependencies,
network access or user-source writes. Tests cover each policy entry,
multiline and nested expressions, similar/member names, comments/literals,
unsupported input, output cap and severity/off configuration.
Local compile, tests and exact-head CI not verified; native Eclipse
qualification pending. Rollback: revert RAC-11 commit, retaining RAC-10.
This cumulative main-targeted PR includes pending RAC-10 if it has not
yet landed. Independent owner review required.
