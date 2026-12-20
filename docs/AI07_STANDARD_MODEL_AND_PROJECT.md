<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI07 — standard conversion, optional runtime adapters and project generation

## Generate an application from Studio

Import a validated .zewai model, enter a test input, then choose
**Generate Zephyr app**. Select a parent directory and a fresh folder name.
The generator creates CMakeLists.txt, prj.conf, src/main.c,
src/zew_ai_model.h, README.md and a generation record containing the exact
source model SHA-256. Existing files and projects are never overwritten.
A failed generation is retained for inspection, not reported as success.

The application tests the zero vector, full-scale vector and selected
input against host-computed exact logits and class indices. It prints
observed inference cycle-counter ticks. Import the directory using the
existing Zephyr application import workflow, select the intended board
and managed SDK, then explicitly build. No automatic build or flash
occurs. The expected console line is AI_RESULT PASS vectors=3 failures=0.
Host smoke uses an original kernel/printk test double; it is not Zephyr
cross-compilation or MCU latency evidence.

## ONNX conversion (optional reviewed host environment)

The converter supports only a static batch-one, opset 13 integer graph
with IR versions 7–10:

UINT8 input -> MatMulInteger -> Add -> Clip(0,127) -> Div(8)
-> Cast(UINT8) -> MatMulInteger -> Add -> INT32 output.

Both weight matrices are INT8 with implicit zero points, biases and
activation constants are INT32. The graph must be exactly the supported
chain with distinct inline initializers, no custom operators or external
tensor data. Labels are explicitly supplied. The converter transposes
weights into ZEW-AI-1 row-major layout and applies its strict dimensions,
bias and label limits. It does not quantize float models, approximate
unsupported operations, import arbitrary ONNX topologies or run the graph.

    python scripts/ai_onnx_convert.py --model model.onnx --labels idle,normal,anomaly --output model.zewai --reviewed-local-runtime

Use a separately reviewed CPU-only ONNX/numpy environment; do not install
anything into managed Zephyr Python. The CLI flag is an operator assertion,
not an independent licence attestation. Preserve the original ONNX bytes
and conversion identities; the command prints both SHA-256 values.
Input limit 1 MiB. The generated file is data-only and opens in Studio.

Run the opt-in real ONNX fixture regression in the reviewed environment:

    python scripts/test_ai_onnx_convert.py

The fixture tests original integer weights, exact conversion and refusal
of changed activation, custom domains, external data and duplicate labels.
ONNX is unavailable locally and this real fixture suite was not run.
See upstream operator definitions at https://onnx.ai/onnx/operators/.

## CMSIS-NN adapter (experimental, target-side)

The original adapter at firmware/ai/adapters/zew_ai_cmsis_nn.h is an
opt-in candidate against the documented v5.0.0 fully-connected API.
It is not a default dependency or an approved version selection.
Review the exact CMSIS-NN source, Zephyr integration, ABI, build options
and CPU architecture before enabling it. Add the adapter beside the
generated zew_ai_model.h and explicitly configure/link the reviewed
CMSIS-NN implementation in the selected application. Use
zew_ai_infer_cmsis_checked(input, scores) instead of zew_ai_infer.

The first dense layer calls arm_fully_connected_s8 with identity
requantization and [0,127] clamp; the division by eight and second layer
retain the original exact integer semantics and int32 logits. The
adapter bounds scratch requirements and returns an error for any
numerical mismatch with the CPU reference. The qualification adapter
always computes the reference too; it is not a speed benchmark.
The original C API test double verifies success/error/mismatch handling,
not real CMSIS-NN arithmetic or target integration.
API reference: https://arm-software.github.io/CMSIS-NN/v5.0.0/group__FC.html

## ExecuTorch export (experimental, host-only)

An opt-in exporter constructs a PyTorch integer network from validated
ZEW-AI-1 model data; no pickle or arbitrary model code is loaded. It uses
the portable ExecuTorch export APIs, with no accelerator delegates,
and loads only the newly generated candidate program in the reviewed
host runtime. Before writing the requested .pte, it compares its exact
INT32 output scores with the independent Python integer reference.
Unsupported operators, missing kernels, failed export or numerical
mismatch must fail, not silently use float or CPU reference output.

    python scripts/ai_executorch_export.py --model model.zewai --output model.pte --reviewed-local-runtime

Use independently reviewed compatible CPU-only PyTorch and ExecuTorch
versions. No actual artifact/version has been approved here. A successful
command would establish HOST_REFERENCE_MATCH_ONLY, not MCU execution,
licence clearance, an ExecuTorch firmware project or a performance result.
The local environment does not contain ExecuTorch; this path is unexecuted.
API reference: https://docs.pytorch.org/executorch/stable/pathway-quickstart.html

## Verification boundary

Local JDK 21 and GCC/UBSan compiled the exact model importer, project
generator, project regression and generated C application with Zephyr
test doubles; all three generated known answers passed, as did invalid
input and overwrite refusal. The exact adapter and original CMSIS API
test double passed success, API failure and output mismatch cases.
The six tested source/data Git blob hashes matched the committed files.
The existing core/CPU regression jobs include these tests. No new
external package, model binary or vendor archive is bundled.

Native Eclipse launch, actual Zephyr cross-build, real ONNX conversion,
real ExecuTorch export/runtime, real CMSIS-NN linking, memory, timing,
sensor capture/replay and hardware qualification remain open. Do not
promote these experimental adapters into managed defaults. Existing
licence evidence and release gates remain unchanged.
