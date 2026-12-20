<!-- SPDX-License-Identifier: Apache-2.0 -->
# Visual System Designer (VSD)

## VSD-01: graphical architecture foundation

In Eclipse, select a project or folder and choose **File > New > Other > Zephyr > Zephyr System Design**. Create a `system.zewsystem` file. Double-click this file later to reopen the design.

- Drag a block from the library onto the canvas, or select it and press Add block.
- Drag a placed block to change its position. Arrow keys move the selected block; Shift increases the step.
- Rename or delete selected blocks. Select a source, press Connect, then select the destination. Disconnect works in the same direction.
- Undo and Redo operate on the latest 50 edits. Save uses normal Eclipse editor dirty state. Save refuses external modifications rather than overwriting them.
- The details panel shows kind, name, position and incoming/outgoing connection counts.

The UTF-8, tab-delimited format contains a version header, node UUIDs, kind, coordinates and display name, optional thread settings since version 2, resource settings and typed links since version 3, referencing stable UUIDs. The core model is independent of SWT. Unsupported versions, dangling links, duplicate IDs and invalid records are rejected. Files are ordinary workspace resources suitable for version control. No C source, Kconfig, device settings or runtime state is modified. Node names are display labels, not generated C identifiers. Generic connections represent untyped architecture relationships only. Typed operations are described below. Overlapping blocks may obscure connectors; automatic layout, zoom and routed edges are not included.

## Qualification

Core regression tests: `VisualSystemModelTest` (JUnit 4, existing Tycho test module).

Owner UI acceptance on the installed workbench (Windows and Linux):
1. Create a design in an existing Zephyr project, drag each available block kind onto the canvas, and verify the details panel.
2. Rename, move and connect two blocks; reject self-links and duplicate links; disconnect and undo/redo.
3. Delete a connected block, verify incident links disappear, and undo.
4. Save, close, reopen and compare positions, names and links. Confirm no application files changed.
5. Edit the saved file externally while the editor has unsaved changes; confirm Save refuses to overwrite the changed file.
6. Open a malformed or unsupported-version file; confirm a diagnostic appears and the file remains untouched.
7. Exercise keyboard movement and scrolling, including a design extending past the initial viewport.

Status: implementation candidate. Full Tycho build, installed native UI tests, independent owner review and any target-side validation remain unverified until evidence exists. VSD-01 does not claim real-time or firmware qualification.

## VSD-02: thread design properties

Select a thread block and press **Thread properties…** in the details panel. Enter the signed Zephyr priority, activation type, interval where applicable, relative deadline, worst-case execution time (WCET), and requested stack bytes. Press OK to apply; Cancel leaves the design unchanged. Clear thread settings restores the explicit unconfigured state. Undo/Redo also restores property edits.

| Input | Meaning |
| --- | --- |
| Priority | Signed integer; smaller numbers mean higher scheduling priority; negative is cooperative, nonnegative preemptible in the ordinary thread priority domain. Target-specific limits and reserved priorities are not validated yet. |
| Periodic interval | Positive period in microseconds |
| Sporadic interval | Positive minimum inter-arrival in microseconds |
| Aperiodic | No interval |
| Deadline / WCET | Optional positive integer microseconds; blank means unknown, never zero measured execution |
| Stack | Positive requested bytes, not actual allocated or measured usage |

Invalid values are rejected. WCET exceeding the deadline or release interval produces a warning, not a silent correction or a schedulability verdict. Unknown timing remains explicit. Deadline is a design assumption, not an automatically configured Zephyr scheduler deadline. No inferred defaults, target validation, generated code, or scheduling guarantees are provided.

Version 2 stores an optional record per configured thread: T, UUID, priority, activation, intervalUs, deadlineUs, wcetUs, stackBytes (tab-separated). Zero in the persisted timing fields represents unspecified/not applicable. Version 1 loads without loss of nodes and links and without fabricated thread values; the next actual save writes the current version. Older editors cannot read newer formats. Unknown versions, duplicate records, and settings for missing or non-thread nodes are rejected. The editor uses the existing undo/redo and save mechanisms.

Qualification: `VisualThreadSettingsTest` covers migration, activation modes, signed priority, round-trip persistence, clearing/deletion, warnings and invalid records. The existing model tests remain in place. Installed UI acceptance: configure each activation mode, attempt invalid inputs, check unknown values/warnings, cancel, undo/redo, save/reopen, clear settings, and confirm non-thread controls are disabled. Exact-head CI and installed Windows/Linux UI evidence remain pending.

