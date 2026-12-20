<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-07B — Twister evidence preview

In Visual System Designer choose **Import Twister evidence…**, then select
the saved native twister.json and the explicit requirement mapping
documented in ECO-04. The selected project supplies Python. The installed
helper is staged in a temporary directory and executed with isolated Python
arguments and the existing cancellable ProcessRunner (45-second timeout).
No west, Twister, build, flash, network request or project modification
is initiated. The result is a scrollable, read-only local JSON preview
including observed states and hashes; failed or truncated output is refused.

The canonical importer now lives under the UI bundle's tools/rtos_analysis
directory. The existing scripts/twister_evidence.py entry point delegates
to it; no second implementation or new dependency. The test suite checks
equivalence and malformed input via an isolated local Python process.

The preview is not a verified mapping to the open design, a requirement
coverage report or an execution attestation. It neither persists evidence
nor changes the model. Names can contain private information; keep output
local. Source authenticity, actual target execution and hardware
qualification remain unknown. No G0 or release gate change.

Qualification pending: existing exact-head CI, packaged resource inspection,
installed desktop interaction and real reports. Independent review required.
Rollback: revert ECO-07B.
