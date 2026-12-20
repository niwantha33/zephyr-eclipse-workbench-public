<!-- SPDX-License-Identifier: Apache-2.0 -->
# REL06-P09 — Community contributions and source review

Our original work is Apache-2.0 and free to share. Contributors keep their
copyright and provide contributions under the applicable licence; no assignment,
paid agreement or commercial-only licence is introduced. See
[community direction](REL06_LICENCE_DECISION.md).

## Maintainer checklist

Before the public release, confirm that contributions are made with the right
to share them, including any applicable employer or client obligations. Do
not include confidential employer/client material, credentials, or copied
code/assets without an applicable grant. Keep upstream attribution and record
modifications where required. If a specific rights question cannot be resolved,
exclude or replace the affected material; seek specialist advice for a genuine
uncertainty. No universal legal sign-off is assumed necessary for routine
open-source contributions. This checklist does not establish ownership or ask
for new permission from normally licensed upstream authors.

- [ ] Confirm authority to contribute original project material under Apache-2.0.
- [ ] Confirm the source of the listed assets, help examples and integration
  code; retain any applicable upstream terms, or replace unresolved material.
- [ ] Review the existing contribution history for concrete third-party or
  employment-rights questions; record outcomes, not private employment details.
- [ ] Record reviewer, date and exact source commit for the release review.

## Exact known review items

At main `1f4b0538e0a6e3b175952a9513a94a1244f73a8e` the complete Git tree listed 1,010 blobs.
All 20 pending ledger entries matched their recorded Git blob identities.
The list below is the **known targeted queue**, not a claim that all other
files have verified ownership. Four historical vendor excerpts were removed
in P02; two BSD SVD fixtures and the RP2040 licence remain documented.
The Nordic ADC example was compared with the exact upstream Zephyr commit;
only formatting and additional header comments differ, with existing
copyright and Apache declaration retained. No new grant is needed merely
because the example is open source; retain its required attribution.

