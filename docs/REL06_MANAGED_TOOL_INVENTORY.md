# REL06-P05 managed Windows tools

**Purpose:** record the licences and notices of tools used for builds, and distinguish external installations from our distributed IDE.
See [community licensing policy](LICENSING.md) and [release checklist](LICENSE_AUDIT.md).
The existing Windows firmware qualification job inventories the managed Python,
MinGit and SDK installations, plus the ESP32-S3 and MCUboot Python environments
when present. The `windows-firmware-evidence` artifact contains
`windows-managed-tool-inventory.json` with the qualification SHA, relative paths,
file sizes and SHA-256 digests. Notice and native files are marked for review.
Optional environments that were not provisioned are reported as `not-observed`.

The collector reads only selected directories of the disposable CI installation.
It rejects links, junctions and unsupported entries, bounds file size, total bytes
and entry count, and exports paths and hashes without file contents.

Review the observed notices against the pinned Python lock files and
[setup licence record](../plugins/io.github.niwantha33.zew.ui/tools/setup-licences.txt).
Archive member inventories, embedded dependencies, exact corresponding source,
SDK licence gaps and distribution rights still require review. The inventory
records installed files. External build use retains its existing approval scope
and redistribution remains open. G0 remains open.

Exact-commit Windows CI and inspection of its emitted inventory are required.
Reverting this work removes the evidence collector and its CI invocation.

## P05 lock reconciliation — 2 December 2026

Previous successful main run [46978448442](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/46978448442) at `a4cc574` executed the collector and retained `windows-firmware-evidence` artifact 15658353394; all three earlier collector regressions passed. Archive digest from Actions metadata: `5adfb4b3c3e2f4d99d9ebd16e2f53ad63d0d5a7b62bdd70f506e187868cc1128`. Archive contents have not been independently opened or rehashed.

Add an offline reconciliation of 55 profile package entries and four setup archive records (132 declared external archive notice records). Record exact permitted installed-path/digest matches, absent/ambiguous paths, changed/empty notices, missing notice pins, optional environments not observed, Python distribution-directory version differences and unlocked metadata. Empty zstd licence pin is retained as a review gap, not silently replaced. SDK version-root relocation is explicit; no basename-only or digest-only matching. All results are pending review; no new download, paid dependency or licence approval. Three additional synthetic tests exercise the evidence contract. Exact-head CI, actual archive members and notices, source correspondence, native dependency and non-x86 toolchain closure remain outstanding. Report-only gaps do not waive any release blocker. G0 remains open.

## Current community interpretation

Apply upstream licence conditions to what is actually distributed. Missing evidence is a review item, not proof that an open-source licence prohibits redistribution. This technical record does not impose new terms on recipients. Existing project release checks remain unchanged. [Historical wording and evidence](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/REL06_MANAGED_TOOL_INVENTORY.md).

## Actual Windows artifact inspection — 3 December 2026

Downloaded [run 47059675347](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47059675347) artifact 15699270141, verified archive SHA-256 303ffae1aa1360334067eb4f63d534d9a4d468efb63c3c075a472aad92108d6b and ZIP CRCs. Report commit 1f4b0538e0a6e3b175952a9513a94a1244f73a8e. All three environments observed, 55 package entries, no unlocked distribution metadata observed. All 22 zero-pin entries are board-profile records. Original report: 147 matching notice hashes, 97 absent expected paths. The actual x86_64 toolchain notice directory is gnu/x86_64-zephyr-elf/share/licenses, not x86_64-zephyr-elf/share/licenses. Independent comparison against the observed file list using the explicit gnu/ prefix found 95 exact matches and one empty zstd build/LICENSE among the 96 toolchain pins. Correct the collector's allowed path mapping; no digest-only fallback. One additional absent record remains elsewhere; empty zstd notice and 22 board-package notice-pin gaps remain. These are installed-file hash observations; original archive notice texts and native/transitive licence review remain separate. No release clearance.

## Retrieve actual Python licence files

A focused read-only CI workflow `Pinned Python archive notice evidence` downloads the exact pinned PyPI archives (55 profile entries, deduplicated by filename and SHA-256), verifies size and SHA-256 before inspecting archive members, and retains original notice bytes in base64 with their paths and hashes plus declared distribution metadata. It does not install, execute, extract or add external packages to the Workbench distribution. Run it on changes to the relevant lock or inventory, or manually after merge. Review the report to complete notice pins using the exact original archive evidence, including source-only packages and vendored notices. Missing or ambiguous metadata remains a review item; no notice values fabricated. Local PyPI DNS lookup failed; actual workflow execution and full upstream notice review remain pending.


