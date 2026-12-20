<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI07 — Dataset, training, quantization and sensor capture

Open Zephyr Embedded AI Studio > Datasets & training, or Window >
Show View > Other > Zephyr AI Dataset & Training Studio. This local
native workspace previews, merges and saves labelled feature CSVs,
trains a model, reports quantized validation, exports model and
training evidence, and evaluates recorded features with an imported model.

## Dataset contract

Use a small numeric UTF-8 CSV, not a general spreadsheet:

    session,split,timestamp_us,label,f0,f1
    trainA,train,0,low,0,10
    trainB,train,0,high,110,120
    validA,validation,0,low,15,20
    validB,validation,0,high,100,115

Features are integer 0..127, 1–16 features, at most eight classes,
2048 rows and 1 MiB. Session/label identifiers are simple ASCII names.
Timestamps must increase within each session. Each session has one
explicit train or validation split. Merge only independent sessions
with distinct identifiers and matching feature order/scale. CSV formula
strings and quoted/general CSV fields are not supported. Preview shows
the first 200 rows. Train requires every class in both splits.
The session boundary reduces obvious split leakage, but does not
prove independent data collection or representative validation.
The user supplies labels, units, rights and calibration; retain the
original capture and provenance independently.

## Train and quantize

A bounded deterministic multiclass perceptron trains floating-point
readout weights/biases on fixed integer ReLU features. For each input
x, the hidden units are max(0,x-64)/8 and max(0,64-x)/8 with integer
truncation. Only the readout learns, not the hidden layer. Epoch count
is 1–40, with a fixed shuffle seed and learning rate. Validation rows
never update the model. This is a small classifier, not a general
deep-learning trainer.

For floating weights W and biases b, choose a common positive scale
S = min(127/max(abs(W)), 1000000/max(abs(b))) ignoring zero maxima;
use 1 if both are zero. Quantize W and b by rounding S times each
parameter. W fits signed int8 and b the existing bounded int32 policy.
The output uses our original ZEW-AI-1 integer runtime. Compare
floating and integer train/validation accuracy and maximum observed
validation logit error after dividing integer scores by S. The report
includes exact source dataset/model SHA-256, class order, quantized
validation confusion matrix (actual rows, predicted columns) and
epoch count. No accuracy threshold is assumed, and these metrics
do not prove real-world or hardware accuracy.

Export creates a new .zewai file and sibling .training.txt evidence
file, never overwrites. If the second write fails, the model file
may remain; do not treat it as an evidence-complete export.
Import the model in the original Studio to generate C or a Zephyr
application. Preserve the exact original dataset, model and report
locally. Replay checks all recorded features in file order against
the chosen model; this is untimed batch evaluation, not realtime
simulation. Mixed train/validation replay is not independent validation.

## Live sensor path (experimental)

Build firmware/ai/sensor_capture for a compatible Zephyr board with
an enabled accel0 devicetree alias and an accelerometer supporting
SENSOR_CHAN_ACCEL_XYZ. It is a small optional example using Zephyr
sensor_sample_fetch and sensor_channel_get. Each axis in m/s^2 is
clamped to [-20,+20], normalized to 0..127, and rounded using integer
arithmetic. It emits 100 samples with a nominal 100 ms sleep and
uptime-based microsecond timestamps (millisecond resolution); actual
cadence is not guaranteed. Keep this exact feature scaling for
training and inference. Board overlay/driver configuration may be
required. No board is flashed automatically.

Choose Capture live in the dataset workspace. For the sample:
port 49170, 3 features, 100 samples, timeout 30–120 seconds,
unique session identifier, train or validation, and one operator label
for the whole session. Start capture, start the explicitly selected
bridge, then run/reset the target as appropriate. The receiver binds
only IPv4 loopback 127.0.0.1, checks packet length and syntax, exact
sequence starting at zero, increasing timestamps, and feature bounds.
Any gap, error, timeout or cancellation refuses the incomplete capture.
No automatic partial dataset acceptance. Existing in-memory data is
replaced only after a complete capture and explicit confirmation.
Save separate sessions and merge them later.

The console protocol is one ASCII line per sample:

    ZEWAI1,0,1000,63,64,95
    ZEWAI1,1,101000,64,65,96

For an existing console pipeline, pipe the explicit local stream
through the standard-library bridge:

    python scripts/ai_sensor_bridge.py --stdin --features 3 --samples 100 --timeout 60

For an explicitly chosen physical serial port, use an independently
reviewed local pyserial environment (no automatic installation):

    python scripts/ai_sensor_bridge.py --serial COM7 --baud 115200 --features 3 --samples 100 --timeout 60 --reviewed-local-serial

Use your actual port (for Linux e.g. /dev/ttyACM0). Opening a serial
port can change control lines/reset a board. Stop other serial readers
first. Stdin can block on a producer; the receiver independently
enforces its capture deadline. UDP is not reliable and the local
port is not authenticated: other local processes could inject data.
Use a trusted isolated local session; capture sequence validation
does not establish sensor authenticity. No LAN listening, model
downloads, remote training or default pyserial dependency.

## Verification

Java regression fixtures exercise session isolation, malformed CSV,
deterministic training, validation isolation, quantized confusion,
dataset save/merge, real local UDP and cancellation. A generated C
host smoke checks two expected classes using GCC/UBSan. Python bridge
fixtures cover real loopback, console framing and invalid packets.
CI invokes these tests on PR and main; the existing core test and
p2 packaging checks include the new classes. The regression fixtures
are committed but have not been executed in this session. Native
Eclipse build/launch, actual Zephyr cross-compilation, serial/sensor
capture, calibration, real-data validation and target inference
remain unqualified. No new third-party package or data is bundled;
no release gate or hardware status is changed.
