<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-08A — Cross-version native ecosystem inventory

The ecosystem integration PRs are implementation candidates. This first
qualification increment compares observed native target inventories without
converting a missing feature or synthetic fixture into a compatibility pass.

## Capture the matrix

Use the existing independently selected Zephyr setups (one exact LTS
release and one exact newer release). Confirm the release identities from
the installed checkout and record the actual SDK and board in the local
engineering log. Use the same application/board where supported, and an
explicitly selected sysbuild application image, not the sysbuild root.
Existing version-manager and firmware-matrix qualification remain separate.

On Windows and Linux, for each release and both image types, use the
trusted selected Ninja executable with the argument array
`["-C", "<exact-image-build-directory>", "-t", "targets", "all"]`.
Capture successful stdout only as UTF-8 bytes, without a BOM; record the
SHA-256 of the saved bytes immediately. Do not run this on an untrusted
workspace. No capture or native execution is initiated by the checker.

Create matrix.json beside the captures. Example (partial matrix; version
numbers are illustrative pinned inputs, not an automatic release lookup):

~~~json
{
  "schema_version": 1,
  "lts": "3.7.0",
  "latest": "4.5.0",
  "captures": [
    {
      "host": "windows",
      "version": "4.5.0",
      "image": "single",
      "listing": "windows-45-single.txt",
      "sha256": "REPLACE_WITH_RECORDED_64_LOWERCASE_HEX_DIGITS"
    }
  ]
}
~~~

Run:

    python scripts/qualify_native_ecosystem.py --matrix matrix.json

The eight required cells are Windows/Linux × two exact releases ×
single/sysbuild-application images. Each cell needs its own local listing
file. Missing cells remain missing; duplicate target names remain ambiguous.
Compare listed/not-listed target names between versions per host/image;
absence is not a failure and presence is not executable readiness.
The checker reuses ECO-01, hashes input listings and the manifest, and
does not infer host/release/build identity from the declarations.
Exit 0 = inventory complete, 1 = incomplete or ambiguous, 2 = invalid.
Even exit 0 leaves ecosystem qualification open.

## Remaining acceptance

| Stage | Required evidence |
|---|---|
| ECO-08A | Eight actual captured inventories; review support differences |
| ECO-08B | Actual supported native report execution; unsupported-target failure and cancellation, each isolated SDK/profile |
| ECO-08C | Real upstream Perfetto conversion and original CTF timing, Twister QEMU/native_sim, per-image SPDX/hardening; mismatch and missing evidence cases |
| ECO-08D | Packaged Eclipse Windows/Linux interactions, two approved MCP clients, regression and owner hardware acceptance |

Use the existing qualification workflows instead of weakening them. The
above stages are not marked passed. Record source/version, SDK, board,
build/profile and exact Workbench commit for every actual run; keep
hardware evidence separate. G0/G4 and release gates remain unchanged.

## Security and regression

Manifest limited to 64 KiB, eight captures, each bounded by ECO-01's
16 MiB limit. Relative paths only, reject linked entries, duplicate cells,
reused files, malformed JSON and digest mismatches. No file paths or raw
listing text exported. These controls are not a hostile-filesystem sandbox;
use trusted local capture directories. A hash does not authenticate capture
origin or prove an actual Ninja invocation. No additional dependency,
downloads or native process execution.

Run `python -m unittest discover -s tests/tools -p test_native_ecosystem_matrix.py`.
The existing core suite discovers these synthetic tests.
Exact-head CI, eight real captures and independent review remain pending.
Rollback: revert this PR.


## ECO-08B — Production native execution probe

The existing Windows managed firmware matrix now invokes
`io.github.niwantha33.zew.core.NativeReportExecutionProbe` after the
actual TI MSPM0G3507 firmware build. It uses the exact selected Ninja,
Python, build directory and managed environment; paths are transported
as UTF-8 URL-safe base64 (existing Windows argument convention).
The probe calls the production NativeReportRunner, not a mock executor.

First, in a disposable trusted synthetic Ninja image, require native
success, a nonzero unsupported-target failure, cancellation after a
Python child has started, observed child exit, and immediate successful
retry. This qualifies real process behavior, not Zephyr firmware.
Then require RAM and ROM reports on the real already-built image to
exit zero, produce nonempty retained output, and leave the five selected
artifact hashes unchanged. Failure or truncation fails the CI step.
The probe does not parse report contents or claim complete build freshness.
No automatic download, additional dependency, flash or debug is added.

The existing Windows matrix must complete at the exact PR head before
recording a pass. It exercises its existing pinned Zephyr/SDK only.
For other separately installed trusted profiles and Linux, the same
probe can be invoked after compiling the existing Java core tests:
pass URL-safe base64 UTF-8 encodings of the absolute Ninja, Python and
exact built image paths, under the selected managed environment.
Use a disposable application/build; native Ninja recipes may rebuild
and are not sandboxed. Do not reuse a production/customer workspace.
Actual LTS/latest and sysbuild runs, Kconfig and hardening execution,
installed UI authorization and report content validation remain open.
No G0/G4, release or physical hardware qualification. Revert ECO-08B
to roll back the probe and CI hook.


## ECO-08C — Integrated native evidence replay