## VSD-03: RTOS resource design and typed operations

Select a resource block and choose **Resource properties…**. Configure the applicable fields, or clear them to mark the resource unconfigured. These values are design inputs, not target allocation evidence.

| Block | Properties | Thread-to-resource operations |
| --- | --- | --- |
| Queue (Zephyr message queue) | Message bytes, capacity, power-of-two buffer alignment | QUEUE_PUT, QUEUE_GET |
| Mutex | Explicit initially unlocked mutex | MUTEX_LOCK, MUTEX_UNLOCK |
| Semaphore | Initial count, maximum count | SEM_TAKE, SEM_GIVE |
| Event | Requested startup 32-bit mask | EVENT_POST, EVENT_WAIT_ANY, EVENT_WAIT_ALL, EVENT_CLEAR |
| Timer | Positive initial delay and nonnegative period in µs; zero period is one-shot | TIMER_START, TIMER_STOP, TIMER_STATUS_SYNC |

To add an operation, select the calling thread, press Connect and select the resource. Choose the operation and a nonzero mask for event operations. Arrows point from caller to resource, including queue GET; they are not data-flow arrows. Generic links remain available and never imply an operation. Multiple distinct operations between the same nodes are allowed; Disconnect prompts for the exact connection. Undo/Redo applies to all edits. The details panel lists the first six incident links; labels may overlap where multiple connections share a path.

Validation rejects wrong endpoint kinds, duplicate operations with identical masks, invalid counts, masks, timings and alignment. Queue storage is capped conservatively at signed 32-bit size. Actual target RAM, alignment, timeout/tick limits and configuration remain unverified. An event startup mask is a requested initialization action, not an automatic kernel initial value. Timer periods and delays describe a requested start, not automatic activation. Operations are declarations of possible interactions: no execution ordering, timeout behavior, ISR support, event wait reset semantics, ownership proof or deadlock verdict is inferred. Generation and analysis must treat incomplete or generic relationships explicitly.

Version 3 adds R records (UUID, kind, kind-specific fields) and extends L records with operation and decimal mask. Version 1 and 2 migrate to generic links and unconfigured resources without fabricating values. Unsupported versions, malformed, duplicate, dangling and wrong-kind records fail closed.

Qualification: six new JUnit tests in `VisualResourceSettingsTest`, existing model regressions updated. Installed UI acceptance: configure and clear all five kinds, choose each compatible operation, reject invalid input, exercise event masks and selective disconnection, undo/redo, save/reopen and migrate legacy designs. Exact-head CI and installed UI testing remain required.

## VSD-04: deterministic C and Kconfig scaffold

Choose **Generate C…** in the graphical editor. Review the proposed files and warnings, then select a parent directory. The exporter creates a new `zew-system-generated` directory and refuses any existing directory. It does not edit the source application, merge Kconfig, invoke west or flash hardware. A failed write can leave a partial directory; inspect it and choose a new destination. The input snapshot includes unsaved diagram edits.

| File | Purpose |
| --- | --- |
| CMakeLists.txt | Standalone Zephyr application definition |
| prj.conf | Multithreading, priority range and events configuration |
| zew_system.h / .c | Static kernel objects, stacks, explicit start APIs and typed operation wrappers |
| main.c | Minimal application integration point; initializes event startup masks |
| GENERATION.txt | UUID-to-symbol mapping, design assumptions, warnings |
| design.zewsystem | Exact model snapshot used by the export |

Configured threads use static stacks and thread control blocks. A start function accepts the developer-supplied entry, arguments and delay; an atomic guard rejects duplicate starts and a null entry. Thread restart is intentionally not supported. Main does not automatically start any thread or timer. Activation, period, WCET and deadline remain design assumptions in the manifest; they do not generate a scheduler or imply real-time guarantees. Resource definitions use Zephyr kernel macros. Typed links generate explicit API wrappers with caller-supplied timeout/reset/data arguments as applicable, not a guessed execution sequence. Callers remain responsible for queue buffer sizes, synchronization, ownership, context and return-value handling. The wrappers do not enforce caller identity. Generic edges and components produce warnings rather than invented firmware.

Display labels are not inserted into C or configuration. Symbols use stable node UUIDs and operation identifiers. Missing resource/thread settings block generation; unsupported priority values and excessively large timer timings also block generation. The current generator uses a conservative priority domain of -128..126 and timer interval limit of 2147483647 µs. Build assertions check configured priority bounds and reserved MetaIRQ levels. Actual board RAM, stack padding, queue alignment, timeout tick conversion, Zephyr version compatibility and other target constraints remain unverified. No new dependency or schema version is introduced.

