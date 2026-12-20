<!-- SPDX-License-Identifier: Apache-2.0 -->
# Version Manager implementation backlog

Owner requirement: every installed stable Zephyr release, including older releases,
gets its own dependency signature and isolated tools, source, modules and libraries.
Install, verify, repair, uninstall and restore must not change other installations
or user projects. No stable release or hardware qualification is inferred.

## Work packages and acceptance

| ID | Scope | Acceptance |
| --- | --- | --- |
| VM-01 | Deterministic Windows Git checkout | Consistent clone and verification; real edits still rejected; legacy local Git settings preserved. |
| VM-02 | Staging recovery | Locked-folder failure retains evidence; retry reverifies and registers without cloning again; incomplete stages never silently overwritten. |
| VM-03 | Isolated Python entry points | Explicit trusted helper directory; direct invocation works under isolated Python; no global path changes. |
| VM-04 | Release-specific dependency profiles | Read exact upstream tag, Python/CMake/West constraints and requirements; resolve independently; review package provenance, licences and hashes before use. Unknown combinations fail closed. |
| VM-05 | Per-release SDK/toolchain manager | Use verified upstream SDK recommendation and reviewed per-host artifacts, not a universal SDK pin; install only requested toolchains; preserve existing profiles. |
| VM-06 | Compile qualification | Verify the complete resolved profile, build an independent starter project and record artifacts; mark build-ready only on success. |
| VM-07 | Unified version inventory and management UI | Enumerate registered roots and explicitly imported legacy managed roots; show release, path, size, profile, readiness, project bindings and active jobs; expose install, verify, repair and uninstall actions. |
| VM-08 | Safe uninstall/restore | Explicit owner confirmation, valid ownership receipt, complete known project-reference check, exclusive lifecycle lock, no linked or escaped paths; quarantine first, preserve apps and original location, restore only to absent original root. Permanent purge is separate and requires a reviewed owned-file inventory. |
| VM-09 | Interrupted setup/repair | Phase journal, exact profile identity, verified cache and restartable stages; reverify before reuse; never overwrite unknown or modified user files. |
| VM-10 | Multi-release acceptance | Actual Windows and Linux install/build/repair/uninstall/reinstall across older LTS and current releases; compare unaffected environments; hardware testing by owner. |

## Safety and architecture decisions

Use a versioned root per exact release, host and reviewed profile identity. A
content-addressed immutable download cache may be shared only after hash validation;
never share mutable Python site-packages, SDK installations or build directories.
Capture exact source/module commits, interpreter and host-tool versions, SDK and
wheel/archive hashes, licence/provenance records, selected board and build evidence.
A dependency resolver proposal is not installation approval. Unsupported versions
must remain source-only until an independently reviewed profile is available.
Keep existing 4.4 and 4.5 roots in place; do not migrate paths implicitly.

An uninstall plan must inventory known workspace bindings, project-local locks,
launch configurations and active jobs, plus user-declared external projects.
Eclipse cannot prove absence of all external users of a folder. Block on unresolved
references, incomplete inventory, active use or unexpected contents; never claim a
complete machine-wide dependency scan. Prefer reversible same-volume quarantine
with a receipt external to the removed root, and retain all user projects. Do not
recursively delete an existing installation based only on a marker or folder name.
Never quarantine a root containing the currently running tools. No removal is
performed as part of this backlog or the initial reliability patch.

## Integrated PR status (4 December 2026)

PR #18 was merged by the owner. Keep the remaining implementation in a single
continuation draft until the integrated acceptance checklist is satisfied;
do not ask the owner to manually test intermediate builds.
No automatic merge. Current scope:

- VM-01–03: initial source-provisioning reliability fixes; native Windows validation outstanding.
- VM-04: exact-commit requirements discovery, bounded recursive includes and constraints,
  SDK recommendation, Python/CMake minimums, metadata hashes and per-release requirements
  signature. Compares installed candidate bootstrap packages without claiming a reviewed
  release artifact lock. Older requirements.txt fallback. Independent package resolution,
  per-release interpreter selection and artifact review/install remain outstanding.
- VM-05–06: existing reviewed SDK 1.0.1 source-only provisioner is not general SDK
  provisioning or a firmware build acceptance. Still incomplete.
- VM-07: existing version catalogue now discovers immediate managed roots, including
  ready markers, source-only markers, interrupted setups and identity mismatches.
  Recorded state is not live verification. Full management UI and bindings remain outstanding.
- VM-08: no uninstall or deletion action enabled; ownership, project/reference checks,
  lifecycle locking and reversible quarantine/restore remain outstanding.
- VM-09: verified-stage rename recovery and incomplete-stage detection only.
- VM-10: real multi-release native qualification remains outstanding.

Local targeted regression results: 28 release-source tests and 14 catalogue tests
passed on matching modified source blobs. 47 setup-related tests also passed in
the local regression checkout; this is not a complete exact-head package build.
Independent owner review and exact-head CI are still required. Native Windows
MinGit, Eclipse install/management UI, SDK provisioning, compilation and lifecycle
verification have not been demonstrated by these tests. G0 remains open; no
release publication, hardware claims or existing environment removal.

### Reviewed artifact proposal (VM-04/05 continuation)

The new release_profile_lock.py backend runs pip's real dependency resolver
in isolated dry-run mode, using a temporary wheelhouse containing only reviewed,
size/hash-checked, interpreter-compatible cached wheels. It validates distribution
identity and licence-file hashes; rejects direct URLs even in transitive metadata;
disables package indexes, host pip settings, caches and source builds. The output
binds the proposed package closure to the exact Zephyr commit, frozen manifest,
requirements signature, selected interpreter, catalogue digest and SDK record.
The SDK selector requires an exact recommended version, host and toolchain.
No fallback to SDK 1.0.1 on unsupported releases.

The initial production catalogue still contains only the reviewed starter assets
and SDK 1.0.1. Older SDK/package approvals, alternative interpreter provisioning,
reviewed source-wheel receipts (such as Docopt), actual install and build, and
IDE lifecycle integration are not supplied by this proposal. A missing wheel or
SDK profile blocks resolution; the source workspace stays unchanged. This tool
does not set readiness or install packages. Its offline contract assumes the
trusted interpreter/pip and packaged catalogue; it is not an OS sandbox.

Security boundary: reviewed local archives, untrusted upstream requirement text,
ambient pip configuration and resolver report. Controls: PEP 508 parsing,
no direct URLs, hash/notice/identity validation, wheel-only staged bytes, disabled
index/configuration, bounded metadata and report, local selected-archive validation.
Residual risk: trusted Python and pip execute on the host; catalogue review,
dependency vulnerabilities, native tool qualification and Windows runtime tests
remain separate requirements.

Local verification: 6 new targeted tests, including actual pip resolution of
different transitive dependency versions in synthetic fixture wheelhouses.
The release-related test discovery group ran 58 tests successfully. These are
not real Zephyr 3.7/4.5 dependency closures or native firmware builds.

### Offline lifecycle maintenance (VM-08 continuation)

PR #19 was merged by the owner; the remaining work continues on a new draft.
The installation_lifecycle.py backend is deliberately not connected to a live
Eclipse uninstall button. It supports read-only plan generation and explicit
offline quarantine/restore, with full file-content SHA-256 inventory, empty
directories, bounded traversal, an external review digest and an external
transaction receipt. No recursive deletion or purge exists. A same-volume
rename preserves the installation; failed renames retain the original and
receipt for inspection. Restore checks every inventoried file and refuses an
existing destination. Unexpected root entries, links/reparse points, hardlinks,
known in-root projects and overlapping declared project paths block the move.
The original installation path is preserved in the receipt.

The input reference record must describe the complete **known** scope:
schema=1, complete_known_inventory=true, scope (nonempty list of declared
workspace/external-project scopes), unresolved=[] and active_jobs=[]; references
is a list of project records with a nonempty project name and absolute paths
for application locations, setup bindings, launch tools and other known
dependencies. It is not a machine-wide scan. The owner must stop all IDEs,
builds and external tools before an explicitly confirmed maintenance action.
The full reviewed plan digest binds the input scope and byte inventory; it
does not independently establish installation ownership. The sibling lock
serializes this helper only, not setup/build jobs in existing Eclipse versions.