On a trusted local host, first produce real upstream artifacts using the
selected managed Zephyr release and SDK. Follow the ECO-03 upstream
Perfetto converter procedure and keep the original CTF and capture ELF
hash. Run actual Twister QEMU and native_sim tests as in ECO-04; use
distinct reports and explicit requirement mappings. For each image,
generate native hardening JSON and SPDX 3 output as in ECO-05, recording
the configuration hash at capture. Keep the exact Workbench commit,
Zephyr version, SDK, board, host and capture context in the local log.

Use the same selected Python to replay those captures:

~~~text
python scripts/qualify_ecosystem_replay.py
  --ctf <absolute-ctf-dir> --elf <absolute-elf>
  --export <absolute-perfetto-json> --design <absolute-design>
  --elf-sha256 <capture-elf-hash> --thread-uuid <uuid>
  --tag 7 --period-us 10000 --deadline-us 8000
  --qemu <absolute-report> <absolute-mapping>
  --native-sim <absolute-report> <absolute-mapping>
  --build <absolute-image-dir> --hardening <absolute-report>
  --config-sha256 <capture-config-hash>
~~~

The example is one command, wrapped for readability; substitute actual
marker identity and timing assumptions. Repeat for each explicit image
and release; native_sim reports may be produced on a separate Linux host.
The probe uses the existing headless and bundled GUI helpers through
isolated Python processes, compares their observations, and tests wrong
ELF/config hashes and missing Twister mappings. Timing must include at
least one evaluated deadline; both simulator mappings must have
reported runnable passes; security must have matching observed values
and SPDX 3 build evidence. Native reported failures and deadline misses
remain observations, not automatically converted to passes or omitted.

Exit 0 means replay observations complete, not firmware/security
approval; 1 means incomplete observations; 2 means invalid input,
mismatch, or adapter failure. The probe does not invoke upstream tools,
validate export format or origin, verify the firmware or design UUID,
attest actual simulation execution, or exercise an installed desktop.
Each child has a 90-second timeout and retained JSON is limited to
32 MiB (temporary output file growth is not separately capped).
Use trusted local files and checkout; no raw output or paths in the
summary, no upload or flash. No new dependencies. The existing core
suite discovers a synthetic end-to-end subprocess test; it does not
replace actual native artifacts. Exact-head CI and genuine captures,
cross-release/image runs, installed UI and independent review remain
pending. G0/G4 unchanged. Revert ECO-08C to roll back.


## ECO-08D — Installed desktop and packaged MCP acceptance

The existing installed Eclipse WorkbenchSmoke now exercises the ECO
entry points as part of VisualSystemDesignerSmoke. Require the native
reports and Twister buttons, Task Drift Perfetto button, registered
native report/security/MCP commands and handlers, and nonempty bundled
Python dependencies. Open and close all four local preview dialogs with
synthetic text; confirm read-only content and unchanged persisted design.
Opening Task Drift must not start analysis. No file pickers are automated,
no live helper is started and no physical target is accessed by this smoke.
The installed smoke uses the existing candidate p2 provisioning workflow.

The core suite also builds the existing deterministic CLI zipapp and
compares real stdio responses against the source CLI for protocol
initialization, discovery, summary, symbol observation, rejected private
symbol and rejected arbitrary command. Both must refuse a wrong graph pin
before emitting stdout. This is a packaged server regression with a
test client, not evidence of two independent client implementations.

### Owner acceptance record (all initially pending)

Record exact Workbench commit and p2 SHA-256, host, installed Eclipse/JDK,
Zephyr version, SDK and project profile for each applicable test.

| Acceptance item | Initial state |
|---|---|
| Exact-head core, package, Windows firmware and native SWT CI | Pending |
| ECO-08A eight real Windows/Linux inventories | Pending |
| ECO-08B real RAM/ROM, Kconfig/hardening and failure/cancel across isolated profiles | Pending |
| ECO-08C genuine CTF/Perfetto, QEMU/native_sim and per-image security/SPDX replay | Pending |
| Windows and Linux installed desktop: choose/cancel files, valid/invalid imports, unchanged design, report execution | Pending |
| Independent approved local MCP client A and client B | Pending |
| Owner physical hardware acceptance | Pending |

For each independently maintained MCP client use a disposable reviewed
synthetic evidence ZIP and the GUI-generated pinned configuration.
Record client name/version and local execution/transport settings.
Verify initialization and three advertised read-only tools, exact graph
identity, denial of unsupported tool/arguments, private symbol rejection
and wrong-pin refusal. Do not connect customer evidence or enable onward
transmission. If the client does not support the protocol revision or
requires network disclosure, record unsupported/blocked, not pass.

Retain reviewed evidence locally. Do not infer pass from a merged PR,
synthetic fixture, p2 metadata or a successful package alone. Source
navigation, persistent evidence association and explicit native-report
multi-image selection remain implementation limitations. Independent
review, real cross-release runs and owner hardware acceptance remain
open. G0/G4 and release gates unchanged. No new dependencies.
Rollback: revert ECO-08D.

## Stabilization — capture receipt provenance

The optional sibling `capture.json` used by the packed CTF decoder for
buffer-full evidence is now included in the Perfetto input fingerprint.
Its absence is explicit (buffer loss unknown); addition, removal or changed
bytes during analysis invalidate the receipt. Linked or oversized receipts
are refused. The digest does not authenticate the producer or prove trace
completeness. Before/after checks do not constitute an atomic filesystem
snapshot. Regression tests cover these cases. No gate change; rollback by
reverting the stabilization PR.
