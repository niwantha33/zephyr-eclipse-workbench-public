<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-03 — REL-04 bounds and memory-copy evidence

Proposed, advisory-first, not a proof of memory safety. Reuses existing
build Problems markers and the REL-03 build diagnostic pattern. GCC and
Clang warnings with known options are classified as array/object bounds,
copy overflow, source overread, truncation, suspicious sizeof length,
or fortified bounds. GCC diagnostic suffixes such as -Warray-bounds=
and -Wstringop-overflow= are supported, including -Werror= forms.
Fortify diagnostics without recognized bounds language are not classified.
Original compiler text remains visible. Project configuration can disable
the rule annotation or promote its marker severity; compiler severity
is never lowered and the build exit code is not modified.

Check actual byte capacity of both buffers, element-count multiplication,
signed-to-unsigned conversion and string termination. General arithmetic
overflow/conversion warnings are not mapped to REL-04 without evidence
of a bounds relationship. This increment does not prove that dynamic
lengths, aliases, pointers, macros, guards, or uncompiled translation
units are safe; missing compiler warnings and unknown bounds remain
unassessed. Source-only scan explicitly reports missing build evidence.
Complete coverage, fresh artifact/source identities and enforcement
remain RAC-14/15 work. No automatic compiler changes or code rewrites.

Trust boundary: existing build output is untrusted. Only bounded,
single-line, recognized suffixes are interpreted, for existing mapped
project C/C++ resources. Spoofed diagnostics are not authenticated proof.
No new execution, external dependency, network or user-source writes.
Tests cover valid option variants, unrelated options, unsupported
fortify messages, malformed/control text, bounds, registry and config.

Host exploration (not exact-head CI): GCC 14.2 and Clang 17 at -O2
-Wall -Wextra -Warray-bounds -fdiagnostics-show-option emitted warnings
for copying eight bytes into four, out-of-bounds indexing, converting
-1 to size_t for a copy, and sizeof(pointer) as the copy length.
GCC used trailing equals signs on array-bounds and stringop-overflow;
Clang used fortify-source for excessive copy length. The safe sizeof
array copy fixture emitted no diagnostic. These are isolated compiler
observations, not target qualification or a test of the Eclipse plugin.

RAC-02 was not present in the inspected main tree despite its stacked PR
being marked merged. This PR carries its exact change forward from the
previous head, without replacing unrelated main files. No changes to
existing sign-off enforcement or release gates. Rollback: revert RAC-03
integration commit; review whether to retain RAC-02 separately.