Remaining VM-08 integration: installation-issued ownership receipt, live IDE
reference collection including closed projects and launch configurations,
shared lifecycle locking with setup/build/debug jobs, owner confirmation UI,
project relocation/rebinding, recovery inventory UI and Windows testing.
Concurrent non-cooperating processes and hostile filesystem races are outside
this offline helper contract. Conservative blockers may reject genuine
installations, including legacy setups that still contain Hello World projects.
Quarantine does not reclaim disk space; permanent purge is deliberately absent.

Verification: 11/11 new local regression tests passed on Linux using real
temporary directory moves and restore, including legacy root, unchanged other
version/project, input changes, links, concurrent helper lock, unknown contents,
and simulated rename failure. No actual user installation was touched. The
package verifier now checks exact packaged version-manager helper source bytes.
No native Eclipse package build, Windows rename/junction qualification, actual
ownership attestation or live IDE uninstall has been performed. VM-08 remains
partial; VM-04–06, VM-07, VM-09 and VM-10 also remain incomplete. Keep the
integrated draft open; no intermediate manual test handover or gate closure.


### Isolated package staging (5 December 2026; VM-04 continuation)

PR #19 was merged by the owner at 02:29 GMT. The next integrated draft
adds release_profile_install.py, an explicitly approved offline staging
backend. The caller supplies the exact proposal SHA-256; the backend
recomputes the proposal against the selected source, interpreter, catalogue
and cache and refuses a changed identity. It installs only the selected
hash-checked wheels into a newly reserved profile-specific packages
directory, not the bootstrap Python site-packages. Pip receives local
wheel URIs with required hashes, no index, no dependencies and no bytecode
compilation. The installed metadata must match the exact selected closure.
A completion receipt records PACKAGES_STAGED_ONLY; no runtime activation,
SDK installation, readiness or firmware build is claimed. Failed and
existing profile directories are retained and never overwritten.

Trust boundary: approved local cache and selected managed Python/pip,
untrusted archive metadata, ambient pip environment and incomplete local
writes. A changed digest, duplicate identity, stale approval or incomplete
directory blocks staging. Controls include copied-wheel revalidation,
explicit pip arguments and exclusive destination reservation. The stage
is not an OS sandbox; concurrent external filesystem tampering, complete
lifecycle locking, full installed-file integrity receipts, package
activation, repair/recovery, and independent review remain outstanding.

Four regression tests cover real offline synthetic wheel installation,
unchanged sibling and cache files, tampered wheels, stale approval and
retained failed installs. Local Linux smoke verified the same pip command
and distribution metadata lookup with a synthetic wheel and a path
containing spaces; the exact new test suite and native Windows pipeline
have not yet been executed. Existing alternate release setup still uses
the starter lock as bootstrap; it has not been switched to the new
profile. Older SDKs, actual Zephyr dependency closures, firmware
qualification, inventory/management UI and uninstall/restore remain
outstanding. Keep this draft unmerged until integrated qualification and
independent owner review. No G0 or publication changes.


### Release-owned Python runtime (VM-04/06 continuation)

PR #21 was merged by the owner. This draft adds a separate embedded runtime
under the exact-profile stage, using the cached, reviewed Python archive,
licence hashes and approved interpreter executable identity. The embedded
._pth contains only the runtime standard library, runtime directory and
profile package directory; no site initialization or bootstrap fallback.
An actual interpreter subprocess must report the exact version, executable
and search path before a RUNTIME_VERIFIED_ONLY receipt is written.
The bootstrap Python is not modified. New package receipts record a bounded
regular-file inventory; old receipts without it fail closed. Partial runtime
folders are preserved. The package verifier checks both new helper sources.

This is a runtime preparation backend, not live IDE selection. The only
reviewed interpreter archive is the existing Windows x64 3.13.7 catalogue
entry. West subprocess/script import compatibility, tool entry points,
release-specific SDK installation, starter firmware build, runtime selection,
shared lifecycle locking, recovery for earlier stages and actual Windows
execution remain outstanding. Offline lifecycle inventory still rejects
unrecognized profile directories; do not bypass that blocker. File receipts
assume a trusted local managed root; they are not signed attestations or a
defence against concurrent hostile filesystem modification. Four synthetic
regression tests were added but have not been executed in this turn.
No gate closure or hardware claim. Do not merge before integrated review.


### Release-owned SDK preparation (VM-05 continuation)

PR #22 was merged by the owner. The new release_sdk.py helper recomputes
the exact approved profile, verifies package and runtime receipts and file
inventories, and checks cached SDK archive size, hash and reviewed licence
notices. The current reviewed Windows x64 SDK 1.0.1 x86_64 layout is
installed offline using the existing installer in a new private preparation
root under the profile. The existing root/sdk and other installations are
not used or overwritten. The profile SDK receives a full file inventory
and SDK_PROVISIONED_ONLY receipt; no compiler execution, firmware build,
IDE activation or readiness is claimed. Unsupported layouts fail closed.
The helper acquires the existing offline lifecycle lock; setup, runtime
preparation and IDE jobs do not yet all participate in that lock.

