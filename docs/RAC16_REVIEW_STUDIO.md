<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-16 — Code Assurance & Human Review Studio

Open **Zephyr > Advanced Diagnostics > Code Assurance and Human Review
Studio**, or use the standard Eclipse Show View / command search.
The native SWT view follows the Eclipse theme and requires no embedded
browser, web service or new library. Import a locally selected RAC-14
JSON report. Generate strict evidence using the documented RAC-14
command (exit 1 is expected while blocked). Select the corresponding
open Zephyr project explicitly; no project is guessed.

## Review workflow

- **Findings:** required/advisory counts and filtering by severity,
  rule, filename or rule name. Selection shows line and content digest.
  Double-click or Open matching source location opens the saved source
  only after matching the reported SHA-256. Current local scan guidance
  reuses the existing engine, not a second scanner or a CI verdict.
- **Sources & scope:** all surviving source observations and removed
  paths, including files with no findings, unassessed and truncated
  inputs. Select a matching saved file for local explain-back review
  even if there is no finding.
- **Policy & coverage:** each of the 17 rule IDs, severity, enabled
  state, reported coverage, exact commit/base/policy/report identities,
  blockers and policy deviations. An empty table never establishes pass.
- **Provenance:** change-level declared origins, unknown/stale/missing
  states, and rights review states. RAC-14 now includes per-path
  rights rows; older reports can show aggregate counts only.
- **Human review:** explicitly import a RAC-15 verification result.
  RAC-15 now exports commit/base/policy/evidence identities with its
  result. Show matching or mismatched report identity, claimed decision,
  reviewer label, purpose and expiry at display time. This is a
  comparison of untrusted records, not re-verification of signatures
  or a trusted authorization. Older result formats without binding
  fields are rejected. Local explain-back notes use the existing
  per-file sidecar workflow. The last 100 session activity entries
  are visible; this is not persistent or tamper-resistant audit history.

Report import is bounded to 8 MiB, 50,000 flattened JSON fields, 32
nesting levels, 256 source paths and 10,000 rows per reviewed array.
An opt-in strict tokenizer rejects duplicate and ambiguous keys;
legacy memory-report parsing is unchanged. Required report fields,
rule coverage, source hashes and matching finding-policy states are
validated. Unsupported/malformed/oversized imports clear the affected
snapshot. Error reports without a complete assessment are not rendered
as valid evidence. Imports run in cancellable background jobs, with
generation guards against stale UI updates. A replacement report
clears the imported review result. Nothing automatically opens source,
runs a build, calls an external model, retrieves a URL, signs, merges,
flashes or changes repository protection.

Source navigation requires explicit local project, relative source
path, accessible nonlinked file, real path contained by the selected
project and saved byte hash matching the imported claim. Reject dirty
editors, mismatches and invalid line numbers. Hash matching does not
authenticate the imported report or eliminate filesystem races.
The existing local review workflow is advisory and not an independent
signature; no operation authorization is changed. Source reads and
single-file local scan/review are bounded but use the existing
synchronous local workflow. Installed UI performance and native
navigation still require qualification.

## Acceptance and rollback

Added a pure model regression suite for identity, missing/stale evidence,
malformed/duplicate/ambiguous JSON, invalid policy/findings and unsafe
source paths. Added installed-workbench smoke for native controls,
safe empty state and disabled review/navigation without evidence.
The full repository checkout is unavailable in the local execution
environment (GitHub DNS failure), so neither the Java test suite nor
the installed Eclipse smoke has been executed locally. CI and native
visual/navigation qualification remain pending. RAC-15 is included
if its earlier draft has not merged yet. Roll back the RAC-16 commits;
existing release checks and owner-only merge/hardware testing remain.
