<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-07C — Native Perfetto evidence preview

Open **Zephyr Task Drift (Saved CTF)**, or open **Analyze observed cycles…**
from a VSD thread. Select an imported project and the original saved
CTF directory. Supply the actual application marker tag, period and
deadline. Choose **Perfetto evidence...** and select an existing upstream
Perfetto JSON export, matching ELF and saved .zewsystem file. Enter the
ELF SHA-256 recorded at capture and the explicit design thread UUID.
The optional Task Drift thread ID, anchor and WCET are not part of this receipt.

The existing ECO-03 importer is staged from the installed bundle and
executed using the selected project's Python, isolated launch and
cancellable ProcessRunner with a 45-second timeout. The summary shows
original CTF cycle/deadline observations, unknowns and SHA-256 provenance.
It excludes detailed cycle rows; the existing Task Drift view remains
available for those. Exit 3 is shown as incomplete/unavailable evidence,
not as a pass. Invalid/mismatched input or truncated output is refused.
No source or model files are modified; no automatic evidence persistence,
external converter, viewer, network or target action occurs.

Produce the upstream export explicitly using the existing ECO-03 procedure.
The export is not parsed or authenticated; visual timestamps do not
provide timing evidence. The declared hash is not independent firmware
attestation. The UUID is user-associated, not validated against the
saved model. Original single-stream CTF restrictions remain unchanged.
No schedulability guarantee, hardware qualification or G0 approval.

Tests add summary provenance checks and isolated CLI rejection of a
mismatched ELF. Existing tools suite discovers these cases.
Exact-head CI, actual upstream conversion, installed GUI interaction,
verified capture identity and Windows/Linux qualification remain pending.
No new dependencies. Rollback: revert ECO-07C.
