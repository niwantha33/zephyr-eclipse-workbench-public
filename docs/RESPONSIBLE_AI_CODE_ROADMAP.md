<!-- SPDX-License-Identifier: Apache-2.0 -->
# Responsible AI Code Rules — implementation roadmap

Status: proposed for owner review, not a qualification or release approval.
Baseline: community main 53f67da0ae683efa7475e97ccfc2694554dcce19 (2026-12-06).
Extend the existing Responsible AI Code engine; do not create a competing
scanner or an AI-authorship classifier. Apply the same quality rules to human,
AI-assisted and generated C/C++. The aim is understandable, maintainable and
accountable code, not disguising authorship. Preserve all existing rule IDs,
project config compatibility, evidence gates and owner-only merge policy.

## Verified baseline

CodeRuleRegistry.v1 defines 17 rules in three packs; exactly three are marked
implemented (REL-01, HP-03, R-02). CodeRuleEngine, CodeRuleConfigLoader,
.zew-rules, file/project scan, save-time problem markers and core regression
fixtures exist. These are source checks, not a claim of semantic coverage or
merge/flash enforcement. The engine allows rules to be disabled and config
warnings are nonfatal. The project scan can skip unreadable files; save-time
checking silently skips some failures. A gate must not interpret skipped or
unsupported inputs as passed. SECURE_DEVELOPMENT.md, MAIN_BRANCH_POLICY.md,
CODEOWNERS and the PR template already describe independent human review.
The main branch endpoint reports protected=false; ruleset enumeration returned
HTTP 403 with GitHub's upgrade-or-public-repository requirement. Do not claim
server enforcement or change visibility, plan, permissions or protections.

## Implementation update (RAC-01 draft)

R-04 was added independently after the original baseline. RAC-01 adds REL-02
as an advisory-first source rule, bringing the registry to five implemented
rules. See [RAC-01 scope](RAC01_HARDWARE_WAITS.md). R-04 still needs the strict
CI provenance/evidence work in RAC-13/14. Historical baseline above is retained.

RAC-02 adds build-diagnostic-backed REL-03. See [scope](RAC02_INITIALIZATION_EVIDENCE.md).
Source-only scans cannot evaluate REL-03; full coverage evidence is still RAC-14.

RAC-03 adds compiler-backed REL-04 bounds/copy/size diagnostics. See
[RAC-03 scope](RAC03_BUFFER_BOUNDS.md). Seven catalogue rules have a proposed
implementation (five source rules, two build diagnostic rules). The
RAC-02 change was merged to the RAC-01 feature branch after main had
already taken RAC-01; this main-targeted PR carries the missing RAC-02
implementation forward along with RAC-03. No qualification is implied.

RAC-04 adds REL-05 compiler-backed resource lifetime and annotated-lock
diagnostics. See [RAC-04 scope](RAC04_RESOURCE_LIFETIME.md). Eight catalogue
rules have a proposed implementation (five source rules, three build
diagnostic rules). General Zephyr mutex/IRQ ownership analysis is still
unassessed without semantic evidence.

RAC-05 adds REL-06 same-file ISR call-path review. See
[RAC-05 scope](RAC05_ISR_BLOCKING.md). Nine catalogue rules have a proposed
implementation (six source rules, three build diagnostic rules). No
cross-translation-unit or configuration-specific call graph is claimed.

RAC-06 adds HP-01 advisory function-size and decision-score indicators.
See [RAC-06 scope](RAC06_FUNCTION_COMPLEXITY.md). Ten catalogue rules have
a proposed implementation (seven source, three build diagnostic rules).
The metrics do not establish authorship, cohesion or correctness.

RAC-07 adds HP-02 placeholder-name review with explicit project vocabulary
and directory scope. See [RAC-07 scope](RAC07_MEANINGFUL_NAMES.md).
Eleven catalogue rules have a proposed implementation (eight source,
three build diagnostic rules). Naming findings do not establish authorship.

