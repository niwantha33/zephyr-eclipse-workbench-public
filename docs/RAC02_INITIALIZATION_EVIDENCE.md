<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-02 — REL-03 initialization evidence

Status: implementation proposed, exact-head CI and independent review pending.
REL-03 annotates existing build Problems markers for project-owned C/C++
files when a diagnostic ends with a recognized GCC or Clang option:
-Wuninitialized, -Wmaybe-uninitialized, -Wsometimes-uninitialized or
-Wconditional-uninitialized, including GCC -Werror= forms.
The latter three are explicitly conditional/possible; the first is
reported uninitialized use, not proof of a runtime defect.

The existing build pipeline and compiler remain unchanged. No compiler
is automatically installed or executed by the source scanner. Original
diagnostic text and compiler severity are retained; .zew-rules can disable
the REL-03 annotation (not the compiler warning) or raise marker severity
to required (not change the actual build result). No merge/flash gate is
claimed for REL-03. Source scans explicitly say REL-03 requires build evidence.
Build markers are refreshed through the existing build lifecycle, not
source scans; they may be stale after edits. Rebuild before reviewing.

Warnings depend on compiler/version, optimization, selected build
configuration, enabled warning flags, diagnostic format and compiled
translation units. Uncompiled code, missing flags, cached objects,
untagged/colored/multiline diagnostics, external files and unsupported
compilers are not evaluated. Absence of a warning is not evidence that
initialization is correct. The exact build/source coverage contract and
freshness hashes remain RAC-14 work. No source heuristics or automatic fixes.

Trust boundary: existing build output is untrusted; classify only
allowlisted diagnostic suffixes, bounded single-line text, and existing
project C/C++ resource mapping. A malicious build can spoof diagnostics;
this is review evidence, not authenticated provenance or authorization.
No new execution, network, dependencies, credentials or user-source edits.
Tests cover direct and conditional options, promoted warnings, unrelated
and malformed text, bounds, catalogue and config behavior. Native marker
lifecycle and exact-head CI remain pending. Rollback: revert RAC-02 commit.
