<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI07 — Visual signal pipeline, network designer and live inference

Open the existing Zephyr Embedded AI Studio > Datasets & training.
This increment builds on the dataset/capture workspace; no new runtime
or third-party dependency is introduced.

## Signal preprocessing

Load a labelled normalized-feature CSV. The visual overlay plots one
selected feature from the first recording session (up to 200 samples),
raw versus processed, with a fixed 0–127 axis and sample-index order.
Gain is 0–400%, offset -127–127, trailing-average window 1–16 samples.
For each normalized input x, the transformation is

    v = clamp((x * gain_percent + 50) / 100 + offset, 0, 127)
    y = floor(sum(last min(window, samples_seen) values of v) / count)

The first division is nonnegative integer division. The moving average
is causal, not a centered window; timestamps are preserved, and the
window is in samples, not time. Each independent recording session
gets its own reset state. Default gain 100, offset 0, window 1 is identity.
These settings do not convert physical units, infer sample rate, perform
FFT, or substitute for sensor calibration. Training and replay use a
derived dataset; the loaded raw snapshot is not modified.

## Graphical neural designer and curves

The diagram displays input, fixed ReLU feature layer, and trainable
readout dimensions plus exact model parameter bytes and MAC terms.
Choose a common hidden threshold 0–127 and rising, falling or both
polarities per feature. Both produces two units per feature; one
polarity produces one. Inputs and output classes follow the dataset.
This is a deployable bounded architecture designer, not a general
drag-and-drop arbitrary graph or fully trainable multilayer network.

Train with 1–40 epochs. Each epoch records actual training-update
mistakes and end-of-epoch floating readout training and validation
accuracy. Completed training displays these accuracy curves; the
report retains the exact counts and the final quantized metrics.
Validation rows do not update parameters. If the operator repeatedly
chooses preprocessing, topology or epoch count using validation
results, that validation is no longer an independent final test;
retain a separate unseen session for final acceptance.

Changing settings invalidates the pending trained result. Export
creates the model, a matching preprocessing C header, and a report
with raw and processed dataset hashes, model identity, recipe and
epoch history. As before, interrupted multi-file export may leave
partial files: review all three before using them.

Generate trained app creates a new application using the exact trained
model and preprocessing configuration, including a resettable fixed-size
C ring buffer and three sequential raw known-answer vectors. The
generated test checks the transformed feature vectors, class indices
and logits. Import the application through the existing Zephyr
application workflow, choose board/SDK and build explicitly. The
cycle observations in this generated variant include preprocessing
and inference. Neither compilation nor flashing is automatic.
The ordinary model-only generation path remains available for
already preprocessed inputs. The .zewai format itself does not
embed the preprocessing configuration.

## Live inference

Choose Start live monitoring and select a local model. Confirm that
the displayed preprocessing recipe matches its training; this is an
operator assertion, not an automatic provenance check. Enter port,
sample count and timeout; start the existing local console/serial
bridge after listening starts. The model input shape determines the
required feature count. The existing bounded IPv4 loopback protocol
validates packet sequence, timestamps, size and normalized features.
The dashboard displays the model SHA-256 and filter settings, sample
count, latest predicted class and logits, class counts, observed
host inference nanoseconds (excluding preprocessing), and raw/processed
feature and predicted class-index histories for the most recent 120
samples. UI refresh is throttled to approximately 100 ms; no hard
real-time deadline is guaranteed. A session is provisional until
capture completes; cancellation, gaps, timeout or errors do not
qualify a partial result. Local packets are not authenticated.

This is live **host** inference using the existing sensor stream,
not measurements of deployed MCU predictions, target WCET or actual
hardware accuracy. Use the generated target application's cycle output
and independent real-device testing for on-target qualification.
No board operations, downloads or external services are triggered.

## Evidence and remaining qualification

The isolated preprocessing implementation was copied from the committed
Git blob and compiled with JDK 21 using a compile-only dataset test
double (dataset methods were not exercised). Five Java known answers
and five generated C99 known answers passed, including reset and
invalid-input refusal, with strict GCC warnings and UBSan. The new
integrated Java dataset/design/history/loopback fixtures and generated
C project regressions are wired into the existing host test suite and
CI; those full suites were not executed in this session because the
execution container cannot resolve GitHub for a checkout. Native
Eclipse launch, actual Zephyr cross-build, real serial/sensor tests,
target inference and exact-head CI remain unverified. Existing
licence policy and release gates are unchanged.