RAC-08 adds HP-04 advisory comment review for simple redundant comments
and nearby rationale for selected timing/interrupt operations. See
[RAC-08 scope](RAC08_COMMENT_RATIONALE.md). Twelve catalogue rules have a
proposed implementation (nine source, three build diagnostic rules).

RAC-09 adds HP-05 compiler-backed unused and unreachable code review.
See [RAC-09 scope](RAC09_DEAD_CODE.md). Thirteen catalogue rules have a
proposed implementation (nine source, four build diagnostic rules).
A compiler warning is not authorization to remove code.

RAC-10 adds HP-06 bounded braced-control nesting review, and configurable
HP-01 size/decision thresholds with compatible defaults. See
[RAC-10 scope](RAC10_CONTROL_NESTING.md). Fourteen catalogue rules have a
proposed implementation (ten source, four build diagnostic rules).
All six human-pattern rules have initial implementations; qualification
and full coverage remain outstanding.

RAC-11 adds R-03 versioned unsafe API review with per-API guidance.
See [RAC-11 scope](RAC11_UNSAFE_API_POLICY.md). Fifteen catalogue rules
have initial implementations (eleven source, four build diagnostics).
The policy is advisory-first and does not establish semantic binding.

RAC-12 extends the existing committed-source ledger with R-01 rights
review metadata, exact-blob staleness and optional exact-base change
review. See [RAC-12 scope](RAC12_SOURCE_RIGHTS_EVIDENCE.md).
Sixteen rules have initial implementations (eleven source, four build
diagnostics, one ledger evidence). Recorded evidence is not legal
clearance or independent approval. Strict enforcement is still pending.

RAC-13 extends R-04 with explicit committed C/C++ change declarations
bound to a versioned SHA-256 digest of the exact base/path/object/mode
transition. See [RAC-13 scope](RAC13_CHANGE_DECLARATIONS.md).
Editor origins remain advisory observations; change declarations are
unverified statements, not independent review or merge authorization.

RAC-14 adds a headless adapter for the existing Java engine and a
commit-bound JSON assurance report combining lexical findings, policy
identity, R-01/R-04 evidence and explicit unavailable coverage.
See [RAC-14 scope](RAC14_HEADLESS_ASSURANCE.md). Strict mode is blocked
until trusted build/coverage and independent review are established;
CI publishes advisory evidence only.

RAC-15 adds detached Ed25519 verification of independent review statements
bound to exact evidence, policy, source context and current reviewer trust
metadata. Flash review uses separate artifact/build/target context.
See [RAC-15 scope](RAC15_INDEPENDENT_SIGNOFF.md). Local sidecar review
is not authenticated approval. Server and device enforcement remain
unconfigured; strict assessment still cannot authorize either operation.

RAC-16 adds the native Code Assurance & Human Review Studio, with
filterable findings, all scanned/removed paths, policy and coverage,
origin and rights states, imported review-result binding, local source
navigation and explain-back review, and bounded session activity.
See [RAC-16 scope](RAC16_REVIEW_STUDIO.md). Imported evidence never
authorizes operations; authenticated review and full coverage still
require trusted integration and qualification.

RAC-17 adds cross-layer committed Git/CLI/Studio regression qualification,
conservative partial-source coverage and strict report parser hardening.
See [qualification matrix](RAC17_QUALIFICATION.md). Seventeen increments
have implementation or qualification fixtures; this does not establish
completion of the trust/enforcement acceptance criteria. Exact-head CI,
Windows/Linux installed UI, trusted build coverage, administrator
protection and owner hardware qualification remain open.

## Ordered increments (one reviewed draft PR at a time)

