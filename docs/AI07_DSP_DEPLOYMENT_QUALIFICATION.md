<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI07 — integrated DSP deployment, profiling and qualification handoff

## Desktop execution model

The Dataset & Training Studio owns one active Eclipse background Job at
a time. Training, acquisition/monitoring, waveform extraction and generated
application creation run outside the SWT thread. Completion is marshalled
back through Display.asyncExec. A Job completion listener also handles
cancellation before execution. Dataset/model state and controls are changed
on the SWT thread. This serializes operations within the view; it is not a
global device/serial-port reservation service or a guarantee of real-time
desktop scheduling. Cancelling generation can leave newly created files;
no cancelled result is activated.

## Automatic DSP application generation

Import a uniformly sampled waveform CSV, train a model and choose
Generate trained app. Confirm that the first raw waveform window may be
copied into the new local application. The generated project includes the
original FFT/RMS/band energy extractor, exact gain/offset/moving-average
configuration, integer neural model, reusable zew_ai_process_window()
interface, telemetry and replay benchmark. It preserves the raw waveform
and model identities and sample period. No sensor driver is selected
automatically: the board application must deliver complete normalized
32-sample signed windows with the training sample cadence. Reset the
preprocessing state between recording sessions. A plain feature CSV
does not retain its original waveform metadata. Generated paths are
exclusive, and existing files are not replaced.

Use the standard Workbench application import and build workflow, select
the intended Zephyr release, SDK and board, and inspect the generated
source. Nothing flashes or starts acquisition automatically.

## Benchmark and memory evidence

The DSP replay has three raw known-answer windows: zero, alternating
full-scale and the first imported window. One warm-up pass is followed
by 32 measured passes, yielding 96 observations each for the DSP +
preprocessing + inference pipeline and isolated inference. All 99 pipeline
outputs are checked against exact DSP features, preprocessed features and
model scores. Isolated inference checks are additional. The benchmark
uses volatile function-pointer dispatch and an observable sink. It
reports min, integer-floor mean and maximum counter ticks; console output
is outside measured regions. Counter overhead, interrupts, timer
resolution and clock behavior remain relevant. This is not a WCET test.

The application prints model/feature/logit telemetry for its first three
windows, object sizes, counter frequency, benchmark aggregates and a final
AI_RESULT. Expected successful completion:

    AI_RESULT PASS vectors=99 failures=0

Optional stack-profile.conf enables CONFIG_INIT_STACKS and
CONFIG_THREAD_STACK_INFO on supported configurations. Build with the
additional CMake option -DEXTRA_CONF_FILE=stack-profile.conf if compatible
with the selected release/board. The main-thread unused-stack observation
is taken outside the benchmark; it is not a complete stack high-water
report for the system and does not measure heap occupancy. Without this
configuration the application reports AI_STACK_UNAVAILABLE.

The Dataset Studio links to the existing Workbench visual memory profiler.
Follow the selected project/build to inspect the exact linker map after a
successful build. For combined offline evidence, retain the console log,
model, ELF and map from the intended candidate, then run:

    python scripts/ai_dsp_qualification.py --model model.zewai --log console.txt --elf build/zephyr/zephyr.elf --map build/zephyr/zephyr.map --output qualification.json

The tool validates the reported model identity, first three reference
predictions and logits, sample counts, timing aggregates and completion
marker. It observes optional stack values and records SHA-256 identities
of the model, console, ELF and map. Allocated ELF VMA address unions are
calculated without double counting overlaps; unique matching map regions
are reported with name-based category hints. This is static layout, not
physical flash occupancy or runtime RAM usage. Unassigned regions and
unavailable runtime measurements are explicit. The report cannot attest
that these independent files came from the same firmware/device. It
retains LOCAL_EVIDENCE_ONLY and never closes qualification or release gates.

## Verification completed in this increment

JDK 21 compiled a local reconstruction with six exact committed Java
source identities (AiDataset, AiIntegerModel, AiSignalPipeline,
AiDspFeatures, AiTargetTelemetry, AiDspProject), using only the two
unchanged file-writing/array-formatting helpers from AiZephyrProject in
a reduced helper class. The original synthetic model and a 32-sample
waveform fixture generated a fresh application; raw-window immutability
and refusal to overwrite were exercised. GCC C99 with optimization,
strict warnings and undefined-behavior sanitizer ran the generated code:
99/99 pipeline known answers passed, 96 observations per benchmark scope,
and both stack-unavailable and stack-available branches ran with explicit
Zephyr timer/console/stack API test doubles. The simulated ticks and
512-byte stack fixture are not target measurements.

Committed integrated host regression additionally exercises the real
generator dependency, ELF/map evidence parser and malformed report
refusal. That full script and native SWT/Zephyr compilation were not
executed in this session. Exact-head CI is required.

## Final AI Studio qualification / AI01-P08 owner handoff

The original CPU-first implementation is ready for qualification, not
a qualified release. Collect evidence for the exact reviewed candidate:

- Exact-head CI, Java/core regression, generated-C tests, p2 packaging,
  installation/upgrade and native Eclipse/SWT smoke on Windows and Linux.
- Exercise dataset import, invalid input, training cancellation, job
  cancellation before execution, visualization, export, generated project
  import/build, memory view and live monitor.
- Select independently reviewed compatible Zephyr and SDK versions, and
  build the feature-only and DSP applications for the intended boards.
- Owner-controlled flash and physical acquisition; verify sample cadence,
  calibration, feature parity, complete target telemetry, inference
  correctness and repeatability using independent test sessions.
- Set application-specific accuracy, timing, RAM/flash/stack and power
  acceptance limits before measuring. Retain the exact binary, map,
  console logs and independent measurement evidence.
- Reconcile actual linked source/runtime/model/dataset identities,
  applicable notices and source obligations using the earlier AI01
  evidence tools. Optional external ONNX, ExecuTorch and CMSIS-NN paths
  still require real reviewed dependencies and qualification; optional
  accelerator/SDS coverage is not established.
- Obtain independent owner review of all candidate evidence and remaining
  exceptions. Do not close existing gates or authorize distribution
  based only on a host fixture or a local report.

Hardware and independent review remain open. No new mandatory external
dependency, automatic flash, third-party model payload or gate change.
