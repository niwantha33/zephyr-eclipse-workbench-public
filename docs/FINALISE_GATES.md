<!-- SPDX-License-Identifier: Apache-2.0 -->
# Finalise gates before public — 12 December 2026

Audit of community `main` at `7bf40a41ea4c8b85624c5c513608bb210c924947`
(PR #140 merged, no open PRs at audit time). This record does not approve
publication, change visibility, or set any publication variable.

**Verdict: not licence-confident yet. Keep the repository private.**
The blockers are specific and listed below; none is fixed by a green tick.

## Two different histories — do not mix them

- This community repository starts from a fresh snapshot root commit
  (`103260c842e2`, see [migration record](COMMUNITY_REPOSITORY_MIGRATION.md)).
  No old updates, release assets or tags were imported. Making *this*
  repository public exposes the snapshot tree and its PR history since
  5 December 2026 — not the old repository's 318 retained versions.
- The old repository's history (311 of 318 versions uninspected, retired
  blobs still reachable) remains a separate decision. It blocks reopening
  *that* repository, and it does not by itself block this one. The snapshot
  content still needs its own rights review, below.

## Gate checklist

| Gate | State | Evidence / what remains |
|---|---|---|
| Owner rights confirmation | **Blocked on maintainer** | [REL06_OWNER_CONFIRMATION.md](REL06_OWNER_CONFIRMATION.md): 20 exact-blob worksheet entries: 10 integration items and 10 replacement items (three graphics, six Quick Help entries, one ADC overlay). All still pending maintainer rights review. Git author fields are not ownership proof. |
| Source provenance | Partly done | [REL06_SOURCE_PROVENANCE.md](REL06_SOURCE_PROVENANCE.md): ledger + scanner exist; FINAL-01B reconciles 21 present ledger entries and confirms 17 retired blob IDs absent from current and snapshot-root trees. Remaining source, all exposed history, contributor/employment and asset review remain. |
| Package notices (p2/CLI) | Partly done | LICENSE, NOTICE and THIRD_PARTY_NOTICES.md present at root and per plug-in/feature/CLI. Exact candidate bytes not yet selected or re-inspected; earlier inspections are dated snapshots. |
| SDK zstd empty notice | Explained for SDK 1.0.1; do not fill | [REL06_PACKAGE_INVENTORY.md](REL06_PACKAGE_INVENTORY.md): the four zero-byte `share/licenses/zstd/build/LICENSE` copies are the empty `build/LICENSE` already present in upstream zstd v1.5.6, copied by crosstool-NG's licence collector. The adjacent root zstd `LICENSE` (BSD) and `COPYING` (GPLv2) hashes match upstream v1.5.6 exactly. The SDK is an external host tool we do not bundle or redistribute; any future SDK redistribution must preserve the root notices and re-audit the exact archive. |
| Debugger versions/licences | Capture built, evidence still external | [REL06_MANAGED_TOOL_INVENTORY.md](REL06_MANAGED_TOOL_INVENTORY.md): GDB/OpenOCD paths and hashes observed, no retained `--version` output yet; transitive DLL/library terms unreviewed. `scripts/debugger_version_evidence.py` now discovers the managed layout on Windows and POSIX hosts and records each binary's exact self-reported version (`parsed_version`), with unparseable or failed output recorded as `unknown`, never inferred from GCC/SDK labels; parser covered by `tests/tools/test_debugger_version_evidence.py` against recorded banner shapes. No managed installation exists in the audit VM, so no version is claimed here. Remaining evidence: run the probe against a real managed installation (maintainer machine or unblocked Windows CI) and retain `debugger-version-evidence.json`. External tools are not bundled. |
| Firmware SPDX documents | Root cause fixed in matrix; documents still not observed | [REL06_FIRMWARE_LICENCE_EVIDENCE.md](REL06_FIRMWARE_LICENCE_EVIDENCE.md): all seven scenarios reported `incomplete-or-not-observed`, `documents=[]` because the matrix created the codemodel query but never enabled `CONFIG_BUILD_OUTPUT_META=y`, so no `zephyr.meta` existed for pinned Zephyr 4.4 `west spdx` to open. The matrix now enables it per scenario and the collector records the preconditions; a real matrix rerun must still produce and retain the evidence before any SPDX document is claimed. This blocks firmware-distribution claims, tracked separately from the Workbench package. |
| Vendor boundaries | Partly done | [REL06_VENDOR_BOUNDARY.md](REL06_VENDOR_BOUNDARY.md): no vendor binaries or SVD files bundled; Espressif SVD headers verified Apache-2.0; TI pack disabled; J-Link/SEGGER RTT optional external only. Exact external tool builds and individual device-file contents remain unreviewed. |
| Historical audit (old repo) | Open, separate decision | [REL06_HISTORICAL_RELEASES.md](REL06_HISTORICAL_RELEASES.md): 7 of 318 versions inspected. Required before reopening the old repository; not imported here. |
| Independent review | Candidate record ready, reviewer still needed | [CANDIDATE_RECORD.md](CANDIDATE_RECORD.md) records one exact provisional candidate (`0ebe15ee9de5`, PR #145 merged): tree inventory, licence/notice hashes, gates snapshot, missing evidence and review instructions. Regenerate frozen at candidate freeze with `python3 scripts/candidate_record.py --frozen --output docs/CANDIDATE_RECORD.md`. No independent reviewer has reviewed it yet; the author cannot approve their own work (see [AGENTS.md](../AGENTS.md)), and Skye's own review is not independent. |
| G0 | Open | [COMPETITIVE_GAP.md](COMPETITIVE_GAP.md): documentary assessment only; competitors not installed/run, six scenarios not benchmarked, licence audit incomplete. |
| Exact-head CI | Billing-blocked, no code evidence | At `8b3e5e8d1d86` (PR #142 merged) every workflow failed within seconds with the annotation "The job was not started because recent account payments have failed or your spending limit needs to be increased." Jobs never started, so this is an account billing/spending-limit block, not a code failure, and it provides no evidence about the code. The GitHub connector also cannot read commit statuses (403). Exact-head CI evidence still requires fixing Actions billing/eligibility and re-running at the exact candidate SHA. |
| Hardware qualification | Blocked on maintainer | No physical MSPM0G3507 / ESP32-S3 / STM32F446RE evidence recorded for a candidate. |
| Clean install / update / rollback | Blocked on maintainer + candidate | Headless p2 provisioning exists in CI; interactive clean-Eclipse install, upgrade and rollback on the exact candidate are not recorded. |
| Publication controls | Done (guarded) | Publisher and Pages jobs require this repository, public visibility and `ZEW_PUBLICATION_APPROVED=true` (plus `ZEW_FIRST_CHANNEL_APPROVED=true` for first channel). Do not set these until the gates above close. |

## Only the maintainer can do

1. Answer the applicable owner-confirmation points for all 20 worksheet items, or name the
   contributor/rights holder for any item that is not solely his; uncertain
   items get replaced or excluded.
2. Physical hardware testing on the target boards, recorded against an exact
   candidate commit.
3. Clean install, update and rollback test on the exact candidate.
4. Repository settings: branch protection, required checks, Pages source,
   Actions billing/eligibility.
5. Final publication decision and scope, after independent review.

## Skye can do next, in order

1. Record exact-head CI once Actions billing/eligibility is fixed; the
   12 December 2026 runs at `8b3e5e8d1d86` never started (billing block),
   so they are not code evidence either way.
2. Run `scripts/debugger_version_evidence.py` against a real managed
   installation and retain the JSON; capture code and parser tests now
   exist, the observed versions do not yet.
3. SDK zstd notice is explained for SDK 1.0.1 (see gate table); re-check it
   only if the pinned SDK version changes or SDK redistribution is proposed.
4. Rerun the real Windows firmware matrix after the
   `CONFIG_BUILD_OUTPUT_META=y` fix and retain the new licence evidence;
   diagnosis is recorded in REL06_FIRMWARE_LICENCE_EVIDENCE.md, but no
   SPDX document exists until that rerun observes one.
5. Exact candidate record prepared provisionally for `0ebe15ee9de5`
   (docs/CANDIDATE_RECORD.md, scripts/candidate_record.py). At freeze,
   regenerate it frozen in a checkout, hash the built release
   artefacts into it, and give it to an independent reviewer.

Licence confidence requires items 1–2 of the maintainer list above plus a
reviewed exact candidate. Until then: private, no release, no publication
variables.


## FINAL-01 — evidence integrity and release closure

Observed on 12 December 2026 at main `4e82992109b8241c15e622463b4fbcbf914d487d`.
All six push workflows concluded failure; representative job-log downloads
returned 404 (BlobNotFound). The prior billing annotation remains historical
evidence, not a verified diagnosis of these six runs. No reruns were requested.

| Workflow | Observed conclusion |
|---|---|
| [Java CodeQL](https://github.com/niwantha33/zephyr-eclipse-workbench-community/actions/runs/49032496520) | Failure |
| [Secure development](https://github.com/niwantha33/zephyr-eclipse-workbench-community/actions/runs/49032496373) | Failure |
| [AI CPU inference](https://github.com/niwantha33/zephyr-eclipse-workbench-community/actions/runs/49032496417) | Failure |
| [Development site](https://github.com/niwantha33/zephyr-eclipse-workbench-community/actions/runs/49032496428) | Failure |
| [p2 publisher](https://github.com/niwantha33/zephyr-eclipse-workbench-community/actions/runs/49032496535) | Failure; publication job skipped |
| [AI dependency policy](https://github.com/niwantha33/zephyr-eclipse-workbench-community/actions/runs/49032496785) | Failure |

### Freeze candidate and retain evidence outside the source tree

After all source fixes have been reviewed and merged by the maintainer,
select the exact commit. The frozen candidate generator now resolves the
revision to an immutable Git commit and reads committed tree entries and
selected blob contents, rather than staging or working-tree bytes. It fails
on a missing gate checklist, invalid Git revision, or unsupported tree entry.
An earlier provisional record is not exact-head qualification.

From a trusted local checkout, run (PowerShell example; use a new evidence
directory outside the repository):

```powershell
$commit = (git rev-parse HEAD).Trim()
$evidence = Join-Path (Split-Path -Parent (Get-Location).Path) "zew-final01-$commit"
New-Item -ItemType Directory -Path $evidence -ErrorAction Stop
python scripts/candidate_record.py --commit $commit --frozen --json --output (Join-Path $evidence "candidate.json")
if ($LASTEXITCODE -ne 0) { throw "Candidate evidence failed" }
python scripts/candidate_record.py --commit $commit --frozen --output (Join-Path $evidence "candidate.md")
if ($LASTEXITCODE -ne 0) { throw "Candidate evidence failed" }
python -m unittest discover -s tests/tools -p test_candidate_record.py
if ($LASTEXITCODE -ne 0) { throw "Candidate record tests failed" }
```

Do not commit the generated record into the commit it describes: a new commit
requires a new record. A frozen record binds source identity, not approval or
release artifact provenance. Run the existing exact-candidate CI and package
verification, retain actual package digests and inspection results separately
and link them to the same commit. The independent reviewer must verify the
record, source provenance and actual shipped payload.

### Remaining closure responsibilities

- Maintainer: complete the per-item [rights declaration](REL06_OWNER_CONFIRMATION.md);
  resolve exceptions rather than blanket approval.
- Maintainer: resolve Actions eligibility and inspect current failure annotations;
  obtain green exact-candidate CI and security results, not just workflow dispatch.
- Reviewer: review current source and exposed community history, notices and
  secret-scan results, and independently review the frozen candidate.
- Maintainer: record actual Windows/Linux install, update and rollback results
  and the physical board matrix. Keep unsupported paths explicitly unqualified.
- Maintainer: record G0 decision and explicit publication scope only after the
  applicable existing gates close. No publication setting or visibility change
  is authorized by this work.

Security boundary: untrusted revision labels and mutable checkout bytes must
not be mistaken for immutable candidate evidence. Regression tests cover dirty
and staged files, untracked artifacts, historical commits, invalid revisions,
missing gates, unsupported Git links and Git failure. Independent review and
execution of the tests remain required. Rollback: revert the scoped FINAL-01 PR
without changing publication controls.


## FINAL-01D — integrated regression coverage

Baseline main `8dfa3d0eaa8ab520bbe44f4d39086c23e38a68f6`. Inventory: 177
Python tool-test modules, three pytest modules, 151 Java core source/test
fixtures, 16 Tycho test classes and one CI-test module. These counts are file
counts, not executed tests. All six observed main push workflows concluded
failure; current failure causes were not established here.

The Python 3.9/3.11/3.13 matrix previously ran only
test_evidence_cli.py. It now runs the complete tests/pytest directory, adding
the Getting Started and Trace Compass offline UI contracts. No existing
gate or test is removed. These are not installed Eclipse UI tests.

For consolidated local host regression, use a new disposable checkout of the
exact reviewed commit, a trusted environment with Python/pytest, the existing
test metadata dependencies, JDK 21 and Node.js available, and an external
receipt path. Do not execute on a production workspace or assume all existing
regression scripts are network-free. No dependency installation is performed
by the new launcher itself.

```powershell
python scripts/qualify_host_local.py --output ../zew-host-qualification.json
```

Eight stages record independent results: CI reference audit, CI tests, full
pytest, Java core/Python tools, smart completion, live-trace safety guard,
workflow definition, and CLI packaging/version smoke. The launcher refuses
an initially dirty checkout (including ignored files), replacement refs and
existing or in-checkout receipt paths. A failed command stops its dependent
stage but does not suppress the remaining independent stages. Timeouts and
launch failures cannot count as passes. The receipt contains stage statuses
and commit identity, not raw logs. It is local host evidence, not authenticated
build provenance or a production-release decision. Keep console logs private.
The launcher does not substitute for Tycho/p2, Linux native linker smoke,
installed Eclipse, Windows firmware matrix, security scans or physical testing.
Use existing CI workflows for those requirements.

Local verification: five new runner regression tests passed on Python 3.13.5,
including real child-process exit status and synthetic failure/receipt cases.
The six FINAL-01C privacy regression tests also passed again. Tested file blob
identities matched the repository versions. The complete private checkout,
Maven and candidate artifacts were not available in the test environment.
No complete product regression, hosted CI or hardware pass is claimed.
Independent review and exact-candidate qualification remain required.

Trust boundary: local stage commands and receipts are evidence, not approval.
Use fixed argument arrays, bounded subprocess waits, exclusive receipt creation,
and a clean trusted checkout; do not execute unknown project code. Rollback:
revert the scoped FINAL-01D PR. Publication controls and G0 remain unchanged.


### FINAL-01D Windows host qualification correction

Maintainer run on Windows Python 3.13: pytest 9 passed / 1 failed; tools
1,359 tests, 1 failure, 6 errors, 62 skips. This is not a qualified host
result. Corrected the candidate inventory path format, explicit UTF-8
cache fixture, and platform scope of Linux-native link/permission
assertions (portable inventory mutation remains tested on Windows).
The existing Linux pipeline still runs the Linux-native tests. The AI
installation plan retains the executable digest check: an unreadable
Store alias is not accepted as interpreter evidence.

Use a readable native CPython 3.12+ executable and an external virtual
environment with dependencies installed in that environment, not only
in the user site. Example using Python 3.13 installed from python.org:

```powershell
$native = "$env:LOCALAPPDATA\Programs\Python\Python313\python.exe"
# Adjust $native to the actual native Python installation path.
$venv = "C:\My-Projects\zew-qualification-venv"
& $native -m venv $venv
$python = Join-Path $venv "Scripts\python.exe"
& $python -m pip install pytest==8.4.2 PyYAML==6.0.3 west==1.5.0 kconfiglib==14.1.0 jsonschema==4.25.1 packaging setuptools wheel
# Run in a new clean worktree of the reviewed commit:
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
& $python scripts/qualify_host_local.py --output "../zew-qualification-$stamp.json"
```

The dependency setup command is explicit; the qualification launcher does
not download dependencies. Its CLI contract stage now builds and installs
the actual candidate package in a temporary directory with no index, no
dependencies and no build isolation. It tests real distribution metadata,
not a stub or a skipped assertion. The preflight checks isolated imports
and interpreter readability before starting the expensive suite; failure
messages identify the relevant prerequisite. The source-plan subprocess
test now reports stderr on failure; missing isolated dependencies are a
possible cause of the observed nonzero exit, not confirmed by the supplied
log. No production source-plan behavior changed.

Eight focused launcher/CLI staging regressions passed in a Linux Python
3.13.5 sandbox; all four tested file blob IDs matched the PR. The package
staging regression mocks subprocess execution; the real package build and
full Windows suite have not been rerun here. Windows and Linux CI,
installed Eclipse and hardware qualification remain required.


### FINAL-01D Windows asset identity follow-up

Maintainer native Python 3.13 run: 1,363 tool tests, one error and 64
skips (1,298 passed). The failing asset-provenance chain reported
`Asset changed before inspection`. A likely cause is the Windows
CPython path/descriptor change-time inconsistency documented in
https://github.com/python/cpython/issues/157671. The failing machine's
individual stat values were not captured, so this remains a diagnosis
to confirm with the next Windows run.

Compare birth time rather than ctime across the two Windows APIs.
Retain device/inode, type, link count, size, mtime, same-API ctime
before/after comparisons, bounded reading, path/reparse checks and
the existing repeated content SHA-256 verification. Linux retains
its ctime semantics. No asset test is suppressed and no firmware or
distribution approval is implied. Three new regression cases exercise
the timestamp mismatch, stable rewritten file and descriptor mutation.
Five isolated Linux reproduction checks passed (including synthetic
Windows metadata and path/descriptor mutation rejection); the complete
repository suite and native Windows behavior have not been rerun here.
The review directory must still be quiescent; this does not establish
safety on an adversarial concurrently modified filesystem.

Run the focused module before repeating the complete qualification in
a fresh worktree of the reviewed commit:

```powershell
& $python -m unittest discover -s tests/tools -p test_ai_asset_provenance.py -v
```

Rollback: revert this scoped correction. Existing qualification and
release gates remain unchanged.


### FINAL-01D Windows Java compiler invocation follow-up

Maintainer observed 1,366 Python tool tests: zero failures/errors, 64
skips; UI asset and native report discovery checks passed. Java core
compilation did not start: Windows CreateProcess raised WinError 206
when the complete Java source list was placed on the command line.
The core launcher now passes all original compiler options and source
paths using a temporary, UTF-8 javac argument file, closed before
compilation and removed on success or failure. Source coverage and
Java 21 target are unchanged; compilation has a 300-second timeout.
Reject control characters in arguments; preserve spaces and escape
backslashes and quotes for javac rather than using shell evaluation.

Three focused tests passed on Linux JDK 21, including real compilation
from a space-containing directory, simulated Windows path quoting,
large source inventory preservation and failure cleanup. A separate
real JDK 21 compilation produced all 600 class files from synthetic
sources with 65,890 source argument characters, including Unicode
and spaces in directory paths. Tested helper and test Git blob IDs
matched the branch. Full Windows Java core and integrated qualification
still require a maintainer rerun; no installed Eclipse, firmware or
release qualification is inferred. Rollback: revert this scoped PR.


## FINAL-01E — native installation, upgrade, rollback and recovery

Maintainer reported `Local host regression: PASS` after the FINAL-01D
javac correction. Windows symlink fixtures without required privileges
remain skipped. Retain the original host receipt for its exact commit;
the new installation gate does not inherit that pass.

The existing Windows provisioning runner covered fresh installation,
uninstall/reinstall and optional older-site upgrade/explicit reprovisioning.
It now also invokes the supported Eclipse p2 director `-revert` option
using an observed local profile checkpoint, confirms a newer state was
created, verifies the restored root set in two independent JVM queries,
and reinstalls the exact candidate. Reference:
https://help.eclipse.org/latest/topic/org.eclipse.platform.doc.isv/guide/p2_director.html
The Windows CI job now requires the fresh-install history rollback.
The cross-version path still requires a trusted older site. A rollback
to a clean CDT baseline does not qualify an upgrade from an older Workbench.

### Local maintainer execution

Use a fresh worktree of the reviewed commit. Build the candidate p2 site
using the existing qualified Tycho invocation and verify the exact site
before testing. Select a new qualifier greater than the previous site's
qualifier for an upgrade test. The following commands require the existing
qualification Python environment, JDK 21+, Maven and network access for
the existing build dependencies and explicitly approved CDT bootstrap.

```powershell
$python = "C:\My-Projects\zew-qualification-venv\Scripts\python.exe"
$qualifier = (Get-Date).ToUniversalTime().ToString("yyyyMMddHHmmss")
& $python scripts/retry_maven_tycho.py --qualifier $qualifier
if ($LASTEXITCODE -ne 0) { throw "Candidate build failed" }
$site = (Resolve-Path "releng/repository/target/repository").Path
& $python scripts/verify_site.py --site $site
if ($LASTEXITCODE -ne 0) { throw "Candidate verification failed" }
$sha = & $python scripts/site_tree_digest.py $site
if ($LASTEXITCODE -ne 0) { throw "Candidate digest failed" }
$java = (Get-Command java.exe -ErrorAction Stop).Source
$archive = "C:\My-Projects\eclipse-platform-4.41-win32-win32-x86_64.zip"
# Explicit download; use an existing copy if already downloaded.
if (!(Test-Path -LiteralPath $archive)) {
    curl.exe --fail --location --output $archive 'https://download.eclipse.org/eclipse/downloads/drops4/R-4.41-202608281142/eclipse-platform-4.41-win32-win32-x86_64.zip'
    if ($LASTEXITCODE -ne 0) { throw "Eclipse download failed" }
}
& $python scripts/qualify_p2_local.py --archive $archive --java $java --site $site --site-sha256 $sha --parent C:\My-Projects --allow-network
```

The runner verifies the pinned Windows Eclipse SHA-512 before extraction
and creates a new unique directory, never accepting an existing Eclipse
installation. It establishes a local SDKProfile and CDT roots, uses a
private Java home and runs the p2 recovery sequence. The receipt identifies
candidate site bytes but is not proof of source-to-build provenance.
Preserve the source commit, build/verification logs and site digest together
with the new directory's qualification.json and p2-stages.json. An incomplete
receipt or nonzero exit must not be treated as PASS. No user workspace,
managed Zephyr SDK or hardware operation is requested. Only trusted local
site inputs and a quiescent qualification directory are supported.

For a cross-version test, repeat the last command with the additional
`--previous-site <trusted-older-site-directory> --previous-sha256 <recorded-digest>`.
Use a retained verified artifact, not an edited version label or fabricated
older package. The old site must be strictly older than the candidate.
Do not retrieve retired/private historical binaries solely to make this pass.

### Interactive desktop evidence (separate)

Use only the Eclipse under the new printed qualification directory.
Launch it with a new workspace under that directory and the selected JDK;
do not reuse an existing workspace or shared bundle pool. Record actual
observations, candidate version and digest for each item:

- Help > About > Installation Details: exact Workbench version and CDT.
- Close Eclipse, reopen the same disposable workspace; open Workbench views
  and confirm the Getting Started, build and debugger UI loads without
  errors. Do not flash or connect hardware.
- Exercise an older-to-newer update using the local verified repositories
  in a separate fresh disposable installation. Restart and verify versions.
- Use Installation Details > Installation History > Revert to the saved
  earlier state; restart and verify the old version and unaffected CDT.
- Reinstall the candidate, restart and verify the final version. Preserve
  the logs privately and record failed or untested steps honestly.

Headless rollback verifies persisted p2 roots, not actual UI activation,
GUI rollback, workspace migration or target functionality. Independent
review and exact-head CI remain outstanding. No release is approved.

Implementation verification: five isolated Linux reproductions of the
checkpoint selection/link rejection and archive hash/extraction checks
passed. Seven new repository regression cases cover checkpoint ordering,
rollback command/state failures, archive hash, consent and scratch isolation;
the full repository tests and actual Windows Eclipse director have not
been executed here. The existing CI pipeline has not been rerun. Rollback
of the code change: revert this scoped PR; no publication controls changed.


### FINAL-01F preflight — Version Manager SDK 1.0.1 checksum correction

Maintainer desktop observation: Zephyr v4.5.0 source candidate at
`C:\Tools\Zephyr_4_5`, Retrieve SDK checksums exited 2 with
`No supported upstream checksum candidate for 1.0.1`.
The action only searched the legacy catalogue (0.16.8/0.17.4), even
though the current 1.0.1 archives already have exact reviewed pins in
setup.py and setup-lock.json.

Use the same validated packaged SDK selection as the normal profile
review for 1.0.1. Return its existing exact archive identities without a
legacy manifest request or cache write. Keep the legacy checksum path
unchanged, retain source-only verification and lifecycle locking, and
do not assert build readiness. No new SDK version, licence approval,
download or archive replacement is authorized by this correction.

Static verification against the branch confirmed both pinned hashes have
exactly one matching reviewed lock entry and the extracted SDK resolver
and legacy checksum branch retain their original logic. Three regression
cases were added (real packaged lock/current SDK, failed review, legacy
and unsupported version). These tests and the native installed Eclipse
action still require execution. Rebuild and reinstall the corrected
Workbench package, then repeat Retrieve SDK checksums on the existing
source-only candidate. Do not remove or recreate that candidate merely
to fix the checksum action. The remaining profile, firmware and physical
qualification gates are unchanged.