Threat boundary: trusted packaged catalogue, bootstrap interpreter and
extractor, cache bytes, stage receipts and local filesystem. Copied archive
digests and original licence paths are checked; the existing extraction
implementation is reused only for the exact approved layout. Local receipts
are not signed attestations, and hostile concurrent filesystem modification
is outside this contract. Existing and failed preparation directories are
retained (the reused installer's temporary extraction area is cleaned up).
This implementation retains duplicate cached archives and extracted notices
for evidence, so it uses additional disk space. No older SDK catalogue or
layout approval, cross-release compiler qualification, actual Windows
installation, firmware build, IDE integration, or complete recovery has
been demonstrated. Five synthetic regression tests added; not run in
this turn. Package verifier checks the new helper. Independent review
and exact-head qualification are required; no G0 or publication changes.


### Independent starter compile qualification (VM-06 continuation)

PR #23 was merged by the owner. The release_qualification.py helper
recomputes the approved profile, verifies source identity using the
selected runtime, checks package/runtime/SDK inventories and creates an
independent minimal application in a new profile-specific attempt directory.
The reviewed wheel's actual CMake/Ninja executables, profile Python and SDK
are selected explicitly; an allowlisted environment excludes ambient
credentials, proxies and tool overrides and uses private home/temp folders.
It builds qemu_x86/atom with external modules disabled, without selecting
or modifying an existing user project. The CMake cache must record the
expected compiler, CMake, Ninja, Python and source paths; the output must
have an executable x86 ELF header. Source and tool inventories and the
starter source hashes are checked again before a success receipt is written.
The receipt records firmware SHA-256 and scope, not hardware or general
board qualification. An attempted build is retained, with its request;
a failed build never receives a success receipt. No .zew-ready marker
or IDE selection is created.

Trust boundary: explicitly approved release sources and tools may execute
local build code; this is not an OS sandbox or guaranteed network isolation.
The helper excludes ambient environment overrides and disables Git network
protocols, but cannot prevent arbitrary trusted build code from networking.
Receipts are local evidence, not signed attestations; external concurrent
filesystem tampering and full cross-process locking remain outstanding.
The current fixed x86 board, SDK 1.0.1 layout and selected wheel binary
paths must be qualified on Windows. Embedded Python sibling-script import
support and prevention of child bytecode writes are not yet demonstrated;
the strict inventory checks may block a real compile until those are
addressed. The available reviewed wheel catalogue still has unresolved
real-release dependency closure gaps. Five synthetic regression tests
added, not executed in this turn; no native build, real release ELF,
hardware or exact-head CI success is claimed. The package verifier checks
the helper. Runtime/SDK selection, recovery, older releases, lifecycle
integration, management UI and full qualification remain outstanding.
Independent review required; no G0 or publication changes.


### Embedded runtime compatibility (VM-04/06 continuation)

PR #24 was merged by the owner. A release-owned Python now loads a
trusted profile-local ZIP startup hook through its explicit ._pth.
It disables bytecode writes before loading other modules, adds the
sibling directory only for direct managed Zephyr scripts (not arbitrary
working directories or foreign scripts), and keeps the existing reviewed
runtime paths ahead of it. Package directories are not site directories
and their .pth files are not processed. The startup probe checks the
exact search paths, isolation, disabled user site and bytecode, and a
startup-policy marker. It deliberately runs without -B to test the hook.
SDK/build qualification refuses legacy runtime receipts without this
policy; existing runtime directories are not overwritten. A list_boards
preflight exercises direct script imports before the firmware compile.
The package verifier covers the new hook.

The regression fixture exercises ZIP startup import, managed sibling
imports, foreign-script exclusion and no bytecode generation in a
subprocess. Tests are added/updated but not executed in this turn.
Native Windows embedded Python startup, actual Zephyr board discovery
and firmware compilation remain unverified. Existing staged runtimes
need reviewed recovery, not automatic replacement. Older SDKs and
real-release dependency closure, management UI and full lifecycle
qualification remain outstanding. No release gate or publication change.


### Version Manager UI integration (VM-07 continuation)

PR #25 was merged by the owner. The Tools and Setup menu now includes a
Zephyr Version Manager dialog. It can inspect a selected managed root
or up to 200 immediate children of a selected directory, without executing
their tools during discovery. Marker states are recorded evidence, not
live verification. The existing setup wizard remains the new-release
entry point. For an explicitly trusted alternate root the dialog can
review the exact cached package/SDK proposal, stage packages, prepare the
isolated Python and SDK, and request a starter firmware qualification.
Each stage requires confirmation bound to the reviewed digest, and the
backend independently verifies that digest. Commands are argument arrays,
using explicitly selected managed Python/Git and packaged helper copies
in a fresh temporary directory. Jobs are cancellable, and the UI checks
existing setup/build activity and acquires the root's existing installer
file lock. These controls do not establish complete cross-process locking.
The bridge returns compact status records, not large file inventories.

No automatic IDE activation, migration, repair, quarantine, restore or
deletion is enabled. Existing roots and user projects are not rebound.
Native Windows UI/package execution, actual firmware build, package/SDK
catalogue coverage, comprehensive inventory (sizes, project bindings and
profile details), recovery, ownership attestation and shared lifecycle
locking remain outstanding. The UI currently requires local reviewed
cache inputs and a source-only managed root; a missing cache or invalid
stage fails closed. Four bridge regression tests added but not executed
in this turn. The package verifier includes the new Python bridge.
Independent review and exact-head CI are required. No G0 changes.


### Reversible profile recovery and lifecycle inventory (VM-08/09 continuation)

PR #26 was merged by the owner. The offline lifecycle inventory now
recognizes exact profile directory names only with a matching reservation
record or legacy successful package-stage receipt. Newly reserved stages
write their release/profile identity before package installation, so an
interrupted stage can be reviewed. Unknown top-level profile entries,
links, hard links, embedded Eclipse projects and incomplete known project
reference inventories still block maintenance. Package and runtime
preparation now acquire the same sibling lifecycle lock used by SDK,
qualification and recovery. The existing Java setup/build/debug jobs
are not all participants in this lock.

The new profile_recovery.py offline helper reviews the selected stage's
complete file inventory, records a plan digest, and moves only the
reviewed profile directory to a same-volume sibling quarantine. The
source checkout, bootstrap, cache, root SDK and other versions remain
in place. This makes the original profile destination available for
a separately reviewed retry. Restore requires the original root and
reference inventory to match, the original destination to be absent,
and the quarantined bytes to match. A failed move retains the original
and the receipt. No recursive deletion or permanent purge is available.
A newly created unowned or pre-reservation legacy failed directory
remains a manual-review blocker. Root uninstall still uses the existing
offline helper and retains its conservative project/reference blockers.
An owner must stop all IDEs and external jobs and use an independent
trusted interpreter outside the installation for maintenance.

Also corrected the runtime archive lookup to the SetupWizard's existing
cache/python.zip filename; the reviewed archive SHA-256 and licence checks
remain unchanged. Six new recovery tests and an updated staging fixture
were committed. Tests and native Windows execution are not verified in
this turn. Recorded ownership is not a signed attestation; local trusted
filesystem, complete declared reference scope and no external concurrent
mutation remain assumptions. Live destructive UI controls, installation
root ownership, comprehensive project/launch reference discovery,
automatic retry orchestration, old SDK/catalogue support, and multi-release
Windows qualification remain outstanding. No G0 change or merge by agent.


### Consolidated preparation, verification and offline maintenance (VM-04/07/08/09)

PR #27 was merged by the owner. This continuation adds a single
Prepare and qualify all action and a separate Verify existing profile
action. One lifecycle lock covers the whole pipeline. Each existing
stage must have a matching receipt and inventory before reuse; missing
stages can be prepared, but an interrupted or modified stage is
preserved and blocks automatic continuation. The compile verifier
rechecks exact source identity, tool inventories, starter sources,
CMake tool selections and ELF digest. No IDE readiness or hardware
success is inferred from implementation of this path.

The resolver can now validate the existing locally generated Docopt
wheel against the reviewed source archive and local build receipt.
Executable and licence bytes must match, archive membership is
restricted to the reviewed module and bounded metadata, and RECORD
hashes and wheel identity are checked. This does not supply new upstream
package approvals or build source code in the resolver.

New installer-created roots receive an exclusive reservation receipt.
Existing roots are not silently adopted. The Version Manager exports
a fresh external offline maintenance kit for repair, uninstall and
restore, including a draft reference inventory of all current workspace
projects, recorded setup bindings, closed-project and launch review
blockers, and known active jobs. The draft is always incomplete;
external references, local locks, linked resources and launch arguments
must be reviewed by the owner. The separate offline console requires
the exact root, approved inventory hash and OFFLINE confirmation before
calling the reversible maintenance backend. No recursive deletion,
purge, automatic project migration or live uninstall is provided.
Legacy marker-only roots still require explicit ownership review;
the new reservation record is local evidence, not signed attestation.
The export does not prove that all processes stopped or that references
outside the declared workspace have been discovered.

Twelve new regression tests were added (five pipeline, four source-wheel,
two console and one root reservation); they have not been executed in
this turn. Package verifier includes the pipeline and offline console.
No native Windows/Eclipse or Linux release install/build acceptance,
real firmware build, old SDK/catalogue approval or hardware result is
claimed. The current Windows x64 1.0.1/x86 profile remains the only
reviewed SDK layout, and the real release dependency closure must still
resolve. IDE registration of a qualified alternate profile, complete
shared setup/build/debug locking, comprehensive reference resolution,
and VM-10 multi-release acceptance remain blockers. Keep the
continuation draft open for exact-head CI and independent owner review.
No G0, branch protection or publication changes.


### Explicit compile-qualified IDE registration (VM-06/07 continuation)

PR #28 was merged by the owner at 03:49 UTC. All three recorded PR
workflows failed; representative security regression, package and Java
CodeQL jobs had no recorded steps and their log requests returned 404
BlobNotFound. The failure cause is not established. No checks or gates
were disabled, and no successful execution is inferred.

The new register action first performs exact profile, source, runtime,
SDK and starter firmware reverification under the lifecycle lock. It
records the selected profile, source lock and compile receipt digests
and exact relative tool paths in an exclusive registration.json inside
the profile directory. A conflicting or modified registration is never
overwritten. A root with multiple registrations is rejected. The
existing source-only marker stays unchanged; no global .zew-ready
marker or legacy environment.properties is created. Existing project
bindings and preferences are not updated by registration.

Project Properties can explicitly select a registered root. Only
qemu_x86/atom is offered and accepted, matching the current minimal
compile qualification. Existing explicit project bindings no longer
fall back automatically to another root when unavailable; registered
alternate roots are excluded from automatic default discovery. Project
build outputs include the entire profile digest, so the existing
board/configuration cache is not reused across releases. Before the
native builder builds or cleans, it revalidates the registration and
runs the exact profile verification using packaged helpers and the
root's trusted bootstrap. The actual application CMake cache must
identify the registered compiler, CMake, Ninja and Python; missing or
foreign selections block artifact publication. Alternate profiles do
not run legacy automatic board/host-tool provisioning or create legacy
path aliases, and their PATH excludes the root's legacy board Python.
Direct Windows paths are used; the special path/space handling still
requires native qualification. The registration record is included in
offline lifecycle inventory; the existing build-session lock file is
also recognized. The offline owner/reference checks still apply.

Five new registration regression tests were added but not executed in
this turn. Java compilation, native IDE selection/build/clean, actual
Windows firmware qualification, older SDKs and complete catalogue
coverage remain unverified. The registered profile only supports the
reviewed minimal x86 compile scope; other targets, extra host tools,
migration trial support, flash/debug and hardware operation are not
qualified. The build-session and profile lifecycle locks do not yet
cover all setup/build/debug paths as a single cross-process lock;
maintenance still requires all IDEs and external tools stopped.
Local receipts are not signed attestations. VM-10 Windows/Linux
multi-release qualification and comprehensive reference resolution
remain open. Independent owner review and exact-head CI required.
No G0/branch protection/publication changes and no merge by agent.


### Legacy Windows SDK compatibility (VM-05 continuation, PR #29)

The release SDK selector and installer now distinguish the pre-1.0
Windows x64 0.16/0.17 archive naming and top-level x86 compiler layout
from the existing SDK 1.0.1 gnu/ layout. The 0.16.8 and 0.17.4 upstream
setup templates use toolchain_windows-x86_64_<target>.7z and extract
that archive into the SDK root. Sources:
https://github.com/zephyrproject-rtos/sdk-ng/blob/v0.16.8/scripts/template_setup_win
https://github.com/zephyrproject-rtos/sdk-ng/blob/v0.17.4/scripts/template_setup_win

The packaged legacy-sdk-catalog.json separates discovery candidates
from reviewed profiles. The candidates record the asset names and
sizes from official release API metadata; 0.17.4 also has API-published
SHA-256 values. The older 0.16.8 asset metadata has null digest values
and the SHA-256 manifest could not be retrieved during this turn.
No candidate is approved: actual archive content, notice inventory,
licence review and native extraction/build evidence remain required.
Only explicitly reviewed archive pairs may be selected; there is no
fallback to the current SDK. The selected legacy catalogue is included
in the profile identity, while current SDK 1.0.1 proposal identity is
unchanged.

For a future approved legacy record, the installer extracts the exact
hash-checked archive pair in a new private profile preparation directory,
checks bounded paths and expansion, rejects duplicate/colliding names,
links and unexpected archive roots, checks notice bytes and the SDK
version, and assembles the native legacy toolchain directory. It never
runs setup.cmd or changes global CMake registration. The actual SDK
layout is selected explicitly by qualification and IDE registration,
not inferred from another installation. Both generations remain limited
to the existing x86 qualification target. Existing root SDKs remain
unchanged. Acquisition of new reviewed artifacts is not added here;
the profile preparer still requires a verified local cache.

Local regression evidence: all 4 tests in test_sdk_compatibility.py
passed in a temporary Linux test checkout. Both source and test bytes
matched the exact committed Git blob IDs
d881d5ae0adacda8d6c0f3db1416dd8c1a01a224 and
d11048d6569f58e1a60eec3c99450aeb6d02d67d.
This verifies synthetic layout/catalogue and archive-member validation
only, not actual py7zr extraction, real legacy SDK qualification,
Java compilation or whole-PR CI. PR #29's earlier three workflow
runs were reported failed; no success is inferred. Older SDK
archive/licence approval, compatible Python/package catalogues, explicit
artifact acquisition, additional board support and VM-10 actual
Windows/Linux acceptance remain outstanding. Independent review,
exact-head CI and hardware testing by the owner remain required.


### Reviewed dependency acquisition and legacy review evidence (VM-04/05 continuation)

The Version Manager now provides Review required downloads and Download
reviewed artifacts actions. The read-only acquisition plan validates the
selected exact source checkout, requirements, interpreter and packaged
catalogue. The user approves a separate acquisition digest; a changed
source, catalogue or plan blocks downloads. The downloader acquires
missing compatible reviewed catalogue wheels, the approved Docopt source
archive, the exact reviewed embedded Python bootstrap archive and the
selected reviewed SDK archive pair. This is candidate acquisition, not
the final solved dependency closure: the existing offline resolver
still determines the actual package profile and separately requires
approval before installation. Acquisition does not execute a source
build or regenerate a missing Docopt wheel/provenance record.

Downloads use explicit HTTPS origins and restricted redirects, no ambient
proxy settings, bounded size/time and SHA-256 verification. Private
temporary files are published by exclusive same-volume hard-link
creation, then the private name is removed. Existing invalid cache
files and concurrent destinations are preserved rather than overwritten.
An interrupted acquisition can reuse successfully verified entries.
Legacy SDKs use cache/sdk-v<version>/ so identical toolchain filenames
cannot collide; the existing 1.0.1 cache locations and profile identities
are retained. The publication mechanism requires a filesystem supporting
hard links (e.g. NTFS); other filesystems fail closed. Native Windows
download/publication, proxy-restricted network and full IDE flow are
not yet qualified. No downloads occur before explicit approval.

The new sdk_review_evidence.py helper can inspect authenticated local
candidate archives, validate bounded archive membership, extract candidate
licence/notice files, and record exact notice hashes and text without
executing binaries. It emits REVIEW_EVIDENCE_ONLY and never promotes a
candidate to reviewed_profiles. Name-based notice discovery is not a
complete licence analysis. SDK 0.17.4 has upstream API SHA-256 values
already recorded; SDK 0.16.8 still lacks authenticated archive hashes.
Actual archive access was blocked in this environment (DNS failure in
the local container; official release downloads and manifest could not
be retrieved). Neither candidate was reviewed from actual bytes or
approved. The review helper requires py7zr and authenticated archives;
it was not run against real SDK artifacts. Both older SDKs remain
uninstallable by the production acquisition path until independent
artifact and licence review is complete.

Verification: six synthetic acquisition regression tests passed in a
temporary Linux fixture checkout using the exact committed acquisition
module, SDK compatibility module and test blobs
e3eb328a472494d7f26f2eaf6a60a4fcdf8683c3,
df97a14cfadb20862d832eab9eeaf4922753c7dc and
516f1b92690b01f461d9ed77335d579ae06e2ec3 respectively.
The fixture used reduced lifecycle/resolver/source dependency helpers,
a simulated HTTPS response and actual temporary filesystem operations.
This is not a full-repository test, real network test, Java build or
native firmware qualification. Exact-head CI, older SDK approval,
additional reviewed Python/package candidates, and Windows/Linux
multi-release acceptance remain outstanding. Keep PR #29 draft.


### Direct upstream SDK use — maintainer clarification

The maintainer requested removal of the extra manual licence preapproval
for ordinary upstream SDK downloads and local firmware development.
This supersedes the earlier legacy-candidate requirement to perform a
redistribution-oriented notice review before local installation. It does
not approve redistribution, change upstream licence terms, approve a
Workbench release, or waive existing engineering/security gates.

For the two supported legacy Windows x64/x86 SDK candidates, selection
now distinguishes the upstream-download-local-use-only policy from
reviewed redistribution. The exact official version, archive names,
sizes, published SHA-256 and HTTPS origin remain required. SDK 0.17.4
uses the pinned upstream release API hashes. For SDK 0.16.8, the
Version Manager's explicit Retrieve official SDK checksums action
fetches the exact source-recommended official release sha256.sum,
checks its published size, strictly parses both unique archive entries,
and stores it exclusively in the version-owned cache. No archive
checksum is guessed, and review/verification remains offline. The
checksum record is bound into the selected profile identity. This
relies on upstream HTTPS and a trusted local cache; the older manifest
does not have an independently pinned digest or signature here.
Actual manifest retrieval could not be exercised in this environment.

Existing 1.0.1 and Python artifact review policies are unchanged. All
upstream files, including licence notices, are preserved during SDK
extraction, with a notice-candidate inventory recorded; this is not a
complete licence analysis. No SDK binaries are bundled with Workbench,
and this change grants no redistribution clearance. No automatic
execution of SDK setup.cmd, SDK substitution, global registration,
installation overwrite or new board qualification is introduced.

Five new repository regression tests were added. Five corresponding
local fixture checks passed using exact committed sdk_compatibility.py,
release_acquisition.py and legacy-sdk-catalog.json blobs
ae3cf79f162efbd2ff1610f29997d7fa8ce96804,
c6de8fe9cf18bac5c32522425b9c5ee700fb8b01 and
739b7b7dbab3e175ba67cd15f097c507c6bca29b, with reduced lifecycle and
resolver dependencies and simulated HTTPS. The full repository tests,
Java UI, real SDK downloads/extraction and native firmware builds
remain unverified. Additional SDK releases/hosts/targets and Python
catalogue coverage remain open. The owner must independently review
PR #29; no automatic merge, publication, scanner or gate changes.


### Offline dependency closure repair

PR #29 was merged by the maintainer. The exact PR head and main
f4e58c3148bec28c0af483e7b81611842bc7287c both report failed CI runs.
Representative package, security regression and Java CodeQL jobs have
empty step lists and their log requests returned 404 BlobNotFound.
The failure cause remains unknown; no claim is made that this change
fixes those CI failures.

A separate concrete resolver defect was identified: the Docopt receipt
filename regex omitted hyphens in the wheel compatibility tags. This
rejected ordinary docopt-0.6.2-py3-none-any.whl names. The corrected
regex is followed by the existing wheel filename/metadata verification.

Approved artifact acquisition now materializes the missing Docopt wheel
from the exact hash-verified 0.6.2 source module and MIT licence with
deterministic ZIP metadata and RECORD hashes. No setup.py or source
build backend is executed. The generated wheel is verified with the
same source-byte and licence verifier used by the offline resolver.
The original source archive and existing valid local wheel receipts
are retained. Exclusive publication prevents overwrites, and a missing
receipt can be recovered only when a pre-existing wheel exactly matches
the deterministic reconstruction. Acquisition already holds the
lifecycle lock; read-only profile preview does not generate files.
Other source packages and unreviewed package versions remain blocked.

Four repository regression tests added, including real offline pip
installation of a synthetic wheel. A local reduced Python fixture
with the new materializer and existing verifier copied from the
repository exercised five checks: generation/idempotence, interrupted
publication recovery, real offline pip installation, preservation of
a conflicting wheel, and rejection of tampered source. The initial
fixture failed on the hyphen regex; all five passed after the fix.
This is not a complete repository checkout or a native Windows build.
Actual Docopt upstream archive, complete transitive closure, real
legacy SDK extraction, Eclipse build and multi-release acceptance
remain unverified. No gate changes, publication or merge by agent.


### Compile evidence and stable profile verification

After the owner merged PR #31, verification was tightened without
changing the existing profile digest or receipt format. The recorded
and freshly resolved proposals must match except for the advisory
list of unused, uncached candidate wheels. That list is not included
in the profile fingerprint; downloading an unused reviewed candidate
must not invalidate identical installed packages. All other proposal
fields and the exact installed package inventory remain checked.

The compile verifier now checks the ELF class and machine pair, exact
executable header sizes, bounded program/section header tables and
load-segment bounds. The entry point must be backed by file content
inside an executable PT_LOAD segment. Magic-only/truncated files and
foreign architectures are rejected. This strengthens structural
evidence only, not target execution or firmware provenance attestation.
The receipt fields remain unchanged and old receipts are rechecked
against the stronger structural validation. The helper is included
in the packaged UI and update-site verification.

Four new standalone ELF tests passed in a local Linux checkout of
the exact committed helper and test blobs
aa963ed0b7f2ce8a48a6bb930b0be2eea9571c68 and
d38ca41a4d02b02936e4f15021a7d506306b6df1.
The helper also accepted a real host x86-64 executable compiled with
cc -no-pie. The additional runtime advisory-list regression and
updated integration fixture have not been executed in the full
repository. No Zephyr SDK compile or Windows/Linux multi-release
installation is claimed. PR #31 CI reported all three workflows
failed; the package job 145544458218 has an empty step list and its
logs returned 404 BlobNotFound. The cause is still unknown. No
changes to existing gates, scans, hardware qualification or
publication; independent review and exact-head CI required.


### VM-10 — automated native multi-release acceptance

The owner identified the recurring CI failure as a billing issue. Treat
this as an infrastructure blocker reported by the owner, not as a
diagnosed source-code defect. Do not disable or bypass existing checks.

The opt-in scripts/qualify_version_manager.py harness and
Multi-release Version Manager qualification workflow use three fresh,
independent source-only Windows x64 roots on one machine. Exact upstream
SDK_VERSION files at Zephyr v3.7.0, v4.3.0 and v4.5.0 specify SDK
0.16.8, 0.17.4 and 1.0.1 respectively. These are deliberate coverage
points for the supported SDK layouts, not a claim that every patch
release or LTS update is already supported.

The default command is a read-only plan. With explicit --execute it
uses the pinned Windows bootstrap, production source installer,
official checksum retrieval (where needed), reviewed artifact
acquisition, exact profile resolution, prepare-and-qualify, independent
reverification and explicit registration actions. Each release has
its own root, cache, runtime, SDK, build and child-process HOME/temp
directories. The harness uses the existing CI bootstrap downloader
and its byte-pinned policy; its initial bootstrap network operation
is not an OS sandbox. A successful result requires matching exact
profile, board and ELF identities from build, reverify and registration,
distinct profiles across releases, and unchanged full inventories of
completed roots after subsequent installs. Failed stages retain logs
and scratch roots. A timeout stops the matrix; inspect possible
remaining processes before maintenance. No existing installation or
user project is selected. No flash/debug, implicit project migration,
deletion, publication or hardware execution takes place.

Run on a native Windows x64 host with sufficient storage and time,
using a NEW absolute scratch directory outside the checkout:

    python scripts/qualify_version_manager.py --output C:\Qualification\zew-matrix
    python scripts/qualify_version_manager.py --output C:\Qualification\zew-matrix --execute

The parent directory must exist. The workflow_dispatch-only CI job
runs this same harness, retaining qualification.json and phase logs.
It is not a new required branch-protection check, does not publish
anything, and was not dispatched during this turn. The hosted runner
may have insufficient storage/time for three full source workspaces;
an appropriately provisioned Windows host may be required.

Eight orchestration tests passed in a local Linux fixture with exact
committed script/test blobs cf56ab20ad2f26fe8abc63e39154e248677ff1b6
and c42a61170aca2c1c6a5f96f70dd7e756bbb82922. The fixture used the
lifecycle helper's reduced stdlib functions, actual temporary files,
and mocked native installs and inventory; it exercises read-only
planning, result validation, successful and failing matrices,
duplicate profiles, cross-root mutation, timeout and host checks.
The actual Windows matrix has not run. Full dependency resolution,
native extraction, actual Zephyr firmware, Eclipse project selection,
repair/uninstall/reinstall acceptance and Linux provisioning remain
unverified or incomplete. VM-10 remains open; this is an automated
acceptance path, not a passing native qualification result.
Hardware testing remains with the owner. No change to G0 or existing
gates, no merge by agent.


### VM-10 — automated lifecycle acceptance

After the maintainer merged PR #33, the native qualification matrix now
supports an explicit --lifecycle option. The manually dispatched Windows
workflow exposes this option (enabled by default). It runs only on the
fresh matrix-owned scratch installations and requires the exact newly
issued reservation record. Never use it on existing user installations.

For each release, the harness exercises the production maintenance backends:
reject a known project reference; quarantine and restore a healthy profile
byte-for-byte; append corruption to the disposable firmware and require
the actual profile verifier to reject it; quarantine the damaged profile
and rebuild/re-register the exact profile; quarantine the entire root and
restore to its original path; quarantine again and perform a fresh normal
install/build/registration at the now-absent path. The fresh installation
must reproduce the exact source, frozen manifest and dependency profile
identity, with a new root reservation. Firmware digests need not be
identical across builds. Old payloads, other completed installations and
a synthetic external application are checked for preservation. Existing
restore destinations are refused. No purge or disk reclamation occurs.
The test's declared reference inventory covers only its disposable fixture,
not actual user workspaces. Whole-root restore now also checks the reviewed
reference inventory again; a changed or missing record blocks restoration.

To avoid nondeterministic Docopt wheel identities between new alternate
source installations, their bootstrap uses the shared deterministic,
source-byte-verified materializer instead of executing setup.py from
the upstream sdist. PyYAML joins the existing pinned bootstrap metadata
dependencies only for alternate source setups. Eclipse copies the
additional trusted helpers. The pinned starter setup and already-valid
local Docopt wheels retain their previous behavior. The installer change
has a routing regression test, not yet executed in a full checkout.

Native execution (new external scratch parent, sufficient disk space):

    python scripts/qualify_version_manager.py --output C:\Qualification\zew-lifecycle --lifecycle
    python scripts/qualify_version_manager.py --output C:\Qualification\zew-lifecycle --lifecycle --execute

Success requires MULTI_RELEASE_LIFECYCLE_VERIFIED, not just successful
compilation. Scratch roots, old payloads and logs are deliberately retained;
this requires substantially more storage and time than the compile-only
matrix, and may exceed hosted runner limits. No workflow was dispatched.

Local verification: 14/14 tests passed using the exact committed
qualify_version_manager.py (f849fcb86b56edd11a4ff95bb3afbf271f3af622),
qualify_version_lifecycle.py (228eb27e35cfe9f0bdbf99249540fb19b7758fa3),
test_qualify_version_manager.py (0f39bf4e5773e81277534fbff20ff30d6c59af6f),
test_qualify_version_lifecycle.py (3fdbae393f119c57054f660be74662eb490ba661),
installation_lifecycle.py (8cd8ae716326849262ceac44257a7b937fba8e27),
and profile_recovery.py (768a8899fd954cb4efc7803b384d0c53e1c23b30).
These tests used real Linux filesystem operations and production maintenance
backends with synthetic builds/reinstall callbacks; orchestration failure
paths mock native installation. An additional direct backend check passed
for changed-reference restoration refusal and subsequent successful restore.
Actual Windows installer/SDK/firmware lifecycle acceptance, full repository
tests, Eclipse integration, Linux provisioning and real project-reference
discovery remain unverified. CI billing blocker acknowledged as reported
by the owner; no existing checks, G0, hardware or publication gates changed.
No merge by agent.


### Native Linux installation and compile qualification (VM-10 continuation)

A separate native Linux x86-64 CLI now provisions the selected release
in a new root: scripts/linux_version_manager.py. It is not the Windows
installer with changed executable suffixes. It uses a trusted host
Python 3.12+ with pip, venv, packaging and PyYAML; native distro Git and
system utilities; separate copied-executable virtual environments for
bootstrap and selected release dependencies; explicit source and tool
identity; and no global pip, PATH, registry or system package changes.
The distro interpreter's standard library, dynamic loader and system
utilities are shared trusted host dependencies, not an independently
bundled Python distribution. Linux source commands use private HOME and
temporary directories and a fixed system utility PATH.

Linux package acquisition reuses compatible previously reviewed
universal wheels and the reviewed deterministic Docopt wheel. It
requires an external, independently reviewed Linux wheel catalogue
with schema 1, host linux-x86_64, packages containing exact package
name/version/file/size/sha256/url, review=approved-build-use,
mandatory_fees=false, and license_files path/SHA-256 records in the
existing setup-lock package-record format. The catalogue digest requires
explicit approval. Unknown wheels and source-build fallback remain
blocked. Native Linux platform wheel records have NOT been populated
or reviewed in this change; this is a real remaining prerequisite,
not a completed unattended Linux installation. The installer downloads
only compatible reviewed candidates, resolves the bootstrap closure
offline and resolves the release closure with the selected interpreter.
The profile signature includes source/manifest, exact wheel closure,
interpreter and Git executable hashes, catalogue and SDK identity.

The Linux SDK backend supports the same exact three SDK generations
using official Linux minimal and x86 compiler tar.xz release assets.
Sizes and 0.17.4/1.0.1 SHA-256 values were verified against the official
sdk-ng release API; 0.16.8 requires the official sha256.sum manifest
over authenticated upstream HTTPS. This is a local-use policy, not
redistribution permission. Archives are extracted privately with
bounded member counts/expansion, no external paths or special files,
internal relative symbolic links checked after extraction and archive
hard links materialized as independent regular files. Native archive
root layout and actual SDK/host utility compatibility still need
execution against upstream bytes. CMake cache/tool checks, exact source
reverification and executable x86 ELF evidence are required before
writing a compile-only receipt. No .zew-ready or automatic Eclipse
binding is created.

Example invocation on a native Linux host, with an already reviewed
external catalogue and an existing scratch parent:

    python3 scripts/linux_version_manager.py --root /opt/qualification/zephyr-4.5.0 --release v4.5.0 --catalogue /path/to/reviewed-linux.json
    python3 scripts/linux_version_manager.py --root /opt/qualification/zephyr-4.5.0 --release v4.5.0 --catalogue /path/to/reviewed-linux.json --approve-catalogue <exact-sha256-from-plan> --execute

scripts/qualify_linux_versions.py orchestrates the same three-release
matrix in new roots and compares complete read-only content/mode/link
inventories between installations. It has plan and explicit execute
modes with the same external catalogue and approval arguments. It
cannot mark the matrix successful if any selected release fails.
Linux lifecycle mutation is deliberately not enabled: native venv/SDK
links require a separately validated maintenance inventory and restore
contract. Windows maintenance safety checks have not been relaxed.
Linux Eclipse integration, resume/repair/reversible uninstall/restore
and native multi-release execution remain open. No new CI gate or
workflow dispatch, no hardware or release claim.

Six Linux fixture tests passed locally using the exact committed
linux_sdk.py blob e03c81c5eb59a6a64adfc307291e88d4d1d8a9d7 and
test_linux_version_manager.py blob 9b0ce78fd197c2b37987eda63f358bf3ffceeaba.
The local fixture used extracted unchanged plan and snapshot functions
and the production stdlib lifecycle helper; tests exercised real
synthetic tar extraction, internal links, copied hard-link aliases,
unsafe path/device rejection, read-only planning and inventory change
detection. This is not execution of the full installer or matrix.
Upstream network access is unavailable in the local environment
(DNS resolution failure). Actual Linux package reviews/downloads,
SDK extraction, firmware compilation, full native Windows acceptance
and Eclipse integration remain unverified. No merge by agent.


### Linux native wheel catalogue review workflow

The native Linux installer now has a companion review-evidence collector,
scripts/linux_wheel_catalogue.py. It uses the selected Linux interpreter's
wheel compatibility tags, exact PyPI release metadata and verified SHA-256
bytes. No wheels are executed. It records actual METADATA and licence
notice candidates with hashes and text. Missing compatible versions are
reported instead of substituting newer or unreviewed packages. The
--from-lock option seeds exact versions from the existing native wheel
records in setup-lock.json; additional exact package==version arguments
can be supplied when the release resolver identifies missing dependencies.

On the intended Linux x86-64 host, run (new evidence directory):

    python3 scripts/linux_wheel_catalogue.py collect --from-lock --output /path/to/linux-wheel-evidence

The resulting evidence.json and decisions-DRAFT.json do not approve any
artifact. An independent reviewer examines the actual wheel notices,
upstream terms and dependencies and fills the reviewer and approvals
fields in a separate decisions file. Each approval includes the exact
wheel sha256, review="approved-build-use", mandatory_fees=false, a
nonempty rationale and the selected applicable license_paths. The
evidence_sha256 must remain unchanged. Review is for local build use,
not redistribution clearance. Then run:

    python3 scripts/linux_wheel_catalogue.py promote --evidence /path/to/linux-wheel-evidence/evidence.json --decisions /path/to/decisions.json --output /path/to/reviewed-linux.json

Promotion is offline, rechecks the evidence digest and actual cached
wheel bytes, and writes an exclusive catalogue in the Linux installer's
existing schema. The catalogue's file SHA-256 is subsequently approved
in the existing native installer/matrix. Notice discovery is a bounded
name-based aid, not complete licence analysis. The initial collection
does not guarantee the final dependency closure. Additional exact
candidate reviews may still be required.

Five synthetic regression tests were added for platform selection,
archive/notice evidence, path rejection and explicit promotion. They
have not been executed in this turn. No actual upstream wheel collection
or independent Linux artifact approval has been completed. Native Linux
compile/IDE/lifecycle acceptance, real Windows matrix execution and
hardware qualification remain outstanding. CI billing blocker
acknowledged; no changes to existing gates, no merge or publication.


## Implementation chapter handoff — bounded scope and final acceptance

The owner requests ending incremental Version Manager development and
moving on to other Workbench chapters. This is an implementation handoff,
not closure of unverified acceptance gates. Keep the remaining changes
in PR #38 for owner review. No publication or merge by agent.

Linux now has a separate native whole-root maintenance CLI,
scripts/linux_version_maintenance.py. New Linux installations record
a root reservation bound to the exact installation request, original path
and release. Existing Linux roots without this receipt require manual
review; no ownership is inferred from their name or marker. Maintenance
requires explicit complete known references, a reviewed digest, independent
Python and helpers outside the selected installation, stopped IDE and
external processes, an exclusive sibling lifecycle lock, and a bounded
inventory of file bytes, modes and internal relative link targets.
Unexpected top-level content, embedded Eclipse projects, hard links,
external/invalid links, detectable mounts and special files block the
move. This is not a machine-wide scan or OS sandbox. Quarantine and
restore use Linux renameat2(RENAME_NOREPLACE); unsupported systems
fail closed. Restore checks the original reservation, payload and
reference inventory again and never replaces an existing path. Nothing
is purged. Repair means retaining the whole damaged root in quarantine
and performing the normal installation at its original absent location,
not in-place edits or profile-level Linux repair. If reinstall fails,
retain both roots and review maintenance before restoring the original.

The native Linux matrix accepts --lifecycle in addition to --execute.
It attempts same-path quarantine/restore, a second quarantine followed
by fresh install/compile, checks the same profile identity and new
reservation, and checks retained payloads and earlier installations.
This is unexecuted native acceptance logic. In Eclipse Version Manager,
Linux roots are now discoverable and clearly labeled as CLI-managed.
Windows-only actions are disabled for these roots and on non-Windows
hosts; the dialog directs users to the trusted checkout Linux CLI.
Native Linux project binding/build activation is NOT implemented or
qualified. Existing Windows behaviour remains intact. Do not present
Linux CLI support as a complete Eclipse Linux IDE.

Six new real Linux filesystem regression tests passed with matching
Git blobs linux_inventory.py 2e8e0c39325a16174347090821c045070b72fd67,
linux_version_maintenance.py d25a8fb497321a7492b57a8b53456e40341c2947,
test_linux_version_maintenance.py a35d6a467d591e8f45b3cd1c04bf1017caaf9473.
The local fixture used a reduced copy of the required production
stdlib lifecycle helper functions, not a complete repository checkout.
The tests exercise actual atomic directory moves, restore and reference
checks, link preservation, stale approvals and refusal of overwrites.
The catalogue tests, Java UI, full repository suite, and native
reinstall/firmware matrix have not been run.

Final acceptance checklist (run together, not manual tests after every
small patch):

- Obtain complete reviewed Linux dependency catalogue and resolve
  actual release closures. Review remaining missing Windows artifacts.
- Run existing exact-head CI when the owner-reported billing blocker
  clears; keep all existing checks and gates unchanged.
- Run the automated Windows three-release compile/lifecycle matrix.
- Run the Linux three-release compile/lifecycle matrix with the reviewed
  catalogue. Native Linux Eclipse activation remains a separate
  unsupported capability until implemented and qualified.
- Independently review real project bindings/reference inventory,
  interruption recovery and native host support. Hardware tests remain
  with the owner.

The Version Manager development chapter can be handed off for the
bounded Windows implementation and experimental Linux CLI, while these
acceptance conditions stay open. VM-07/09/10 are not claimed completely
qualified. No release readiness, hardware approval or G0 closure.

### VM-11: side-by-side project wizard readiness (owner report, 6 December 2026)

Owner observed an empty board list and a setup-required error with
`C:\Tools\Zephyr_4_5` while retaining the 4.4 environment. The installed
root's actual receipts are not available for inspection here. Do not assume
that a source-ready marker establishes a build-ready installation.

The project wizard now uses the explicitly selected project's root (or the
setup preference when unbound), never the first arbitrary workspace project.
Changing the root immediately clears previous boards and selection. Loading
an unregistered alternate release explains the missing registration and
the required Version Manager stages; the error survives edits/searches until
reload or a root change. A registered alternate release is still limited
to the existing compile-qualified `qemu_x86/atom` target: the wizard filters
the selected release's real catalogue to that target and rejects a changed
profile/tool identity before creating or importing an application. The review
page records the selected environment and release. Legacy managed starter
board discovery remains unchanged.