API references (public Zephyr documentation):
- https://docs.zephyrproject.org/latest/kernel/services/synchronization/events.html
- https://docs.zephyrproject.org/latest/doxygen/html/group__event__apis.html
- https://docs.zephyrproject.org/latest/kernel/usermode/mpu_stack_objects.html
- https://github.com/zephyrproject-rtos/zephyr/blob/main/kernel/Kconfig

Qualification: four JUnit tests in `VisualSystemGeneratorTest` cover all resource definitions/operations, validation, deterministic output, display-label isolation and explicit unresolved behavior. These are source-level tests, not target firmware evidence. Owner acceptance: generate from a fully configured graph, verify no original files changed, try exporting again to the same parent (must refuse), inspect the manifest, build the standalone project with the selected Zephyr SDK and board (e.g. `west build -b <board> <export-directory>`), add reviewed entry functions, then separately qualify runtime behavior. Build/CI and installed UI evidence remain pending.

## Remaining stages

| ID | Feature | Status |
| --- | --- | --- |
| VSD-01 | Native drag-and-drop architecture editor and persistent model | Candidate; qualification pending |
| VSD-02 | Thread priority, period, deadline, WCET and stack configuration | Candidate; qualification pending |
| VSD-03 | Typed queues, mutexes, semaphores, events, timers and relationships | Candidate; qualification pending |
| VSD-04 | Reviewed Zephyr C and Kconfig generation | Candidate; qualification pending |
| VSD-05 | CPU utilization, RMS and response-time analysis with explicit assumptions | Candidate; qualification pending |
| VSD-06 | Deadlock, priority inversion and resource conflict detection | Candidate; qualification pending |
| VSD-07 | State machines and sequence diagrams | Candidate; qualification pending |
| VSD-08 | Reverse engineering existing C applications, with provenance | Candidate; qualification pending |
| VSD-09 | Runtime evidence overlay from RTOS Analysis Studio | Saved-trace integration candidate; continuous streaming unavailable |
| VSD-10 | Architecture documentation and qualification reports | Candidate; qualification pending |

Use stable IDs to associate future configuration, generated symbols and measured runtime evidence. Maintain explicit schema migrations when the persistent format evolves. No new third-party dependency was introduced by VSD-01.

## VSD-05: scheduling analysis

Choose **Scheduling analysis…** in the block library. The read-only dialog analyzes the current in-memory design, including unsaved edits. It lists per-thread demand, response times and limitations.

- CPU demand: U = sum(C_i / T_i), using exact rational arithmetic for comparison with 100% and rounded decimal display. Sporadic T is the minimum inter-arrival time. Unknown WCET or interval, aperiodic activation and unconfigured threads make the displayed total an incomplete subtotal.
- Rate-monotonic sufficient bound: U <= n(2^(1/n) - 1). Applicable only to independent periodic tasks with implicit deadlines, unique supported preemptible priorities and shorter periods assigned higher priority. Above-bound is inconclusive, not proof of failure. Numerical boundary cases are reported separately.
- Fixed-priority response recurrence: R_i^(0) = C_i; R_i^(k+1) = C_i + sum over higher-priority tasks j of ceil(R_i^(k)/T_j) C_j. Lower numerical Zephyr priority is higher priority. For periodic/sporadic tasks with constrained deadlines and positive known WCET/interval/deadline, iterate to a fixed point or until the deadline is exceeded. Multiplication is guarded against integer overflow; a global 100,000 interference-term budget bounds work and reports inconclusive tasks rather than false passes.

The analysis is conditional on an ideal single CPU, independent tasks, full preemption, zero release jitter, blocking, ISR demand and overhead. Resource edges, timers, workqueues, cooperative and shared-priority scheduling, SMP, actual scheduler configuration and real hardware are not qualified. Incomplete or unsupported task sets suppress response-time results for all tasks. The dialog does not infer resource blocking from topology or claim measured CPU use. VSD-06 will add resource-risk analysis; measured runtime evidence belongs to VSD-09.

Example: three independent periodic tasks with (C,T,D) in microseconds of (1000,5000,5000), (2000,10000,10000), (2800,20000,20000), with priorities 1,2,3, yield U=54%, RMS sufficient bound about 77.9763%, and response times 1000, 3000, 6800 µs. These are model values only.

