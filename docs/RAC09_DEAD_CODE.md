<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-09 — HP-05 dead code review

Advisory classification of existing GCC/Clang build diagnostics for unused
functions, variables, constants, private fields, parameters and labels,
values set but not used, and unreachable code. The Eclipse Problems marker
retains the original compiler message and adds HP-05 review guidance.
Existing .zew-rules severity and off settings apply only to the annotation;
compiler warnings/errors are never suppressed or downgraded and the build
exit result is unchanged.

A diagnostic is evidence for one translation unit and build configuration.
Before removal, review callback signatures, public and exported symbols,
linker references, conditional configurations, volatile accesses and side
effects. No automatic deletion or source rewrite. No project-wide linker
reachability, cross-configuration proof, or AI-authorship inference.
Warnings depend on compiler options, optimization, toolchain and actual
compiled translation units. Source-only scans state that build evidence
is required. Missing warnings, unsupported options and stale or missing
build evidence do not establish coverage. Strict evidence coverage remains
RAC-14 work. No compiler flags or build commands are changed.

Trust boundary: existing build output is untrusted. Classifier accepts only
bounded single-line messages with recognized option suffixes. No new
dependencies, execution, network, source modifications or gate changes.

Validation: standalone Java 21 classifier and tests passed 31 assertions.
Git blob hashes were compared with the locally compiled files. Isolated
GCC 14.2 and Clang 17 C fixtures reproduced unused functions, parameters,
variables and set-but-unused warnings; Clang also reported a statement
after an unconditional return. An intentional unused callback parameter
explicitly cast to void and an externally visible entry point emitted no
warnings in the clean fixture. Host tests do not establish native Eclipse,
Zephyr target, full core-suite or exact-head CI qualification. The existing
config-loader test is updated because HP-05 is now implemented. Rollback:
revert RAC-09 commit. Independent owner review required.