Owner acceptance, preserving both original roots:
1. Select the 4.4-bound project and open the wizard; confirm its root and
   board catalogue. Change to the 4.5 root; confirm all previous board rows
   disappear before reloading. No global selection or existing project
   binding is changed by the wizard.
2. In Version Manager inspect the exact 4.5 root. If source-only, retrieve
   reviewed checksums/artifacts, review the exact profile, prepare and
   qualify all, then register the qualified x86 profile. A missing or failed
   stage must remain blocked; do not create synthetic ready markers.
3. Reload the 4.5 catalogue; only the exact registered x86 board is offered
   if present. Confirm project review shows the 4.5 root and release.
   Switch back to 4.4 and reload; verify its catalogue and original project
   still work.
4. Compile a new application using the qualified 4.5 profile and verify its
   separate tool paths/build outputs. Cancelled or failed setup must not
   modify 4.4 or existing projects.

Two pure Java regression tests cover different root/SDK identities,
registered board restrictions and profile changes. Exact-head compilation,
native wizard and real 4.5 registration/build remain unverified here.
General cross-vendor build-ready alternate release support is a separate
remaining implementation gap; this correction does not authorize boards
whose release-specific toolchains/modules have not been qualified.


## FINAL-01F follow-up — integrated Version Manager audit (13 December 2026)