Qualification: eight JUnit cases in `VisualSchedulingAnalysisTest` cover known task sets, harmonic above-bound success, overload, sporadic constrained deadlines, incomplete/unsupported inputs, overflow-safe arithmetic, resource limitations and empty models. Installed UI acceptance: enter the example, verify values and assumptions, then test missing WCET and duplicate/cooperative priorities. Exact-head CI and native UI evidence remain pending.

## VSD-06: resource-risk screening

Choose **Resource risks…** in the block library. The read-only report analyzes the current design, including unsaved edits, and identifies related blocks by name and stable UUID.

| Check | Interpretation |
| --- | --- |
| Mutex cycle | Alternating thread/mutex acquisition graph contains a cycle; a simple cycle witness is reported. |
| Priority contention | Higher and lower preemptible priority threads declare acquisitions on the same mutex. |
| Priority inversion exposure | Intermediate-priority threads exist between those potential contenders. |
| Unmatched lock/unlock | A thread declares one mutex operation but not its counterpart. |
| Queue | Missing producer or consumer operation. |
| Semaphore | TAKE without modeled GIVE; initial tokens may be exhausted. |
| Event | ANY/ALL mask cannot be covered by modeled initial/post bits; explicit CLEAR overlaps waiting bits. |
| Timer | Status synchronization without modeled start; multiple potential starters. |
| Incomplete model | Unconfigured nodes or generic links prevent complete interpretation. |

The cycle detector builds a spanning forest of undirected thread-to-mutex acquisition edges and reports a simple alternating cycle for every additional edge that closes a path. This detects possible circular-wait topology, not actual lock ordering or nested acquisition. The priority screen covers known ordinary preemptible priorities only and reports exposure, not proven inversion or a quantified blocking bound. Zephyr mutex priority inheritance, resource hold time, timeouts, release sequence, ISR interactions, scheduler configuration and calls outside the graph remain unverified. Event union coverage is necessary but not sufficient for simultaneous ALL bits. No findings is not a safety qualification.

No firmware, schema or scheduler changes are introduced. The analysis does not feed a guessed blocking term into VSD-05. Future state/sequence models and runtime overlays can provide richer evidence.

Qualification: eight new JUnit cases in `VisualResourceAnalysisTest` cover acyclic and cyclic graphs, witness validity, priority contention, unmatched ownership operations, queue/semaphore supply, event masks, timer conflicts and incomplete input. Installed UI acceptance: construct a two-thread/two-mutex cycle, inspect the UUID witness, remove one acquisition and re-run; add three priority levels sharing a mutex; exercise missing producers, event masks and multiple timer starts. Full CI and installed UI evidence remain pending.

## VSD-07: visual state machines and sequence diagrams

Choose **Behavior diagrams…** in the block library. The native editor opens an isolated draft of the current architecture. OK applies both diagrams as one undoable editor change; Cancel discards all changes. Save the architecture normally to persist the behavior.

**State machines:** select a thread owner, add/rename/delete states, set an initial state and add/delete labeled directed transitions (including self transitions). Each thread has its own machine. The first state is initially selected as the initial state; deleting it leaves the initial state unspecified until another is selected. Names are unique within a machine. The canvas uses a deterministic grid layout and state selection by clicking a block. The transition list preserves full labels even when the canvas truncates or overlaps them. No transition ordering, guard evaluation, event dispatch or code generation is inferred.

**Sequence diagram:** add labeled messages between existing architecture blocks, including self messages, and move messages up/down or delete them. The diagram displays participant lifelines and ordered message arrows. One scenario per architecture is currently supported. Sequence order represents intended interactions, not elapsed time, actual scheduling, synchronization or captured trace evidence.

**Persistence:** schema v4 adds state (S), transition (X) and message (M) records using stable UUIDs. Prior v1/v2/v3 designs load with no fabricated behavior; older tools do not support v4 files. Removing an architecture node cascades to its owned states, dependent transitions and incident sequence messages. Removing a state removes its transitions. Duplicate IDs/names/transitions, dangling references and cross-thread transitions are rejected. Maximums: 128 states, 256 transitions, 256 messages and 80-character labels; design text cap increases to 512 Ki characters. The existing architecture undo/redo and dirty-state mechanisms apply.

The diagrams are documentation and design inputs, not executable statecharts, automatic generated behavior or safety evidence. VSD-05/VSD-06 retain their original analysis scope. VSD-04 generation does not execute or interpret these diagrams. Automatic layout can overlap labels/edges, and advanced UML fragments, multiple sequence scenarios, guard semantics and simulation are deferred.