Actual notice archive evidence: [CI run 47065952109](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47065952109), artifact 15697934446, independently downloaded and SHA-256 checked (`8a5d489e1d9cc7d04b5801efbfd3acffb6502f1c4a80d837b9b0f11966f7b9de`); CRC and all 137 distinct notice-file SHA-256 values recomputed from embedded original bytes. 48 distinct pinned Python archives, 55 profile rows, all 112 prior pins matched; new total 147 profile notice pins (115 base, 22 ESP32-S3, 10 MCUboot). 54/55 profile package entries now have archive notice pins. The pyserial 3.5 wheel has no named notice file observed; the exact [v3.5 upstream LICENSE](https://github.com/pyserial/pyserial/blob/0e7634747568547b8a7f9fd0c48ed74f16af4b23/LICENSE.txt) was read, blob `8920d4ee89b8e7ad5ea54eb91d48e33473c3a9a1`, BSD-3-Clause. This source notice is not a fabricated wheel hash. Reedsolo actual LICENSE confirms the dual choice; markdown-it-py and mdurl actual notice files declare MIT, with separate attribution for markdown-it. esptool source archive includes GPL-2.0 and stub-flasher Apache/MIT notices; keep their separate terms. These external archives remain unbundled; exact native/transitive contents, pyserial wheel correspondence, and actual distribution obligations require separate review. The reproducible collector retains full original notice bytes in its evidence artifact; no legal clearance inferred.

## pyserial 3.5 source notice — wheel exception

Exact upstream source LICENSE.txt read at pyserial/pyserial commit 0e7634747568547b8a7f9fd0c48ed74f16af4b23 (Git blob 8920d4ee89b8e7ad5ea54eb91d48e33473c3a9a1). It declares BSD-3-Clause and is retained verbatim at `notices/python/pyserial-3.5-LICENSE.txt`. The inspected wheel has no separately named notice file; this source notice does not fabricate a wheel-member hash or establish that the wheel is byte-identical to source. Pyserial is an external optional environment dependency, not a Workbench p2/CLI payload. If that wheel is redistributed, verify the archive's own obligations and include this notice.

## Exact debugger inventory — latest Windows CI artifact

Opened `windows-managed-tool-inventory.json` from run 47077028797, artifact 15705084007 (archive SHA-256 verified against GitHub metadata). Observed four GDB executable paths under `gnu/{arm-zephyr-eabi,riscv64-zephyr-elf,x86_64-zephyr-elf,xtensa-espressif_esp32s3_zephyr-elf}/bin/*gdb.exe`. GCC runtime headers show 14.3.0, but that is GCC, **not a verified GDB version**; no `gdb --version` output was retained. OpenOCD is `hosttools/openocd/bin/openocd.exe`, 18,686,073 bytes, SHA-256 `8e0efe3b28fbfc20d0148a1fdb007838a097b19d208fbc3065eea0b2700dd17f`; no version output was retained. No pyOCD executable/package or J-Link executable/package was found in managed installations. The `interface/jlink.cfg` file is only an OpenOCD adapter configuration. West manifest pins SEGGER module `segger` to `50892fdbcf2f570e67baa72b8894a66b16946f72`, but `modules/debug/segger` was not checked out; no RTT source/header was installed.

The prior artifact cannot establish exact GDB/OpenOCD versions or transitive terms. This PR adds a CI probe for actual version commands and optional-tool absence. OpenOCD DLLs observed include libftdi1, libhidapi and libusb-1.0; their exact versions/licences, and GDB's binutils/newlib/libiberty/readline/zlib closure, remain to be read from corresponding packages. Do not infer versions from GCC 14.3.0 or the SDK label. No pyOCD/J-Link/RTT proprietary software is added or bundled.

## Debugger version capture — 12 December 2026

`scripts/debugger_version_evidence.py` previously probed only the Windows
managed layout (`.exe` paths) and retained raw banner lines with no parsed
version and no tests; its CI results were never recorded, and exact-head CI
at `8b3e5e8d1d86` is billing-blocked (jobs never started), so no artifact
exists to read. The probe now also discovers the POSIX managed layout and
records `parsed_version`: the exact version string anchored on each tool's
own banner (GDB, OpenOCD, pyOCD, J-Link Commander). Unparseable output, a
failed version command, or a probe error records `unknown`; a copyright year
or GCC/SDK label is never treated as a debugger version. The root label is
the directory name only, so evidence does not leak a home path.
`tests/tools/test_debugger_version_evidence.py` covers the parser against
recorded banner shapes (samples, not installed versions), POSIX discovery
against fake tools, empty-root `not-observed`, and failed-command `unknown`.

No managed installation exists in the audit environment, so this change
claims no GDB/OpenOCD/pyOCD/J-Link version. The remaining evidence is one
run against a real managed installation — maintainer machine or unblocked
Windows CI — retaining `debugger-version-evidence.json` with the candidate
record. Transitive DLL/library terms (libftdi1, libhidapi, libusb-1.0;
binutils/newlib/libiberty/readline/zlib) remain unreviewed. External tools
remain unbundled; no licence clearance is inferred.


## SDK zstd notice manifest — 12 December 2026

The empty zstd `build/LICENSE` pin is now explained for the pinned Zephyr
SDK 1.0.1: sdk-ng `v1.0.1` pins crosstool-NG
`998ad4de23a1cfab0da6ce77e36d288cc9dd60c6`, whose default zstd selection is
1.5.6, and upstream zstd v1.5.6 contains an empty `build/LICENSE` beside
root `LICENSE` (BSD) and `COPYING` (GPLv2) files whose SHA-256 values match
the SDK lock exactly. Crosstool-NG copies all three paths into
`share/licenses/zstd/`. The empty pin must stay empty in our records; it is
not silently replaced and must not be filled with guessed or copied text.
Full evidence chain: [REL06_PACKAGE_INVENTORY.md](REL06_PACKAGE_INVENTORY.md).
The SDK remains an external host tool, not bundled and not approved for
redistribution by this record.