| Increment | Existing rule IDs | Scope and acceptance |
| --- | --- | --- |
| RAC-01 | REL-02 | Detect supported unbounded hardware polling/waits; recognize explicit timeouts and documented intentional service loops; report ambiguous paths as unknown. Positive, negative and false-positive fixtures. |
| RAC-02 | REL-03 | Definite uninitialized use through compiler/semantic evidence; distinguish conditional initialization and unsupported translation units. |
| RAC-03 | REL-04 | Bounds and copy lengths, capacity versus element count, integer conversions and unknown bounds; do not infer safety from a name or nearby comparison. |
| RAC-04 | REL-05 | Resource lifetime and cleanup on error paths, mutex/IRQ state, return/branch paths, known API pairs; avoid text-only pairing claims. |
| RAC-05 | REL-06 | Zephyr ISR context and known blocking calls, including supported indirect call paths and conditional timeout semantics; distinguish unknown context. |
| RAC-06 | HP-01 | Function complexity/size and cohesion indicators, advisory only; no claim of objectively proving single responsibility. |
| RAC-07 | HP-02 | Naming consistency based on project conventions; exclude generated and upstream sources under explicit scope. |
| RAC-08 | HP-04 | Comment quality hints (duplicated trivial statements, missing rationale for risky code); human review determines adequacy. |
| RAC-09 | HP-05 | Compiler/semantic unreachable and unused code findings, respect conditional compilation and exported symbols. |
| RAC-10 | HP-06 | Configurable nesting and complexity thresholds; parse structured code, not braces in strings/comments. |
| RAC-11 | R-03 | Versioned unsafe API policy and context-sensitive alternatives; no automatic source rewrite. |
| RAC-12 | R-01 | Extend existing source provenance ledger with per-change licence evidence; no inference of legal rights from similarity. |
| RAC-13 | R-04 | Explicit human/AI-assisted/generated/unknown declarations and provenance with source/diff hashes; never infer authorship from style or hide AI assistance. Preserve confidentiality; no prompts or source sent externally by default. |
| RAC-14 | All | Headless CI/CLI scan reusing the existing core; versioned machine-readable report with exact commit, policy hash, coverage, findings, unknowns, exclusions, tool versions and deviations. Strict profile rejects missing/unreadable/stale evidence and unapproved disabling/downgrading of required rules. IDE advisory mode stays compatible. |
| RAC-15 | R-05 | Human sign-off bound to exact reviewed commit, policy and evidence; independent identity and trusted review source, reject stale, revoked or self-approval. GitHub enforcement only where owner configures supported controls; do not accept editable local JSON as authorization. Separate explicit flash authorization tied to exact firmware/build and target identity; no automatic flashing. |
| RAC-16 | All | Unified review UI with changed lines, evidence and limitations, remediation suggestions, human decision, audit history and export; no silent rewrites or external model calls. |
| RAC-17 | All | Adversarial qualification: bypass/config tampering, incomplete scans, stale approvals, changed heads/artifacts, malformed input, C/C++ parsing, Windows/Linux, representative Zephyr apps and owner-controlled hardware testing. Document measured coverage and remaining risks. |

RAC-14 and RAC-15 design contracts may be specified early; no strict gate is
advertised until the required checks and enforcement actually exist.
Use existing scanner/provenance/security facilities instead of duplicating them.
If AST/compiler evidence is unavailable, report unknown or advisory evidence
rather than implementing a misleading regex proof. Use reviewed installed
tools, no mandatory new external AI provider or automatic dependency acquisition.

## Per-increment definition of done

* Preserve stable IDs and config compatibility; update registry and documented
  detection scope, including examples of missed cases.
* Identify trust boundaries and security impact before code changes. Include
  passing, failing, ambiguous, malformed and suppression/bypass fixtures.
* Record exact-head test/CI status; do not claim hardware results from host tests.
* Show file/line, rule ID, rationale, severity and evidence. Do not label
  author identity or standards compliance from findings.
* Independent human review; no agent self-approval, auto-merge, or main push.
  Owner performs merges; owner retains physical hardware testing.
* G0 and existing release gates remain unchanged. No claim of certification.

## Future extensions after RAC-17

Architecture-aware analysis of RTOS deadlines, stack budgets, races, deadlock
and priority inversion using build/trace evidence; build a bridge to the
Visual System Designer rather than another model. Optional locally hosted or
explicitly authorized independent AI review may suggest defects, tests and
readability improvements, but cannot grant approvals or modify trusted policy.
Add explainable review suggestions and project-specific rule packs without
silently weakening mandatory checks. Treat all model outputs as untrusted.