Qualification: six new JUnit tests in `VisualBehaviorModelTest` cover round trips, thread ownership, cascading deletion, invalid records, legacy loading, duplicate transitions and limits. Installed UI acceptance: create two thread machines, draw a self-loop, change the initial state, add/reorder messages, cancel a change, apply/undo/redo, save/reopen and verify architecture-node deletion. Full CI and installed UI evidence remain pending.

## VSD-08: reverse engineering existing C sources

Create an empty system design and choose **Import C architecture…**. Select the application source directory, review the discovered blocks, candidate operations, source observations and limitations, then apply or cancel. The import is one undoable change. It never edits the source application or replaces a nonempty design.

Recognized lexical candidates are explicit K_THREAD_DEFINE, K_MSGQ_DEFINE, K_MUTEX_DEFINE, K_SEM_DEFINE, K_EVENT_DEFINE and K_TIMER_DEFINE declarations, plus direct resource API calls with &symbol arguments in a uniquely identified same-file thread entry body. Integer literal queue/semaphore parameters are recovered when valid. Unknown thread activation/timing and timer delay/period remain unconfigured; thread macro stack and priority arguments are retained as observations rather than invented complete thread settings. Dynamic initialization, helper calls, aliases, computed expressions, conditional compilation, shadowing, build membership and cross-file entry resolution are not reconstructed. Duplicate declaration symbols are skipped as ambiguous. Imported links are candidates only.

Schema v5 persists historical declaration provenance (relative path, physical line, SHA-256 of decoded UTF-8 text, bounded observation) per node; prior schemas v1–v4 load without fabricated evidence. The details panel shows this evidence and the generator warns about imported objects. Call-site evidence and unresolved diagnostics appear in the review dialog, not in the persisted model. Evidence is not automatically synchronized when source changes.

The bounded, read-only directory traversal accepts .c/.h UTF-8 files, skips hidden and selected build/module directories and symbolic links, and limits directory depth, entries, file count, total bytes, tokens and diagram size. Choose the actual application source subtree rather than an entire SDK. No compiler, preprocessing, CDT AST or external dependencies are introduced. The lexical importer must not be treated as a complete reconstruction of a configured build. Manual review is required before analysis or generation.

Qualification: five JUnit regression tests cover static definitions, typed call candidates, comment/string/directive masking, ambiguous symbols, unknown expressions, dynamic calls, evidence persistence and legacy migration. Installed UI acceptance: import a known application, inspect file/line and hash, compare against the actual build, cancel/retry, save/reopen, undo/redo, and reject nonempty destinations. Exact-head CI and installed UI testing remain pending.

## VSD-09: runtime evidence overlay

Choose **Attach runtime overlay…** in Visual System Designer. This subscribes to the existing Zephyr CPU Load view in the same workbench page. Select the same application project in CPU Load and deliberately load a saved CTF capture. Select a design thread, choose **Map selected thread…**, and explicitly select an observed thread label. CPU percentage is rendered on the corresponding diagram block and the details panel displays exclusive running nanoseconds and the original trace label. The banner identifies the saved CTF, selected build and analysis interval. Changing the CPU Load time window automatically replaces the displayed measurements after valid analysis completes.

This is an event-driven display of historical runtime evidence, not continuous hardware streaming. The existing LiveTraceStreamingHandler deliberately disables streaming. No debugger, serial port, socket, target operation or independent decoder is created by VSD-09. Capture must be performed through the existing explicitly authorized capture workflow; the overlay never initiates it.

The CPU Load view clears published evidence on analysis restart, failure, project change or disposal; incomplete/no-scheduler results cannot publish an overlay. File sizes and modification times of metadata/channel0_0 must match before and after analysis for publication. Mapping is session-only, one-to-one, explicit and scoped to the selected trace/build identity; it is discarded on design edits, undo/redo, different capture identity or detachment. No automatic name matching, ISR-to-thread assignment or zero-fill of missing measurements occurs. Duplicate/blank observed labels are not eligible. Unique labels are not proof of thread identity, particularly when the underlying trace decoder aggregates names. File stamps are not cryptographic evidence, and a capture can change after analysis; the banner always describes historical evidence rather than current target state. Reanalyse after any external change. No resource occupancy, thread state at the current instant, deadline or schedulability conclusions are inferred.

