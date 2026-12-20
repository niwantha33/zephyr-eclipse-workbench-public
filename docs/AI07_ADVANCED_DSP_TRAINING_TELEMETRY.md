<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI07 — DSP features, trainable dense network and target telemetry

Open Embedded AI Studio > Datasets & training. No external AI or DSP
runtime is required. Existing fixed-ReLU training and CPU inference
remain available.

## Waveform feature extraction

Import waveform CSV with exact header:

    session,split,timestamp_us,label,sample

One signed, normalized channel (-127..127), uniform integer sample
period in microseconds, nonoverlapping 32-sample windows. A session
must be contiguous, use one split and label, and contain an integral
number of windows. The importer refuses gaps, period mismatch,
repeated sessions, out-of-range samples, and incomplete windows.
Limit: 1 MiB or 16,384 samples, whichever is smaller. Each output
feature row uses the last timestamp of its window.

The original radix-2 FFT uses 80 butterflies, fixed coefficients
scaled by 32768, integer truncation, rectangular window and no
floating point in the generated C. RMS is floor(sqrt(sum(x^2)/32)).
For spectral features use one-sided squared magnitude: twice the
power of bins 1..15, once the power of Nyquist (bin 16), excluding DC.
Sum bins 1..3, 4..7 and 8..16 separately; divide by 32^2 * 127^2,
multiply by 127, round and saturate. The four feature columns are
RMS, low-band, middle-band and high-band normalized energy, in that
order. Bin frequency is k * Fs/32, where Fs=1000000/period_us.
These are fixed-band normalized values, not dB, physical units or
calibrated PSD. Low signals may quantize to zero; spectral leakage
and aliasing remain. Anti-alias filtering, uniform sampling and
physical normalization belong to the capture application.

The Studio draws the first-window spectrum and keeps waveform
identity and period in the training report while that imported
dataset remains loaded. Saving/reloading or merging plain feature
CSVs does not preserve the waveform sidecar; retain the source
waveforms, sample periods and provenance separately. Do not merge
incompatible preprocessing or sample rates.

Export DSP C header provides zew_dsp_extract(input,features).
The generated inference application still consumes extracted feature
vectors: explicitly integrate the DSP header before its existing
gain/offset/average preprocessing and inference. The acquisition
driver, waveform buffer and fixed sampling cadence remain the
application author's responsibility. No automatic ADC configuration,
FFT accelerator, multichannel or arbitrary-size FFT is supplied.

## Train both layers

Select Train both dense layers (QAT), 1–32 hidden units and 1–100
epochs. Training uses a deterministic seeded stochastic-gradient
algorithm with softmax cross-entropy, trainable hidden weights and
biases, and trainable output weights and biases. Hidden parameters
are shadow floating values with integer weights rounded at a fixed
scale of four; the centered bias mapping and hidden integer clamp/
division are the same as deployed ZEW-AI-1 inference. Backpropagation
uses a straight-through approximation inside the activation clamp.
The readout uses floating training weights on hidden/15; after
training a common positive scale quantizes readout weights and
biases so integer logits can be divided by 15*S. Training curves
report end-of-epoch train/validation accuracy before the final
readout quantization (hidden already quantized). The report records
first-layer quantized parameter changes, final integer accuracy,
logit error, and dataset/model identity. This is a fully trainable
two-dense-layer classifier, not a CNN/RNN or arbitrary neural graph.
Saturation may stop gradients; convergence and useful accuracy
are not guaranteed. Validation sessions do not update weights.
Use a separate independent final test for model selection.

## Target-side telemetry

Generated Zephyr projects now emit three known-answer frames with
model identity, cycle-counter frequency, observed elapsed cycles,
timing scope, exact model-input features, class and logits. A
reusable zew_ai_telemetry.h can instrument an application's own
inference loop. Call zew_ai_emit after the measured interval and
pass sequence beginning at zero, actual counter frequency, delta,
scope flag, model input, selected index and scores. Use a single
thread with exclusive console framing; concurrent console output
may interleave and invalidate frames. Model-only scope is infer;
the generated preprocessing variant is pipeline. If the frequency
changes between the before/after observations the generated test
refuses the frame. Counter wraps beyond one 32-bit interval, frequency
changes within that interval, timer resolution and interrupt overhead
are not accounted for; do not interpret this as MCU CPU instructions,
WCET or guaranteed real-time performance. See Zephyr system timing
documentation at https://docs.zephyrproject.org/latest/kernel/services/timing/clocks.html.

Choose Start target monitoring, select the exact .zewai, and enter
port, sample count and timeout (default 49171,3,60). Then start
the explicit local bridge and run the target:

    python scripts/ai_sensor_bridge.py --stdin --target-telemetry --port 49171 --samples 3 --timeout 60

Alternatively use --serial COM7 --baud 115200 --reviewed-local-serial
instead of --stdin, in a separately reviewed pyserial environment.
Use your actual serial device. Opening the port can reset a board.
No auto-download or automatic hardware operation occurs.

The receiver validates model SHA-256, sequence, input/score shape,
clock and timing scope, and compares exact class and all logits
against the host reference. The chart displays target-reported
elapsed microseconds and highlights numerical mismatches. Incomplete
sessions remain provisional. The protocol is local and unauthenticated,
and does not attest device identity, firmware contents or raw-DSP
correctness; only exact transmitted model-input features are compared.

## Verification

Local JDK 21 compiled the exact Git-blob-matched six Java core
files and AiAdvancedPipelineTests. Seven reference signals including
three tones agreed with independent DFT magnitudes within the
declared fixture tolerance, uniform waveform import and refusal,
session-isolated training, cancellation, target identity/clock/
sequence rejection, numerical mismatch and actual loopback tests
passed. Original synthetic training achieved 80/80 train and 2/2
validation after quantization; 14 quantized first-layer parameters
changed. These tiny fixtures do not establish real-data accuracy.
Generated C99, compiled with strict GCC warnings and UBSan, matched
256/256 Java DSP vectors and 2/2 trained-model logits and rejected
invalid input. An isolated generated C telemetry emitter, compiled
with an explicit printk test double, round-tripped into the real
Java decoder with exact logits and observed 42 fixture ticks. No
real hardware clock was measured.

The committed regression script repeats the Java/C feature and model
checks; existing host regression workflow includes it. Generated
application regression has been extended for telemetry frames, and
the bridge fixture covers loopback and gap refusal. Full reactor,
native Eclipse, real Zephyr cross-build, native console/sensor,
DSP stack/cycles, actual MCU inference and exact-head CI remain
unqualified. No new third-party payload, external service, release
gate change or hardware qualification.
