<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-07D — Native security and SPDX evidence preview

In Eclipse select an imported Zephyr project, then **Zephyr > Build Firmware >
Import Native Security and SPDX Evidence...**. Choose the exact image build
directory (for sysbuild select the image explicitly), existing upstream
hardenconfig JSON and the configuration SHA-256 recorded at capture. The
selected project's build profile provides the initial directory and Python;
a manually chosen image is not verified to belong to that profile.

Generate the original reports explicitly using the upstream ECO-05 workflow
in [native ecosystem integration](NATIVE_ECOSYSTEM_INTEGRATION.md). This
action does not run west, Ninja, hardenconfig or SPDX generation.

The installed preview delegates to the exact headless native_security
reader and existing SPDX reader. CI's Studio resource synchronization
checks the packaged source against the original. The existing isolated
Python launcher and cancellable process runner stage only trusted bundled
helpers, with a 45-second process timeout. Local input limits and provenance
checks remain those of ECO-05.

The read-only preview preserves all reported PASS/FAIL/NA counts, SPDX
document states, hashes and limitations. It displays at most 500 option
rows, prioritizing configuration discrepancies, then reported failures.
The total and omitted row counts are explicit. Use the existing full
headless command for all rows:

    python zew.py security-evidence --build <image-build> --hardening-report <hardening.json> --expected-config-sha256 <recorded-config-hash>

A configuration value mismatch is displayed as a warning (exit 1);
invalid or mismatched capture hash, failed execution or truncated output
is refused. Zero reported failures is not a security pass. Native evidence
is not authenticated, tied to the current ELF, or independent firmware
attestation. No CVE applicability, licence compliance or security
certification conclusion. No model/source changes, automatic persistence,
network access, firmware build or flashing. No new dependencies.

Regression cases exercise the bundled preview through the isolated
launcher contract, compare aggregate results with the canonical core,
preserve discrepancy status, reject wrong capture hashes and verify row
limits. Exact-head CI, installed menu and desktop interaction, real
upstream hardening/SPDX reports and cross-version qualification remain
pending. G0 remains open. Rollback: revert ECO-07D.