Qualification: five JUnit cases in `VisualRuntimeOverlayTest` cover explicit mapping, duplicate/unknown labels, deleted/resource nodes, window replacement, zero evidence and invalid percentages. Installed UI acceptance: load a complete capture, map a thread, change the time window, load a different or incomplete capture, change project, close CPU Load, detach/reopen, and confirm stale values are removed and no design dirty state is introduced. Hardware and installed UI qualification and exact-head CI remain pending.

## VSD-10: engineering documentation and qualification

Choose **Engineering report…** in the block library. Review the Markdown report, then select a parent directory. A new `zew-engineering-report` directory contains `ENGINEERING_REPORT.md`, the exact UTF-8 `design.zewsystem` snapshot (including unsaved edits), and `SHA256SUMS.txt` for the design snapshot. Existing directories are refused; a failed export can leave a partial new directory. No source, firmware, design dirty state or qualification gate is changed.

The report includes architecture nodes, UUIDs, configured thread/resource parameters, source provenance, connections, requested stack and queue payload subtotal, conditional CPU demand/RMS/response analysis, structural resource risks, state machines, ordered messages and generator readiness. It optionally includes explicitly mapped historical saved-CTF observations, only when the current trace file stamps match the analyzed capture at report creation. Missing or changed evidence is omitted, never estimated. The snapshot hash identifies the design, not the firmware or trace. Markdown labels are escaped. Output is deterministic for the same design and supplied runtime evidence.

The requested memory subtotal is not actual RAM consumption or a fit check. The scheduling and resource analyses retain their original assumptions. A generator acceptance result is not compilation. Runtime observations remain separate from design assumptions and cannot establish current target state, deadlines or correctness. Reports are marked NOT QUALIFIED and all owner checklist items remain unchecked. The preview/export is a historical snapshot; repeat it after any design or evidence change.

### Chapter qualification and remaining gaps

The ten VSD work packages now have implementation candidates. Continuous hardware trace streaming remains deferred because the existing streaming transport is disabled; VSD-09 delivers saved-trace integration. Other deliberate limitations include lexical rather than compiler-backed import, static resource risk screening rather than proven deadlock freedom, one sequence scenario per architecture, and non-executable behavior diagrams. No gate is closed by this report.

| Acceptance area | Required evidence |
| --- | --- |
| VSD-01–03 | Native Windows/Linux creation, edit, save/reopen, validation and schema migration |
| VSD-04 | Compile exported scaffold against exact supported Zephyr SDK/board; inspect generated configuration and memory map |
| VSD-05–06 | Known analytical examples, unsupported inputs, resource warnings and independent review |
| VSD-07–08 | Behavior persistence, cascading deletion, source review against actual configured build |
| VSD-09 | Complete saved capture, explicit thread mapping, window/project/capture changes, hardware verification |
| VSD-10 | Preview/cancel/export, verify design hash, no-overwrite retry, compare report with model and analysis results |

Four new JUnit cases in `VisualEngineeringReportTest` verify report content, snapshot integrity, incomplete design handling, runtime/design separation and Markdown escaping. Full exact-head CI, native UI and board qualification remain outstanding until independently evidenced. Hardware testing is reserved for the owner.

## Integrated qualification — VSD-IQ01

Baseline main `d0fd242000e4e718419676ddf7b3eec2a8de2164` includes the ten implementation stages. This work package adds executable integration checks to existing CI, not a claim of completed qualification.

| Check | Automated evidence |
| --- | --- |
| Source-to-report pipeline | Tycho JUnit `VisualSystemIntegrationTest`: import, configure, behavior, roundtrip, scheduling reference values, resource screening, code generation, explicit runtime projection, report snapshot and cascading deletion. |
| Installed Eclipse candidate | `VisualSystemDesignerSmoke` runs through the existing native Workbench smoke at both CI screen sizes: actual workspace editor registration, palette controls, keyboard movement, undo/redo, save/reopen, behavior and analysis/report dialog creation, no unsolicited runtime evidence. |
| Generated firmware | `VisualSystemFirmwareProbe` creates a fresh scaffold covering all five resource types, supported typed operations and cooperative/preemptible threads. `scripts/vsd_generated_firmware_build.py` builds it on the existing pinned managed Windows Zephyr environment for Nucleo F446RE, verifies generated Kconfig, compile command membership and linked ELF, and retains hashes of the exact inputs/config/ELF. No generated C is substituted or edited by the probe. |
| CI evidence | Existing PR/main and publication qualification workflows run the generated build check before any trace patching; retain `vsd-generated-build.json` with workbench/Zephyr revision and board. No qualification gate, branch protection or release approval change. |

