<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P07 — original CPU-only inference demo

This is the first executable embedded inference reference, not an
ExecuTorch or CMSIS-NN integration, general AI model importer, sensor
driver or production fault detector. It requires no third-party AI
packages, weights, datasets or accelerator. The example source and
original synthetic model are Apache-2.0; Zephyr and the selected
toolchain retain their respective licences.

## Pipeline

Four normalized nonnegative integer features (activity, vibration,
temperature proxy, imbalance proxy), range 0–127, feed six fixed
ReLU feature units, then three trained integer linear outputs:
idle, normal and anomaly. The deterministic synthetic generator
uses a fixed LCG and separated feature regimes. The readout is
trained using a multiclass perceptron. The hidden layer is
hand-designed, not learned. Scores are uncalibrated logits.
The network uses 42 int8 weights and nine int32 biases (78 bytes
of model values, excluding alignment). It uses 42 multiply-accumulate
terms, no dynamic allocation, floating point, runtime model parsing
or external inference library.

The hidden activation is clamp(sum(w*x)+b, 0, 127) / 8 with integer
truncation. The output is sum(w*h)+b; ties choose the lowest class
index. The C API rejects null pointers and feature values above 127,
leaving the output unchanged on rejection. Callers must provide
correctly sized buffers. This is an example and not suitable for
safety or equipment protection decisions.

## Reproduce and test on Linux host

From the repository root:

    python3 firmware/ai/cpu_demo/train.py --check
    python3 firmware/ai/cpu_demo/host_test.py --cc gcc

The latter compiles the actual C kernel with strict warnings and
undefined-behaviour sanitization, and compares exact scores and
labels against the Python reference. The training sample count
is 600; the separate synthetic validation set contains 300 examples.
An additional 4,096 boundary-grid inputs compare implementation
behaviour, not classification accuracy; six invalid-input cases
check rejection. No actual sensor observations are used.

Local verification: 300/300 synthetic held-out examples,
4,396/4,396 exact C/Python comparisons, six of six invalid-input
cases. All five tested source/model/header/host-test Git blob
identities match the committed files. The host regression workflow
runs on PR and main pushes without acquiring AI dependencies.

## Build on a selected Zephyr workspace

Select a supported board and the intended Zephyr/SDK environment.
From the workspace:

    west build -p always -b <board> <absolute-path-to-repo>/firmware/ai/cpu_demo

Use the existing managed environment to build and flash only when
the owner is ready. The application runs six fixed known-answer
vectors, reports class and exact integer scores, and measures
minimum, mean and maximum observed cycle-counter ticks around
inference. Counter frequency and interrupt overhead are
target-specific; these observations are not WCET or timing guarantees.
A successful run ends with AI_RESULT PASS vectors=6 failures=0.

Actual Zephyr cross-compilation, native simulation, on-target
execution, memory measurements, real-data accuracy and hardware
performance have not been verified. A build may require board
console configuration. Separate external runtime integration,
SDS capture/replay and optional accelerator qualification remain
subsequent work. Existing qualification and release gates are unchanged.