Audited community main `95a1cafca7eda660330e455dbf17f86e9587f959`,
including the merged current-SDK checksum fix. This is source inspection
and upstream metadata comparison, not a native installation pass.

### Confirmed blockers

The previous checksum regression arose because only SDK 0.16.8 was sent
through the checksum action in the native multi-release matrix. SDK
1.0.1 is already pinned and reviewed for local build use; PR #156
corrected its selection. The matrix now calls that action for every
selected release, checks the exact SDK/digest and does not infer build
readiness.

The original packaged Windows lock contains 32 starter package records.
Comparison with the actual upstream tag's scripts/requirements-base.txt
found the following direct requirements absent by canonical distribution
name (transitive closure is additional):

| Exact tag | Missing direct names on Windows |
| --- | ---: |
| v3.7.0 | 8 |
| v4.3.0 | 11 |
| v4.5.0 | 13 |

Sources: upstream tag-specific requirements:
https://github.com/zephyrproject-rtos/zephyr/blob/v3.7.0/scripts/requirements-base.txt
https://github.com/zephyrproject-rtos/zephyr/blob/v4.3.0/scripts/requirements-base.txt
https://github.com/zephyrproject-rtos/zephyr/blob/v4.5.0/scripts/requirements-base.txt

For v4.5.0 the missing names are canopen, patool (>=2.0.0), pylink-square,
pyserial, requests (>=2.33.0), semver, tqdm (>=4.67.1), reuse (>=6.0.0),
spdx-python-model (>=0.0.5), anytree, tabulate, intelhex and
windows-curses (Windows marker). The upstream Python minimum is 3.12
and CMake minimum is 3.28.0. The existing 3.13.7 / 3.31.10 selections
satisfy these two minimums. This comparison does not prove a compatible
wheel exists or a complete offline closure. The board-specific locks
contain some related artifacts, but do not establish general release
profile approval. In particular the ESP32-S3 lock's pyserial record
has an external licence source rather than embedded wheel notices.
Do not manufacture an embedded notice or silently promote that record.

