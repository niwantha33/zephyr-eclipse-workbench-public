# REL06-P07 — Vendor data and external debug-tool boundary

**Purpose:** keep vendor-specific dependencies and optional proprietary tools separate from our free open-source IDE.
See [community licensing policy](LICENSING.md) and [release checklist](LICENSE_AUDIT.md).
**Technical package boundary and outstanding vendor-specific questions.**

Baseline `7056a8779932d90279f5d9091bf27ea82ab3d281`: tracked-tree extension search observed only the two previously reviewed Nordic and Raspberry Pi SVD fixtures; no tracked vendor executable/archive or firmware binary by the queried suffixes. This is not a magic/content/provenance audit. Keep both BSD notices. The catalogue contains eight pinned Espressif device XMLs and one unpinned TI DFP entry. The exact Espressif upstream root [LICENSE](https://github.com/espressif/svd/blob/be20aa12560889d6125d144cdb48cf615ac17628/LICENSE) was checked via GitHub, blob `fb8dfb87d8c21ddf8e884cb48340b2dc8d8541fe` (Apache-2.0). Individual device file headers and rights remain unreviewed. Existing explicit opt-in upstream retrieval is not redistribution approval; TI pack stays disabled even if a hash is added without a policy revision.

| Component | Existing boundary / remaining work |
|---|---|
| Standard, TI and Espressif OpenOCD | External executable and matching scripts only; exact build/source/notices unreviewed; no binary redistribution |
| GNU GDB | External SDK tool; exact version, corresponding source and notices pending |
| pyOCD | External managed or explicitly selected tool; pack and dependency terms separately pending |
| J-Link | Optional user-selected vendor executable; proprietary, not a mandatory dependency or approved distribution; no new exception |
| SEGGER RTT firmware backend | Existing experimental opt-in source integration, external RTT header/library; exact upstream dependency terms and linked firmware review pending; no default enablement or redistribution |
| Vendor HALs and blobs | P06 per-profile evidence required; no blanket rights |
| SVD/DFP local imports | User-supplied external data, subject to actual terms; no new automatic pack downloads |

New package verification examines actual p2 plug-in/feature/metadata members and loose files. It rejects named device data, native and nested archive payloads, selected binary signatures and unknown loose files; verifies the bundled catalogue is the exact reviewed source and preserves the TI no-download constraint. This is a narrow preventive boundary, not a general malware, licence or obfuscation detector. No changes to runtime selection or optional features; no new external downloads, no vendor binaries or terms copied. Three synthetic regression tests proposed. Exact-head package/Windows CI, individual device files, actual external tool/source/notice evidence, proprietary-option owner decision and full human review remain open. Existing historical releases are P08. No changes to existing gates or publication hold.

## Current community interpretation

Apply upstream licence conditions to what is actually distributed. Missing evidence is a review item, not proof that an open-source licence prohibits redistribution. This technical record does not impose new terms on recipients. Existing project release checks remain unchanged. [Historical wording and evidence](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/REL06_VENDOR_BOUNDARY.md).

## Upstream evidence checked — 3 December 2026

All eight device XML headers were read at [espressif/svd commit be20aa12560889d6125d144cdb48cf615ac17628](https://github.com/espressif/svd/tree/be20aa12560889d6125d144cdb48cf615ac17628). Each contains a complete licenseText declaring Apache-2.0 and copyright 2024 Espressif Systems (Shanghai) PTE LTD. The root LICENSE blob fb8dfb87d8c21ddf8e884cb48340b2dc8d8541fe belongs to **espressif/svd**, not ESP-IDF. The exact per-file blob IDs are in [vendor-download-review.json](vendor-download-review.json). This verifies the individual header declarations, not the entire XML contents or independently rehashed download. Existing opt-in upstream fetch only; no vendor XML in our p2 distribution.

| Tool | Upstream evidence | Distribution boundary |
|---|---|---|
| GDB | [GNU GDB GPL v3 terms](https://sourceware.org/gdb/current/onlinedocs/gdb.html/Copying.html) | External SDK tool; exact variant/corresponding source and component notices remain separate |
| OpenOCD | [Upstream COPYING: GPL-2.0-or-later](https://github.com/openocd-org/openocd/blob/master/COPYING) | External standard or vendor build; exact TI/Espressif variants and dependencies not inspected |
| pyOCD | [Upstream Apache-2.0 declaration](https://github.com/pyocd/pyOCD) | External user-selected or managed installation; actual version, pack and transitive terms not verified |
| J-Link | [SEGGER GDB Server distribution](https://kb.segger.com/J-Link_GDB_Server) | Optional proprietary vendor download; no bundling, no mandatory licence, actual vendor terms apply |
| SEGGER RTT | [Zephyr-pinned module](https://github.com/zephyrproject-rtos/segger/tree/50892fdbcf2f570e67baa72b8894a66b16946f72) | Header/source grant source and binary redistribution, with source notice retention; separate from J-Link licence |

The Zephyr west.yml pins SEGGER commit 50892fdbcf2f570e67baa72b8894a66b16946f72. Read first 65 lines of SEGGER/SEGGER_RTT.c (blob 633e5fb378f20341c5673e6dbdef06aefb3833ae) and SEGGER/SEGGER_RTT.h (blob a8264cd36e18361587cbf5c8a81e5ac57e6a704f). Both carry SEGGER 1995–2024 copyright and redistribution terms. Keep actual terms, not an invented SPDX mapping; other module files and linked dependencies remain unreviewed. No claim that all SystemView/SEGGER software has these terms. The existing opt-in Workbench integration is not a redistribution of those module files. The actual 3 December p2 and CLI archive inspection found no queried vendor payload extensions; see [package evidence](REL06_PACKAGE_INVENTORY.md). No change to optional runtime behaviour or publication controls.

## 3 December — owner-directed proprietary-tool boundary

The complete recursive main tree at `cc0ae5167da0718620ed6e7d95cf12fe601bbeaf` contains 1,032 blobs, zero matching the inspected installer/native/archive/device-data suffixes. No proprietary tool binaries were found by that path check; this is not exhaustive content or installed-workspace verification. J-Link remains an optional external integration, not a dependency of the free core. Managed Windows debug binding now rejects J-Link executables located inside the managed setup, including canonical paths resolved through symlinks, and requires an explicit separately installed pair. Existing unmanaged/user-operated West workflows and upstream RTT APIs remain separate. The package check now rejects additional installer/driver/archive extensions, common container signatures and J-Link executable names without extensions. Existing package verification and gates remain. This is not a scanner for arbitrary disguised code or a guarantee of third-party licensing. Regression execution and exact-head native CI pending.

## Managed downloader origin restriction — 3 December 2026

After #384 merged, checked all four managed package/SDK lock files and setup, board tools and board dependency download paths. The Python package records point to PyPI file archives; SDK download paths point to the pinned official Zephyr SDK 1.0.1 release. No automatic J-Link downloader found in the inspected paths. The generic managed Python fetch previously accepted any github.com repository. It now permits only the exact pinned official SDK release path with matching archive name, or matching Python package archive names from files.pythonhosted.org. Applies before cached or offline reuse, without replacing SHA-256/size checks. Existing SDK CDN and CI fallback remain unchanged. This guards initial archive origin, not licence clearance or the contents of an external installed dependency. Native Java bootstrap and West module acquisition are distinct paths; no claim of an exhaustive network audit.