Fixture evidence is synthetic except for the real compile/link result when the managed build actually runs. The native smoke does not automate every modal dialog edit, export filesystem interaction or physical trace acquisition. Windows installed UI, additional boards and physical runtime acceptance remain owner tasks. Continuous live streaming remains unavailable. No hardware tests are initiated.

At preparation, the six workflow runs for the baseline main SHA had failed before any recorded job steps; the exact runner-side cause was not exposed in the job records. Local GitHub checkout was blocked by DNS, and Maven was unavailable. New tests and firmware build have not been executed here; require successful exact-head CI before claiming qualification. G0 remains open.

### VSD-IQ02: local core qualification when hosted CI is unavailable

PR #68 is merged into main at `ad5d6dec753b2283b8dc56c9740d5f371cbbcff5`. All six hosted workflow runs at that revision failed. The package and Windows jobs report no assigned runner and no steps; the package log is unavailable (404). No source-code failure or billing diagnosis is established by these records. Owner must investigate Actions account/runner availability; do not bypass the existing gates or repeatedly retry without resolving the service issue.

From a local checkout containing VSD-IQ02, with Python, Git and JDK 21 installed, run:

```powershell
python scripts/vsd_qualify_local.py --output vsd-local-qualification.json
```

The command uses JUnit 4.13.2 and Hamcrest Core 1.3 from the local Maven cache by default. Supply `--junit-jar` and `--hamcrest-jar` for trusted existing jars elsewhere, `--maven-cache` for a different local cache, or `--java-home` to select the JDK. It never downloads dependencies. It compiles the actual VSD Java core and original JUnit tests in a temporary directory, requires all eleven baseline test classes and at least 58 executed tests with a successful JUnit summary, and emits a source/dependency-hashed local receipt only on success. Existing receipts are not overwritten. Use a fresh filename for retries. A dirty checkout is labeled and the exact tested source files are hashed; it is not exact-commit CI evidence.

This local check is intentionally narrower than the required Tycho, installed Eclipse, managed Zephyr and hardware qualification. All those outcomes are explicitly NOT_RUN in its receipt; release qualification remains NOT_QUALIFIED. Three Python contract tests cover missing sources, unavailable local dependencies, and incomplete/failing JUnit summaries. The local runner and its tests require execution on an accessible checkout. Hosted CI, G0, publication and independent review requirements remain unchanged.

## VSD-11–14: graphical editing and navigation

This enhancement candidate preserves the existing version-5 design format, UUIDs,
typed operation semantics, undo/redo, source provenance, code generation and
historical saved-trace restrictions. It does not change project firmware.

| Stage | Implementation |
| --- | --- |
| VSD-11 | Colour-coded rounded RTOS blocks with kind header, name and compact configuration or historical CPU summary; scrollable library, scrollable inspector and wrapped action bars. |
| VSD-12 | Zoom 50–200%, reset, fit, Ctrl+wheel, middle-button pan, overview with clickable navigation, grid visibility and optional 20-unit snap. View controls do not modify persisted positions or dirty state. |
| VSD-13 | Deterministic kind-grouped automatic layout (one undoable model edit), nonoverlapping Add block placement, bounded orthogonal connector routing with obstacle scoring and arrows. Same-direction operations are grouped on the canvas, with exact operations retained in the model/inspector. |
| VSD-14 | Double-click or Enter opens the selected block properties (rename for components); right-click offers properties, rename, connect, disconnect, delete, undo/redo, layout and fit. |

Mouse, keyboard, and drag/drop coordinates are mapped back into logical design units.
Existing files can be reopened without conversion. Explicit auto layout changes
positions; zoom, pan, grid and overview do not. Snap is off initially and affects
new drops and moved blocks, not mere selection. Auto placement/layout use aligned
positions irrespective of the snap toggle.

Routing is a bounded heuristic, not a globally optimal graph solver: it tries
orthogonal corridors and prefers short unobstructed paths. An obstructed fallback
is dashed and marked when there is room for a label. Edge crossings and overlapping
labels may remain on dense graphs; manual block movement is allowed to overlap.
During a drag the incident connections use a lightweight preview; committed
positions trigger recalculation. Fit respects the 50% minimum zoom, so very large
designs still require scrolling/panning. Zoom and view preferences are session-only.
No new third-party graphics library is introduced.

### Qualification

Five pure Java geometry regression cases cover zoom/grid bounds, maximum-size
nonoverlapping deterministic layout, free placement, intermediate obstacle routing,
and direction/mask-preserving grouping. The installed native smoke additionally
checks zoom, unchanged model state, reset, minimap and context menu presence,
auto layout as one undoable edit, redo and saved-state reopening.

