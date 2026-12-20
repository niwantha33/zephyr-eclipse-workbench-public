<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P02 — partial source graph and licence evidence

Run from the trusted community checkout with the existing source-verifier
dependencies, selecting a source-prepared root and that root's own Python
and Git executables:

    python scripts/ai_source_licences.py --root <root> --release v4.5.0 --python <managed-python> --git <managed-git>

This read-only command revalidates the frozen West source identity before
and after inspection. It records all West module memberships and inspects
Zephyr and the recognized AI candidate modules from AI01-P01. For each
inspected commit it records tracked licence/notice filename candidates
(including files under LICENSES/licences), Git blob identities, SHA-256
and sizes, declared zephyr/module.yml names and build dependencies, and
unresolved Git submodule commit references. It reads committed Git objects,
not uncommitted working-tree licence text; it neither downloads nor
executes project code. Inspection limits or invalid evidence fail the
command rather than silently dropping entries. Keep reports local until
reviewed; repository origins and paths can contain private information.

West membership edges do not represent actual compiled dependencies.
Declared module dependency edges are candidates only, because aliases in
uninspected modules and configuration can change resolution. No recursive
Git submodule acquisition, CMake dependency discovery, per-file SPDX
analysis, host wheel resolution, linked firmware graph or model review
is performed. The name-based notice search can miss relevant notices;
symlink notices are not followed. Empty/missing notices and Git submodules
are explicitly flagged. A hash proves identity, not licence applicability,
and no SPDX expression or approval is inferred. An independent reviewer
must examine the actual pinned content, provenance, exceptions and scope.

The output status is PARTIAL_SOURCE_GRAPH; all qualification flags remain
false. AI01-P01 exact external runtime selection and AI01-P02 full source,
host and firmware closure remain open. Continue with exact host wheel
and transitive source inventories, then independent scope-specific
review and linked firmware evidence as specified in AI01_LICENCE_REVIEW.md.
No existing publication or acceptance gate changes.
