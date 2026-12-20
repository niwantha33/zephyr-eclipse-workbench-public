<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI07 — Zephyr Embedded AI Studio: import, preview and C deployment

Open Window > Show View > Other > Zephyr Embedded AI Studio in the
installed Workbench. The native SWT view follows Eclipse's current theme.
Import the original synthetic example at
firmware/ai/cpu_demo/synthetic.zewai (same Apache-2.0 original model
parameters as model.h, derived from train.py; no third-party data).
Inspect the SHA-256, model topology, parameter bytes and MAC terms.
Enter 60,65,100,10 and click Run inference: the expected result is
anomaly, with scores -37,-25,62. These are logits, not probabilities.

## Supported model interchange

The first supported import is a bounded, original text interchange,
ZEW-AI-1, not ONNX, TFLite or ExecuTorch. A UTF-8 file with extension
.zewai contains seven lines in order:

    ZEW-AI-1
    shape=1,1,2
    labels=a,b
    w1=1
    b1=0
    w2=0,0
    b2=0,0

Shape is inputs, hidden units, outputs. Limits: 1–16 inputs,
1–32 hidden units, 2–8 outputs, 32 KiB total bytes. Labels are unique
ASCII identifiers. Weights are row-major signed int8; biases are
bounded signed integers from -1000000 to 1000000. Inputs are 0–127.
The two dense layers use exactly the original P07 arithmetic:
hidden = clamp(W1*x + b1, 0, 127) / 8, truncating to an integer;
scores = W2*hidden + b2. Ties select the lowest output index.
This is not a general quantization format and does not imply
conversion compatibility with an external runtime.

## Portable C backend

Export C header writes a new .h file with compile-time dimensions,
static weights, source model SHA-256, zew_ai_infer() and zew_ai_label().
Add the header to the intended application, and use the normal
Zephyr project build. For the synthetic demo:

    #include "zew_ai_model.h"
    uint8_t input[ZEW_AI_INPUTS] = {60, 65, 100, 10};
    int32_t scores[ZEW_AI_OUTPUTS];
    int index = zew_ai_infer(input, scores);

No allocation or floating point is used by the generated C backend.
Provide correctly sized buffers. Invalid input returns -1 without
changing output. Export does not overwrite existing files, edit the
project, build, install or flash. One model header per translation
unit is supported. Keep the original model, export identity and
applicable notices with the project; import is not a licence grant.
Generated runtime code is Apache-2.0; imported model rights are
not changed by export. The generated header and model are not
included automatically in the Workbench distribution.

## Verification and remaining work

Local Linux host verification compiled the exact committed Java
importer, test, original model and generated C99 test harness, with
JDK 21 and GCC strict warnings and undefined-behaviour sanitizer.
Six known-answer Java cases, malformed inputs and models, non-overwrite
export, variable shape and tie cases passed; 4,396/4,396 generated
C scores and labels matched the original Python reference. The
five local file Git blob identities matched the repository. CI
runs the Java test in the existing core suite and the C backend
comparison in the CPU regression workflow. P2 verification checks
that the native view and importer classes are present.

Native Eclipse compilation/launch and on-target Zephyr execution
are not verified in this increment. No MCU latency, model accuracy
on real data or actual linked memory usage is claimed. ExecuTorch,
CMSIS-NN and TFLite Micro adapters, standard-model conversion,
project build/flash integration, data capture/replay and hardware
qualification remain follow-ups. No new external dependency or
release gate change.