### Consolidated correction

- Audit verified source metadata and selected SDK plus direct requirement
  names, markers, version constraints and compatible wheel tags before
  the expensive acquisition or cached resolver stages.
- The Version Manager now exposes **Check source and dependencies**
  before checksum retrieval/download review. It reports blockers without
  implying readiness, and does not establish an acquisition or profile
  approval. Windows CRLF marker lines are accepted consistently.
- Missing direct requirements stop the download plan before cache work.
  The existing pip offline resolver, exact byte checks, licence checks,
  lifecycle locks, staged inventories and explicit registration remain.
- Only independently reviewed release-specific Windows wheel records
  may be added via the trusted packaged setup-lock.json
  `alternate_release_packages` mapping, keyed by exact release.
  Each entry is a schema-1 Windows x64 promoted catalogue including
  evidence and review-decision digests. The starter installer still
  reads its original packages list. Identical duplicates are deduplicated;
  conflicting filenames or missing review identity fail closed. A future
  setup-lock.json byte change requires re-review of any old alternate
  profile bound to the former catalogue digest; no old root is overwritten.
  No supplemental approvals or package hashes have been invented here.
- The existing wheel evidence tool accepts a Windows x64 CPython 3.13 host
  explicitly, including universal and compatible native wheels. Linux
  defaults remain unchanged. Collection uses exact package==version
  requests; promotion rechecks evidence/bytes and explicit review decisions.
  It is not a transitive dependency solver or an automatic legal approval.
