# REL06-P06 — Firmware dependency licence evidence

**Purpose:** help people understand the licence obligations of the actual firmware they choose to distribute; Workbench does not relicense their firmware.
See [community licensing policy](LICENSING.md) and [release checklist](LICENSE_AUDIT.md).
**Technical build evidence; licence review of actual distributed firmware is separate.**

The managed firmware matrix uses the pinned Zephyr 4.4.0 commit `684c9e8f32e4373a21098559f748f06915f950c9`. Its actual [upstream west spdx command](https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/scripts/west_commands/spdx.py) supports SPDX 2.2/2.3 and requires a CMake codemodel-v2 query before configure. Do not substitute Zephyr 4.5 JSON-LD instructions. Add the query before the existing real configure. After all existing per-target checks, independently observe the exact final build using the same managed Python/Git environment. Seven scenarios retain separate `windows-firmware-licence-evidence.json` in both existing Windows artifacts; no change to the existing qualification JSON or gates.

- Actual west project list, manifest revision and observed Git HEAD, immediate upstream notice hashes; frozen manifest output hash when available. Partial board-dependent checkouts may prevent a full freeze. No module fetch.
- Exact compile database source rows, relative scoped paths, hashes and SPDX header marker observations (first 16 KiB); unresolved paths are counted, not assumed absent. Generated sources are separate.
- Attempt upstream SPDX 2.3 with a fresh output directory, bounded time. Record document versions, SHA-256, size and licence/unknown counts; no fabricated SBOM or raw upstream document publication. Failed generation or missing documents stays explicitly open.
- Bind to existing .config, compile database, map and ELF fingerprints before/after collection. No source-to-linked-ELF proof.

Three synthetic regression tests exercise scope, unknown evidence and bounded hashing. Exact-head Windows CI not yet verified. Actual per-file licence review, full frozen manifest contents, upstream raw SPDX review, header/link graph, SDK includes, signed image/MCUboot bootloader if separately built, trace firmware, binary blobs and corresponding source remain open. A successful build or report is not legal clearance. No new tools or paid dependencies. Keep existing publication hold and owner review.

## Current community interpretation

Apply upstream licence conditions to what is actually distributed. Missing evidence is a review item, not proof that an open-source licence prohibits redistribution. This technical record does not impose new terms on recipients. Existing project release checks remain unchanged. [Historical wording and evidence](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/REL06_FIRMWARE_LICENCE_EVIDENCE.md).

## Actual SPDX status — 3 December 2026

Opened Windows evidence artifact 15699270141 (verified archive digest and CRC). All seven scenario reports exist but every upstream SPDX status is incomplete-or-not-observed. Do not present this as successful SPDX generation or a complete firmware SBOM. Investigate the generator preconditions and output; firmware licensing remains separate from the Workbench-only p2/CLI packages.

## Actual seven-scenario SPDX results — 3 December 2026

Opened Windows firmware artifact 15705084007 (SHA-256 `b86d031bc0a1d0e7dc6f732051e68367dad54c2007d9a0b77b5b7c4975545b9a`). Its seven reports cover TI MSPM0, STM32, Nordic, Nordic ADC, ESP32-S3 Xtensa, ESP32-C3 RISC-V and MCUboot. **All seven report** `upstream_spdx.status=incomplete-or-not-observed`, `documents=[]`, `raw_documents_retained_in_artifact=false`, `schema_validated=false`. No upstream SPDX document was produced or retained. The report also shows `modules.freeze_status=not-observed`; 60–64 west projects per scenario are `checkout-not-observed`. The collector discarded the `west spdx` return code and stderr, so the precise command failure cannot be recovered from this artifact. This PR adds bounded command diagnostics and a fresh independent one-target rerun to expose the actual error. It does **not** claim the seven SPDX documents are fixed. Required docs are app.spdx, zephyr.spdx, build.spdx and modules-deps.spdx in SPDX-2.3, plus review of sdk.spdx if generated. Full upstream documents, schema validation and dependency closure remain outstanding.

## SPDX diagnosis — 12 December 2026

Root cause found in code, against the pinned Zephyr commit
`684c9e8f32e4373a21098559f748f06915f950c9`; no new SPDX document is claimed.

- Upstream `west spdx` needs two preconditions, not one: the CMake
  codemodel-v2 query before configure, **and** `CONFIG_BUILD_OUTPUT_META=y`
  so the build creates the `zephyr.meta` file (`KERNEL_META_PATH`) that
  zspdx opens. The symbol defaults off, and Zephyr's CMake deletes the meta
  file when it is off.
- The Windows firmware matrix created the codemodel query but never enabled
  `CONFIG_BUILD_OUTPUT_META` in any of the seven scenarios (generated apps,
  the MCUboot config, and the copied GPIO/ADC examples all omit it). Every
  scenario therefore reached the generator without its meta file, which is
  consistent with all seven reporting `documents=[]`.
- Fix: the matrix now enables `CONFIG_BUILD_OUTPUT_META=y` in each
  scenario's copied/generated `prj.conf` before configure. The collector
  also records the three preconditions (`config_build_output_meta`,
  `kernel_meta_file_present`, `codemodel_reply_index_present`) in every
  report, retains the diagnostic tail where west reports the actual
  failure, and can no longer label a nonzero-exit command as observed.
- Still external: rerun the real Windows matrix (or the same seven builds
  on a real Zephyr workspace) and retain the new
  `windows-firmware-licence-evidence.json`. Only then can
  `observed-upstream-spdx-2.3` be claimed, and schema validation, raw
  document review and dependency closure remain separate work. Exact-head
  CI is billing-blocked, so this rerun has not happened yet.