| File | Exact blob at baseline | Review action |
|---|---|---|
| `docs/marketing-icon.svg` | `b69d958e84a7686e154603f278fe1c055d025c9e` | Confirm origin or replace if unclear |
| `examples/adc_safe_probe/boards/nrf52840dk_nrf52840.overlay` | `8c04d05bbcec2bdbf85cf0e7f9640c95b2ac8d72` | Upstream comparison recorded; retain notices |
| `firmware/trace/zephyr44/README.md` | `be31234f335b8bff9037558f5a675aea0072367c` | Confirm origin or replace if unclear |
| `firmware/trace/zephyr44/apply_pinned_backend.py` | `85ea192f100fbc255c530d9923cfae16936d2986` | Confirm origin or replace if unclear |
| `firmware/trace/zephyr44/experimental-mspm0-trace.conf` | `1f2c0025429112c905f5f6badcef89737ab8a4fc` | Confirm origin or replace if unclear |
| `firmware/trace/zephyr44/experimental-trace.conf` | `5050048d67575a191a9cfc2134fbd6c63f1271d1` | Confirm origin or replace if unclear |
| `firmware/trace/zephyr44/tracing_backend_zew_ram.c` | `9e6710007dd499eb7aeeba814f15e336cb09e927` | Confirm origin or replace if unclear |
| `firmware/trace/zephyr44/tracing_backend_zew_rtt.c` | `2405a5af8bf3cb52be07edb20bb2536a2ef9be3f` | Confirm origin or replace if unclear |
| `firmware/trace/zephyr44/zew_trace_frame.c` | `b6bc6016fc6ae45c2f4ee794c034e7f264801ef9` | Confirm origin or replace if unclear |
| `firmware/trace/zephyr44/zew_trace_frame.h` | `b7b9236038dd6b35054e691b12c2db7c66842f9c` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.core/quick-help/v1/gpio_pin_toggle_dt.help` | `7a4b73dc6ea776e0172d39bc654b4950ca03b289` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.core/quick-help/v1/k_msgq_put.help` | `feb5f921aa76b855ebdcaa3909c2fe843422518a` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.core/quick-help/v1/k_mutex_lock.help` | `2a3e26150e84cb46e82e343c681551f00213a532` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.core/quick-help/v1/k_sem_take.help` | `67bfa7d48a53050fa14e7dc69b50bb7b1725ac05` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.core/quick-help/v1/k_thread_create.help` | `d742c47bb2f15ccec1fbe40c2970483d6bf61b58` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.core/quick-help/v1/k_timer_start.help` | `ff503f9311ac58419dcdcac312936f8660f069fa` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.ui/hardware-studio/package.html` | `8a73d021e7804c8252606469d2ffcef58599dcf7` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.ui/icons/debug.png` | `7ef56eeabdb18e092e8315d5e9cd110f4ce303e3` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.ui/icons/flash.png` | `56e34a1155dc77b1e4b9435e4294ab9a0228adb1` | Confirm origin or replace if unclear |
| `plugins/io.github.niwantha33.zew.ui/tools/rtos_analysis/Zephyr_RTOS_Timeline.xml` | `3b6a09acc4ad42ccfa9c635acff9eed3b570e3f9` | Confirm origin or replace if unclear |

Keep the machine-readable [provenance ledger](source-provenance-ledger.json)
and evidence from [P02](REL06_SOURCE_PROVENANCE.md). Use the PR checklist for
new or changed material; it is a lightweight contribution declaration, not a
CLA or proof of legal ownership. Human review and exact-head CI remain pending.
No changes to licences, publication settings or engineering gates.

## 3 December remediation update

The earlier queue is the historical baseline. Three uncertain graphics have been replaced by new geometric Workbench artwork (the icons remain 20×20 RGBA PNGs; marketing artwork is SVG). No vendor logos or external artwork were used for these replacements. Original prior blobs remain in Git history and are not declared cleared. The six Quick Help records, eight experimental firmware files, hardware package HTML and timeline XML still need provenance review; no ownership finding is inferred merely from their existing attribution. The Nordic ADC upstream comparison is recorded separately. Exact-head CI and visual review remain required.

| Path | Previous blob | Replacement blob |
|---|---|---|
| `docs/marketing-icon.svg` | `b69d958e84a7686e154603f278fe1c055d025c9e` | `3afa07d6a2fba88e92a76faef87359d8bb30d041` |
| `plugins/io.github.niwantha33.zew.ui/icons/debug.png` | `7ef56eeabdb18e092e8315d5e9cd110f4ce303e3` | `a27e1778ed9dee84477b8b8517fc13e07cd79abc` |
| `plugins/io.github.niwantha33.zew.ui/icons/flash.png` | `56e34a1155dc77b1e4b9435e4294ab9a0228adb1` | `ef9ca433a2b51898bc5dc771888564866fc21fe1` |

### Quick Help replacements

All six explanation/parameter/example/requirements/mistakes bodies replaced with newly authored Workbench examples; existing API/search metadata retained and declaration checked at the exact upstream Zephyr revision. Upstream headers are not bundled. Examples have not been compiled against each board, and prior bodies are not declared cleared. Keep original source links and review maintainer contribution rights. The remaining unverified integration files are not declared original merely on the basis of these replacements.

| Help topic | Previous blob | Replacement blob |
|---|---|---|
| `gpio_pin_toggle_dt` | `7a4b73dc6ea776e0172d39bc654b4950ca03b289` | `2af807e8b2e290cabc50f3ee6f4faffca1220941` |
| `k_msgq_put` | `feb5f921aa76b855ebdcaa3909c2fe843422518a` | `81f28899b6ca4b12472de10c4f90771a95ea0906` |
| `k_mutex_lock` | `2a3e26150e84cb46e82e343c681551f00213a532` | `49db1301848ae9e9e07a77d01e24d0a4cef8d864` |
| `k_sem_take` | `67bfa7d48a53050fa14e7dc69b50bb7b1725ac05` | `e36381abf5ba64e4ff70066dd6133aeba9ab07c3` |
| `k_thread_create` | `d742c47bb2f15ccec1fbe40c2970483d6bf61b58` | `05ce60f0594ba9bbc33c64585f97554cc3ed86c5` |
| `k_timer_start` | `ff503f9311ac58419dcdcac312936f8660f069fa` | `796692e4d50199709aa21a6c5f23acf13ff85eb4` |

### TI package references

Accessed the alternate official [SLASEX6C datasheet](https://www.ti.com/lit/ds/symlink/mspm0g3507.pdf#page=7), rendered page 7 and compared all 64 primary identifiers in `PIN_NAMES` to Figure 6-2. They match in numerical order. The official [SLAU873E guide](https://www.ti.com/lit/ug/slau873e/slau873e.pdf?ts=1795263349700#page=2) section 1.4 extracted page 2 text identifies MSPM0G3507SPMR as evaluation device; page rendering was unavailable for that guide. The code uses the factual labels, not the TI page image. This resolves the cited data identity and transcription question; it does not independently establish authorship of the HTML/CSS/JS or broader hardware correctness.

### Integration file evidence and retained source notices

The repository history query for each remaining integration path returned the introduction commits below. This is useful provenance, not proof of copyright ownership or a claim that no external expression was copied. The patcher explicitly includes retained/modified Zephyr anchors; the five pinned upstream Apache-2.0 file headers were inspected and applicable Wind River and Intel notices added to the script and scoped third-party attribution. The other experimental files remain source review items; they do not bundle vendor RTT source or binaries. The TI data was verified separately. Maintainer rights review and exact-head CI remain pending.

| Path | Earliest returned introduction commit |
|---|---|
| `firmware/trace/zephyr44/README.md` | [`c3ca61965c8b`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/c3ca61965c8b3b958e0af0f62c49b2cac5a2adbb) |
| `firmware/trace/zephyr44/apply_pinned_backend.py` | [`89fd92b2a639`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/89fd92b2a639047aea4a38b98dde568e1e9e338c) |
| `firmware/trace/zephyr44/experimental-mspm0-trace.conf` | [`d5900472e6ff`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/d5900472e6ff0adbd80133f473ea6bcd065115de) |
| `firmware/trace/zephyr44/experimental-trace.conf` | [`18b921112f43`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/18b921112f43f9153788efa2a3d87e9bb3dcbfa6) |
| `firmware/trace/zephyr44/tracing_backend_zew_ram.c` | [`b113b2cf990b`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/b113b2cf990bbcbb9aaf6b77989dfbf92db54fd7) |
| `firmware/trace/zephyr44/tracing_backend_zew_rtt.c` | [`1904892b2e0f`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/1904892b2e0fd02c09e259f2f633b17c2dea1274) |
| `firmware/trace/zephyr44/zew_trace_frame.c` | [`0a4f840448eb`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/0a4f840448eb1fdab61e2610884ec44bcb564a22) |
| `firmware/trace/zephyr44/zew_trace_frame.h` | [`cf6d3ce71e04`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/cf6d3ce71e04c40e124bfa8b09b49ebad5f4b012) |
| `plugins/io.github.niwantha33.zew.ui/hardware-studio/package.html` | [`7d51a59530dd`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/7d51a59530dd28f8564b2483110b0b417da23c53) |
| `plugins/io.github.niwantha33.zew.ui/tools/rtos_analysis/Zephyr_RTOS_Timeline.xml` | [`3d0f46b2bf4b`](https://github.com/niwantha33/zephyr-eclipse-workbench/commit/3d0f46b2bf4b5801635905dc0516d01db1f22bb4) |

## Owner-directed ADC replacement — 3 December 2026

The derived ADC overlay (historical blob `8c04d05bbcec2bdbf85cf0e7f9640c95b2ac8d72`) is replaced by a newly authored internal-supply-only configuration (blob `12203f059b1566d2b86130e49e2e6f262c6a8206`). The old attribution is preserved in the root notice index. This intentionally retires the prior external/differential measurements. The existing ADC diagnostic source and Windows firmware scenario are retained. Owner asserted ownership of the project and directed removal of copied source; this is not proof of third-party rights. Build and hardware evidence remain pending.

## 3 December firmware patch source minimisation

Replaced the historical patcher blob `5ad93daacb693d07b17ca1fb5f5ff8ff0df83bb5` with recipe blob `3e470254afb4f6a4edc53525f66f0406fd8208ba`. No embedded upstream anchor or replacement blocks remain; the exact source is obtained from the locally installed pinned Zephyr. All five output texts were compared against the previous transformation and matched byte-for-byte; the runtime recipe also verifies the exact expected output blob IDs. The existing upstream notices remain for historical and locally modified files. No change to the C backends, gates or physical qualification. Exact-head firmware CI remains pending.