- The matrix supports `--single --release v4.5.0` for focused native
  qualification, separately from cross-release isolation acceptance.

### Read-only check on the existing 4.5 source candidate

Use the reviewed source checkout's helper; this does not require an
Eclipse package rebuild or a reinstall. Close active Version Manager
jobs first. From the reviewed repository root:

```powershell
$root = "C:\Tools\Zephyr_4_5"
$helper = (Resolve-Path "plugins/io.github.niwantha33.zew.ui/tools/version_manager.py").Path
& "$root\python\python.exe" -I -B -X utf8 $helper audit --root $root --release v4.5.0 --git "$root\git\cmd\git.exe"
```

The result reports `SOURCE_DEPENDENCY_AUDIT`, not approval or readiness.
The current packaged catalogue is incomplete: do not repeatedly
download or rebuild expecting that to disappear.

For the remaining artifact review, collect exact compatible wheel
versions and their complete transitive dependency candidates using
the extended `scripts/linux_wheel_catalogue.py collect --host windows-x86_64`
entrypoint with the qualification Python and explicit exact
`--package name==version` arguments. Inspect the collected actual
notice/metadata evidence, including dependencies; independent reviewer
decisions must be recorded before `promote --host windows-x86_64`.
Review the resulting catalogue in source control and add it under
the applicable exact release in the packaged lock. Missing embedded
notices or unsupported artifacts require separately reviewed handling.
The ordinary offline pip solver must resolve the full closure; direct
coverage alone is not sufficient. Do not install unreviewed packages
into the starter or candidate interpreter.