Manual installed UI acceptance on both host platforms:
- Open an existing design, inspect the readable card text and resize the window.
- Zoom, pan, navigate the overview and fit; verify the design stays clean.
- Drop/move/select blocks at several zoom levels with snap on and off; verify
  the logical positions, especially at the canvas bounds.
- Auto layout, undo and redo; confirm UUIDs, properties, typed links and behavior
  remain unchanged. Check routing around a blocking node and dense connections.
- Double-click thread/resource/component blocks; cancel and commit properties.
  Use the right-click actions and verify disabled actions without a selection.
- Save/reopen, generate C and export the engineering report; confirm semantic
  content remains intact. Recheck historical CTF overlay after edits.
- Measure responsiveness at the maximum node/link counts and verify high-DPI,
  dark/light theme and narrow-window behavior.

Status: implementation candidate. The new tests have not been executed in this
session; full exact-head build, native GUI qualification and owner review remain
required. Existing VSD qualification evidence belongs to the previously tested
revision; no new runtime/target qualification or release approval is implied.

## VSD-15C — task navigation and application source editing

Use **Find task…** to filter thread names or stable UUIDs and reveal the selected task on the canvas. Use **Open thread code…** in Block Details or the context menu to open the existing UUID-associated user C source in Eclipse. The standard Eclipse editor handles editing and saving; the VSD does not rewrite user sources. Generate C first, or select an existing export using **Select code folder…**. The selected folder is remembered for the current editor session only. Its design snapshot must contain the selected thread UUID and the source file must exist. The export can be older than the current design; opening a source does not establish build or model synchronization.

Owner acceptance (not yet executed): create two named threads, configure and export, find each thread by name, open and edit its source, rename a thread and verify the same file opens, reopen the design and reselect the export, and verify missing source/wrong export errors. Verify cancellation leaves existing files unchanged. Double-click retains the properties action. In-place regeneration and imported-source navigation remain separate work.

## VSD-15H — guarded in-place regeneration

Select an existing VSD-15A/B or later compatible export, then choose **Regenerate C…**. The design snapshot reconstructs the previous generated output; the preview lists changed managed files, new thread stubs and removed thread sources retained on disk. A managed file that differs from both its previous expected contents and the proposed contents blocks regeneration. Existing main.c, user thread source files and other custom files are never replaced. Modified CMake or prj.conf is preserved if no replacement is needed; otherwise reconcile manually before retrying. Removed thread sources remain on disk but are excluded from generated CMake. Alias changes may require manual application edits.

Save other dirty editors and stop builds/external edits before regenerating. Each replacement uses a same-filesystem atomic move; the entire multi-file operation is not atomic. A backup of managed files remains under .zew-regeneration-backup-*; inspect it and reconcile new stubs if an I/O failure interrupts the operation. Older exports without the readable-name header are not supported. No build or flash is performed. Qualification: verify rename, addition, removal, custom source preservation, modified generated-file rejection and stale-plan rejection; regression cases are provided, not executed here.

## VSD-15I — integrated qualification gate

The VSD-15 changes are a stacked implementation candidate, not qualified release evidence. The offline runner now requires 13 named regression classes (including scheduling timeline and regeneration) and at least 69 successful tests; discovery also includes other matching VSD test classes. The installed smoke handles the custom naming dialog, checks VSD-15 actions and creates the scheduling timeline dialog. The cross-stage fixture exercises stable identity, extended timing analysis, timeline, observed elapsed budget and user-code preservation after regeneration.

From the final integrated checkout, run:

```powershell
python -m unittest discover -s tests/tools -p test_vsd_qualify_local.py
python scripts/vsd_qualify_local.py --output vsd15-qualification.json
````

Then use the repository's normal Tycho/package and installed Eclipse qualification gates. Do not waive failed checks. Installation acceptance: create and rename tasks, locate/edit their sources, enter WCET/period/deadline values, inspect the baseline and extended analysis and timeline, regenerate and verify the edited sources remain byte-identical, and reopen the saved design. For observed timing, use explicit application cycle markers in a saved CTF; verify unknown evidence remains unknown. Actual target build, flash, physical timing measurements and live monitoring qualification remain owner tasks.

Current session: no full Java build or test run; local Git checkout failed DNS resolution and local JUnit/Hamcrest jars were not found. The preceding candidate's hosted package workflow reports failure; its job log is unavailable (404). No successful qualification receipt or release approval is asserted.
