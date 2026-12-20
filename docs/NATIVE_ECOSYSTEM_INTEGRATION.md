<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO — Native Zephyr ecosystem integration

Owner direction, 2026-12-07: consume upstream tooling rather than duplicate
it. Preserve the existing Eclipse, VSD, AI Studio and evidence workflows.
This is a Phase-0 feasibility increment, not a G0 approval.

## ECO-01: native target discovery (candidate)

For an explicitly selected trusted, configured Ninja **image** build,
run the existing managed Ninja executable with argument array
`["-C", "<image-build-directory>", "-t", "targets", "all"]`.
Save its successful UTF-8 stdout as a local file; do not capture stderr
as target evidence. Then run:

    python scripts/native_report_discovery.py --listing targets.txt

This reads only the supplied listing. It reports exact root target names
for native RAM/ROM reports, Kconfig tracing and hardening; it hashes the
listing and distinguishes listed, not-listed and ambiguous. It does not
execute commands or establish listing authenticity, selected build identity,
tool dependencies, freshness, target availability beyond the capture, or
successful execution. For sysbuild, repeat per explicitly selected image
using its actual build directory, not guessed names. Other generators are
not covered. Exit 0 means parsed, not qualified; exit 2 means invalid input.

Sources: [Kconfig tracing](https://docs.zephyrproject.org/latest/build/kconfig/tracing.html),
[hardening](https://docs.zephyrproject.org/latest/security/hardening-tool.html),
[footprint](https://docs.zephyrproject.org/latest/develop/optimizations/footprint.html),
[Zephyr west extensions](https://docs.zephyrproject.org/latest/develop/west/zephyr-cmds.html).

## Ordered next increments (proposed, not implemented)

| ID | Reuse | Our added value / acceptance |
|---|---|---|
| ECO-02 | Selected managed west/Ninja; native report targets | Explicit trusted workspace, exact image identity, bounded execution, cancellation, stale-artifact detection, attach native output to evidence |
| ECO-03 | Upstream tracing and Perfetto, existing optional viewers | Bind capture to matching ELF; compare observed task timing with VSD assumptions; never infer missing events |
| ECO-04 | Twister, QEMU, native_sim | Import structured test results and link VSD requirements; no automatic hardware flashing |
| ECO-05 | west spdx and native hardening | Per-image native evidence and human review; no duplicate SBOM generator or automatic compliance verdict |
| ECO-06 | Existing agent/probe integrations and read-only evidence core | MCP only after authorization and existing gates; no arbitrary commands or merge/flash by default |
| ECO-07 | Existing Eclipse UI and CLI | Integrate qualified adapters with project/profile selection and source navigation |
| ECO-08 | Current LTS and newest installed Zephyr | Windows/Linux matrix, isolated SDKs, sysbuild, unsupported-tool fallback and owner hardware acceptance |

## Security and licensing

The imported listing is untrusted. Limit reads to 16 MiB, reject invalid
UTF-8/NUL and nonregular inputs, recognize only fixed target identifiers,
do not echo arbitrary text or file paths, and never invoke commands from
the listing. This is not a sandbox against hostile local filesystem races.
No external packages, binaries, downloads, uploads or redistribution are
added. Future execution must use the existing managed process isolation,
an explicit user action, argument arrays and exact selected environment.
Keep vendor and optional tools external, with separate licence review.

Run `python -m unittest discover -s scripts -p test_native_report_discovery.py`.
Synthetic fixtures are not a physical build or a native Zephyr execution.
Independent review, CI, Windows/Linux real target listings, and exact-head
qualification remain open. No installer or public release change.
Rollback: revert the ECO-01 PR.


## ECO-03: native Perfetto handoff and VSD deadline evidence (candidate)

Use the selected trusted Zephyr 4.5 checkout's own exporter; do not vendor it.
For an existing saved single-stream CTF capture, choose a new output path:

    python <ZEPHYR_BASE>/scripts/tracing/ctf2perfetto.py <ctf>/channel0_0 --metadata <ctf>/metadata -o <new-trace.json>

This invocation is documented against upstream v4.5.0
[converter](https://github.com/zephyrproject-rtos/zephyr/blob/v4.5.0/scripts/tracing/ctf2perfetto.py)
and [tracing guide](https://docs.zephyrproject.org/latest/services/tracing/index.html).
Use the selected trusted Python and checkout, check converter exit status,
and open the export deliberately in an existing Perfetto viewer; no
automatic browser opening, network requests or trace upload. For confidential
traces use an approved local/offline viewer. Earlier releases may not ship
the converter; retain existing CTF/Trace Compass workflow.

From the Workbench repository, run the headless handoff receipt:

    python plugins/io.github.niwantha33.zew.ui/tools/rtos_analysis/perfetto_handoff.py --ctf <ctf> --elf <elf> --export <new-trace.json> --design <system.zewsystem> --expected-elf-sha256 <recorded-capture-elf-sha256> --thread-uuid <design-node-uuid> --tag 7 --period-us 10000 --deadline-us 8000

The tag, UUID, period and deadline are explicit engineering inputs: no
automatic thread-name mapping or design parsing. Record the capture ELF hash
at acquisition; supplying a hash calculated later from a candidate ELF does
not establish capture identity. The receipt hashes metadata, stream, ELF,
design and export before and after analysis; it refuses a declared ELF
hash mismatch and changed inputs. Export relationship is user-associated,
not authenticated or independently converter-verified. Export format is not
validated; this is not a viewer/parser. Single-stream directories with exactly
metadata and channel0_0 are supported; each file is limited to 128 MiB.
The local input is trusted for filesystem access, not hostile race isolation.

For timing, reuse existing SemanticTraceParser and causal_drift on original
CTF. Upstream v4.5 exporter may nudge equal timestamps per lane for display;
no Perfetto visual timestamp is used as deadline evidence. Missing markers,
release or finish evidence stay unknown; measured deadline misses are not
proof of WCET or schedulability. Exit 0: analyzer status ok (possibly unknown
individual deadlines); 2: invalid input; 3: timing unavailable/incomplete.
Do not treat zero misses as a real-time guarantee.

Tests in tests/tools/test_perfetto_handoff.py use synthetic marker records
and files; the existing core suite discovers them. Exact-head CI, a real
upstream conversion and original trace decode on Windows/Linux, automatic
conversion receipt, verified firmware identity, direct VSD UI mapping and
installed viewer handoff remain pending. No new dependencies, release or
G0 approval. Rollback: revert ECO-03.


## ECO-02: managed report execution core (candidate)

`NativeReportRunner` accepts a caller-selected absolute Ninja executable,
built image directory, fixed report target, managed environment and
explicit trusted-workspace/run authorization. It reuses ProcessEnvironment
and ProcessRunner (120-second process timeout, existing cancellation and
owned-child cleanup). It verifies the configured generator, Ninja and
cache directory, and hashes CMakeCache.txt, build.ninja, .config, ELF
and Ninja before and after the operation. Nonzero exit, truncated output
and changed inputs are not reported as native success. A missing or
invalid post-run snapshot fails rather than returning trusted evidence.

This is a headless Java core API, not an installed Eclipse action or new
CLI command. The caller must enforce genuine human authorization and
select the matching managed environment. Ninja recipes can execute
workspace code and may rebuild; the fixed target list is not a sandbox.
The existing runner merges stdout/stderr and bounds retained characters
(not every line allocation); returned text is untrusted local output,
not parsed evidence. Snapshot hashes cover only the named files, not
all dependencies, freshness, physical firmware or authenticity.
No output is automatically saved or uploaded. ECO-01 remains advisory;
unsupported targets fail through Ninja, with no silent fallback.

Synthetic core tests cover authorization, cancellation before launch,
exact argument array, isolated environment policy, duplicate cache entry,
missing PATH, duplicate environment key, exit failure, truncation and
changed inputs. The existing core suite invokes these tests.
Actual native report runs on supported releases, Windows/Linux process
qualification, full evidence attachment, and independent review remain
pending. No G0, UI, installer or hardware claim. Rollback: revert ECO-02.


## ECO-04: native Twister result import (candidate)

Reuse the selected trusted Zephyr checkout's Twister runner. In its
activated managed environment, from the checkout root, examples are:

    west twister -T <test-root> -p qemu_cortex_m3 -O <new-qemu-output>
    west twister -T <test-root> -p native_sim/native/64 -O <new-native-output>

Use the actual supported board qualifiers and a suitable simulator host
(Linux for native_sim); the example commands are not qualification
results. No automatic run, installation, device testing or flash is
performed by this increment. See [Twister documentation](https://docs.zephyrproject.org/latest/develop/test/twister.html)
and [v4.5.0 native JSON report writer](https://github.com/zephyrproject-rtos/zephyr/blob/v4.5.0/scripts/pylib/twister/twisterlib/reports.py).

Create an explicit requirement mapping JSON (example identifiers only):

~~~json
{
  "schema_version": 1,
  "links": [{
    "requirement": "VSD-MOTOR-01",
    "thread_uuid": "12345678-1234-1234-1234-123456789abc",
    "platform": "qemu_cortex_m3",
    "name": "app.motor",
    "testcase": "app.motor.deadline",
    "toolchain": "zephyr"
  }]
}
~~~

Then run:

    python scripts/twister_evidence.py --report <output>/twister.json --mapping <mapping.json>

The importer matches the exact platform, suite, testcase and toolchain.
An absent toolchain matches only an absent toolchain. Duplicate result
identities remain ambiguous; missing links remain missing. A runnable
pass needs both native suite and case pass, runnable=true and no explicit
build-only request. This is a report observation, not independent evidence
of execution, requirement correctness or coverage. QEMU/native_sim labels
are platform naming hints only. Physical hardware qualification remains
unknown. No VSD model is changed or parsed; the UUID association is
user-declared. Unknown statuses do not become passes. Exit 0 means import
success regardless of test outcomes, 2 means invalid input.

The native report and mapping are hashed as read, with a 16 MiB per-file
bound, 100,000 case limit and 2,000 links. Duplicate JSON keys, malformed
identifiers, unsupported input shape and nonregular files are refused.
Logs, reasons, source paths and device identifiers are not copied.
Identifiers are untrusted local data and may still reveal private names;
no automatic export/upload. Local files are not sandboxed against races.
No new package or redistributed binary.

Tests: python -m unittest discover -s tests/tools -p test_twister_evidence.py
The existing core suite discovers these synthetic tests. Exact-head CI,
real Twister executions on supported host/Zephyr versions, managed launch
integration, verified VSD mapping and installed GUI remain pending.
G0 remains open. Rollback by reverting ECO-04.


## ECO-05: upstream SPDX and hardening observations (candidate)

Keep the existing `zew sbom` adapter; do not regenerate or reinterpret SBOMs.
For each explicitly selected image in a trusted managed workspace, enable
CONFIG_BUILD_OUTPUT_META=y and rebuild if necessary. Use upstream
`west spdx -d <image-build> --spdx-version 3.0` and the selected Zephyr
checkout's native hardenconfig target. Zephyr v4.5.0 supports
HARDENCONFIG_PROFILE and HARDENCONFIG_JSON (see the native
[hardening script](https://github.com/zephyrproject-rtos/zephyr/blob/v4.5.0/scripts/kconfig/hardenconfig.py)).
Use a new report destination and record the generated .config SHA-256
at capture, checking it remains unchanged during the native run.
Earlier versions without native JSON are unsupported by this importer;
retain their normal upstream tools. Do not turn off existing checks.

Import the report without running native commands:

    python zew.py security-evidence --build <image-build> --hardening-report <hardening.json> --expected-config-sha256 <recorded-config-hash>

Repeat per sysbuild image; never guess image directories. The new CLI reuses
the existing upstream SPDX adapter and records native PASS, FAIL and NA
separately. It checks the native fail_count, rejects duplicate symbols and
JSON keys, hashes the config and report as read, checks the selected config
against the declared hash, and compares exact simple generated values
without exporting them. Missing values, strings and unsupported spellings
are unknown. Numeric representations are compared textually, not
semantically. A mismatch returns exit 1; malformed/missing inputs return 2.
Exit 0 means observations recorded, not security approval or even zero
reported failures. Human review is always required.

The declared hash is not authenticated capture identity. Native report
authenticity, completeness, selected hardening database, SBOM association
with actual ELF, vulnerability applicability and compliance remain unknown.
A matching hash or zero FAIL results is not a certification.
Inputs are bounded (8 MiB hardening report, 20,000 options; existing
SPDX limits unchanged). Do not fetch references or JSON-LD contexts.
No source paths, native rationales, recommendations or raw current values
are exported by this adapter; symbol names may still be private.
Local filesystem access is not a hostile-race sandbox. No dependencies,
downloads, network access or native execution are introduced.

Regression tests: python -m unittest discover -s tests/tools -p test_native_security.py
Existing core qualification discovers these tests. Real upstream reports,
actual multi-image qualification, CI, native execution wiring, independent
review and installed GUI remain pending. G0 remains open.
Rollback: revert ECO-05.


## ECO-06: read-only agent evidence interface (candidate)

A deliberately limited MCP stdio server supports protocol revision 2025-06-18.
It uses a single previously created and owner-reviewed evidence ZIP, not a
live workspace. See [MCP specification](https://modelcontextprotocol.io/specification/2025-06-18).
Start only for an explicitly approved client after reviewing the disclosure
scope and the client's data handling:

    python zew.py serve --mcp --bundle <reviewed.zip> --allow-client-read

Use an absolute trusted interpreter/script and bundle path in client
configuration; do not expose the process to untrusted clients. The flag
authorizes disclosure to that client, not onward transmission to a remote
model or service. Configure such transmission only with separate approval.
The server makes no network requests; clients may have their own network
behavior. Bundle contents and names can still be commercially sensitive.

Three tools are available: zew_build_summary (counts and graph hash),
zew_diagnose (bounded existing missing-artifact and target-conflict findings),
and zew_symbol_observation (exact non-private CONFIG symbol with provenance;
no dependency explanation). All responses are historical untrusted data,
not instructions. The existing archive integrity and schema checks run
once at startup; no client-provided paths, commands, execution, writes,
flash, memory/register access, probe control, or source upload. New
snapshots require explicit process restart. No resources or prompts are
advertised. Unsupported tool arguments fail closed. Input frames are
limited to 64 KiB; response observations capped at 100 rows. No new
dependencies or external binaries. No claim of full protocol compliance,
modern-protocol compatibility, or sandbox protection against a hostile host.

Synthetic regression tests cover the initialization handshake, discovery,
queries, provenance, unauthorized disclosure, private symbols, unknown
commands and paths, malformed frames and actual local stdio subprocess
framing. Existing core test discovery includes these tests. Exact-head CI
and interoperability with two independent MCP clients, packaging and
independent privacy/security review remain pending. G0 and G4 unchanged;
this is a feasibility increment, not approval of a production agent
integration. Rollback: revert ECO-06.


## ECO-07A: native report entry points in Eclipse and VSD (candidate)

Choose **Zephyr > Build Firmware > Native Zephyr Reports...**, or
**Native Zephyr reports…** in the Visual System Designer library panel.
The latter uses the design file's own project, not an unrelated selection.
Choose RAM, ROM, Kconfig trace or hardening by its upstream Ninja target.
Review the exact project, board, profile, Ninja executable and build
directory, then explicitly authorize execution for a trusted workspace.

The background job reuses the selected project environment, project
scheduling rule, shared BuildSession lock, registered-profile and project
lock verification, and existing managed cache checks. It refuses a changed
project/profile selection after approval. NativeReportRunner checks the
selected built image and hashes before/after input files. Cancellation is
available through Eclipse Jobs/Progress; report execution has the existing
120-second process limit, excluding preflight and lock acquisition.
A missing/unsupported target is a failure, not an automatic fallback.
There is no automatic dependency preparation, download, clean, flash or
source modification by the handler; trusted native Ninja recipes may
nevertheless execute arbitrary build code and regenerate dependencies.

The local console displays state, exit code, truncation, input hashes and
control/format-character-filtered untrusted native output. It does not
claim structured security results, current firmware identity, or a
verified engineering report. Console output can contain private data.
Only the selected already-built single image is supported: sysbuild root
or path-alias incompatibility may be refused; no guessed image fallback.

Installed VSD smoke now checks the entry point exists. Native execution
and cancellation acceptance require an installed build and trusted real
Zephyr projects. Remaining ECO-07 work: dedicated GUI imports for Perfetto,
Twister and SPDX/hardening structured evidence, approved MCP configuration,
explicit multi-image selection, source navigation and persistent evidence
association. Existing trace and task-cycle analysis remain unchanged.
No new dependencies or release gate changes. Rollback: revert ECO-07A.