After the catalogue and transitive resolution are complete, run the
single-release native acceptance first (new scratch directory, explicit
network permission). Example:

```powershell
$python = "C:\My-Projects\zew-qualification-venv\Scripts\python.exe"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
& $python scripts/qualify_version_manager.py --release v4.5.0 --single --output "C:\My-Projects\zew-vm45-$stamp" --execute
```

Retain the report and logs, then run the existing multi-release
lifecycle qualification once, not repeated individual UI installs.
Native Windows CI, packaged Eclipse action and actual dependency
downloads/builds have not been executed in this audit.

**Hardware scope:** alternate-release registration still intentionally
advertises only the compile-qualified qemu_x86/atom profile. MSPM0 and
ESP32-S3 need their exact separate toolchain/module/firmware acceptance
before enabling hardware projects under the 4.5 alternate release.
Keep the existing 4.4 installation for immediate hardware tests.
No automatic project rebinding, deletion or gate bypass.

Verification: six isolated Python reproduction checks passed using real
packaging marker/tag/version logic and synthetic reviewed records
(Windows wheel tags, 13 direct gaps, marker evaluation, incompatible
constraints, release-specific merge, conflicting review rejection).
This was not an execution of the repository's full test suite or actual
upstream artifact inspection. New repository tests cover these boundaries,
the audit protocol, early acquisition refusal, Windows wheel review and
single-release acceptance. Native Windows and Java UI verification remain
pending. Rollback: revert this scoped PR; no installation changes are made.


## VM-FIX — guided install and resume (13 December 2026)

Base main: `7a7c1f40b8d22f70a8bb5ed7d3865575340c2665`.
The maintainer demonstrated `SDK_CHECKSUMS_AVAILABLE` for the actual
Windows v4.5.0 source root and SDK 1.0.1. This is checksum retrieval
evidence only; the returned record explicitly had build_ready=false.

The Version Manager now offers **Install / resume selected release**.
This is a single guided entrypoint for an already provisioned alternate
source root, not yet a replacement for SetupWizard source acquisition.

1. Check the exact committed source requirements, reviewed catalogue and
   SDK identity. If direct requirements are missing, stop before
   artifact downloads and display the specific backend error.
2. Show the exact acquisition plan. With explicit confirmation, download
   missing reviewed artifacts, reuse verified cached files and resolve
   the exact Python dependency closure offline.
3. Show the resulting exact profile. With explicit confirmation, prepare
   or reuse verified packages, runtime and SDK, compile the independent
   x86 starter, reverify the firmware hash, and register the exact
   profile. No intermediate manual stage buttons are required.

The two digest approvals are deliberately retained. Advanced manual
actions are still available. Existing per-root file/lifecycle locks,
artifact and licence verification, profile ownership and source checks
are retained. Re-running the guided flow reuses verified cache and
complete stages; incomplete or corrupt stages remain preserved for
explicit offline repair. No automatic deletion or arbitrary recovery
is added. No project is rebound and no hardware operation is requested.

Native Windows qualification now calls these same guided actions for
each exact release, then independently reverifies the registered
firmware. Packaging verification checks the new helper's exact bytes.

### Executed evidence and remaining blockers

Executed on Linux CPython 3.13.5:
`python -m unittest discover -s tests/tools -p test_guided_install.py -v`
in a reduced tree containing the actual new module and test file.
10 tests passed, including exact approval sequencing, missing dependency
stop, SDK mismatch, invalid digest, incomplete acquisition, wrong
profile SDK, firmware mismatch, incorrect board/readiness and interrupted
backend. The dispatcher supplies synthetic receipts; no real SDK,
firmware or Windows UI is exercised. Git blob identities matched the
branch: guided_install.py d6144340354ffe77ae54e1274a8f84260ee332ba and
test_guided_install.py d63259307a67a5b7bd9d7ce42d4f07bb899d1445.

Actual external package collection is blocked in the agent execution
environment (PyPI DNS resolution failed). The 13 missing v4.5.0 direct
requirements and their transitive closure remain unreviewed; no licence
decisions or hashes have been invented. The guided installer must stop
before acquisition for the current incomplete catalogue. It does not
qualify MSPM0/ESP32-S3 alternate-release toolchains, board modules,
physical tests, partial-stage recovery, the new-install wizard or
native Eclipse execution. The full Windows matrix and repository
regression have not run on this branch. Do not request another owner
Eclipse rebuild for this PR alone. Rollback is a scoped PR revert;
no existing installation was changed.
