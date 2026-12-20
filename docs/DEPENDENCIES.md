<!-- SPDX-License-Identifier: Apache-2.0 -->
# Open-source dependency register

Our core workflow uses free, open-source software. Each upstream project
keeps its own licence. We use upstream installers/package managers rather than
bundling every dependency with the IDE.

| Component | Integration | Licence family (check exact version) |
|---|---|---|
| Eclipse Platform, CDT, Equinox, SWT, p2, Trace Compass | External host and optional integrations | EPL and component-specific terms |
| OpenJDK | External Java runtime | GPL with applicable exceptions |
| Maven / Tycho | Build tooling | Apache / EPL and dependencies |
| Zephyr / west | Pinned upstream workspace | Apache-2.0 and module-specific terms |
| Python and packages | Managed external runtime | PSF and individual package terms |
| Zephyr SDK / GCC / GDB / binutils | External toolchain | GPL and runtime exceptions, other included licences |
| CMake / Ninja / OpenOCD / pyOCD | External tools | BSD / Apache / GPL and dependencies |
| Vendor HALs, packs, blobs and selected probe tools | Feature-specific, external | Check exact terms; proprietary items are outside the open-source core |

The Workbench p2 feature, core/UI and CLI are our own distribution; the
installed host and managed tools are separate. When we choose to include an
upstream component in a package, meet its actual licence and source/notice
obligations. Otherwise record its external role without assuming we distribute it.
Licence family names here are orientation, not per-file conclusions.

## Adding or upgrading dependencies

Use p2, West or a pinned package lock first. Record origin, version, applicable
licence and inclusion boundary. Pin any submodule to an immutable revision;
keep its licence and notices. Prefer an upstream release with clear terms.
Review changed obligations and unresolved provenance, not the whole dependency
universe for every change. No mandatory paid or proprietary dependency.
See [licensing](LICENSING.md) and [release checklist](LICENSE_AUDIT.md).

The exact historical register below is kept as technical evidence, with its
original dates and observations. It is not a blanket legal restriction and
does not describe the current live CI status. The
[previous policy and historical first-build table](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/DEPENDENCIES.md)
are retained in Git history.

## REL-06 exact pinned dependency register (2026-11-30)

The four lock records below are bundled **metadata**, not tool or wheel payload. Values are transcribed from the source at audited main; all four packaged lock Git blob hashes were independently recomputed from the downloaded UI JAR and matched the source records. Actual wheel/SDK archives and installed dependency closure were not downloaded in this review. Raw licence labels are not normalized SPDX conclusions. Consult the exact lock entry for full source URL, archive filename, length, SHA-256 and recorded licence-file paths/digests when present. Missing or vague licence metadata is unresolved, not an automatic permissive grant. Existing first-build approval is for upstream external build use only, and does not approve bundling or broader target profiles. Board-specific locks record integrity pins; no new approval. See the REL-06 audit for boundaries and obligations.

| Lock (under UI tools/) | Exact Git blob | Entries |
|---|---|---:|
| [setup-lock.json](../plugins/io.github.niwantha33.zew.ui/tools/setup-lock.json) | `924a808de32e4d465dd35eac9bcaf3673d452bdf` | 32 |
| [esp32s3-python-lock.json](../plugins/io.github.niwantha33.zew.ui/tools/esp32s3-python-lock.json) | `5da24d4362242c68aad5e0db95bcda407728f92d` | 16 |
| [mcuboot-python-lock.json](../plugins/io.github.niwantha33.zew.ui/tools/mcuboot-python-lock.json) | `ad0d65f7043803bb8a9f03ce577cce691328325f` | 7 |
| [sdk-toolchains-windows-1.0.1.json](../plugins/io.github.niwantha33.zew.ui/tools/sdk-toolchains-windows-1.0.1.json) | `de6f1f4e41467e6f33c12877f3e2204f4847e8bf` | 35 |

First-build profile: Python 3.13.7, Zephyr 4.4.0, commit `684c9e8f32e4373a21098559f748f06915f950c9`, SDK 1.0.1, board qemu_x86/atom, toolchain x86_64-zephyr-elf. Individual upstream archive reviews:

| External artifact | SHA-256 | Recorded licence/notice paths | Existing scope |
|---|---|---:|---|
| python-3.13.7-embed-amd64.zip | `f6cca216a359be84797cabb54149ce5e062afb16cc7567eb7fc51cacb2d86b65` | 1 | approved-build-use; not approved; download from upstream |
| MinGit-2.50.1-64-bit.zip | `6f672aebe9e488a246efd6875f9197dbc0d9a40100e218acc3877cba2b206c45` | 33 | approved-build-use; not approved; download from upstream |
| zephyr-sdk-1.0.1_windows-x86_64_minimal.7z | `17a557e7c6cea5e5c589508fe45a3f26aca4fa2c6153fe3e7b03aeb4b93fea4b` | 2 | approved-build-use; not approved; download from upstream |
| toolchain_gnu_windows-x86_64_x86_64-zephyr-elf.7z | `fc1267f928f1bae6a7fdc5733b89ac09dc20fdb05fadcd165913907c94866873` | 96 | approved-build-use; not approved; download from upstream |

The x86_64 compiler archive's zstd `build/LICENSE` entry has the SHA-256 of an empty file because upstream zstd v1.5.6 itself contains an empty `build/LICENSE`; the adjacent root zstd `LICENSE` (BSD) and `COPYING` (GPLv2) hashes match upstream exactly (see [REL06_PACKAGE_INVENTORY.md](REL06_PACKAGE_INVENTORY.md)). Do not fill the empty upstream file. The minimal SDK records only two EDK2 notice files, which remains a closure gap. Neither observation is proof of a complete audit. No upstream archive is approved for redistribution. The MinGit licence paths include GPL/LGPL, runtime exceptions and third-party libraries; see the complete per-path records in setup-lock.json. Audit actual downloaded contents and corresponding source, not just counts.

### Python lock entries — exact versions and declared licence labels

#### First-build Windows x64 (32 entries)

| Package | Version | Declared licence (not independent clearance) | Licence files recorded |
|---|---|---|---:|
| attrs | 26.1.0 | MIT | 1 |
| backports-zstd | 1.8.0 | PSF-2.0 | 2 |
| brotli | 1.2.1 | MIT | 1 |
| cmake | 3.31.10 | Apache Software License; BSD License | 16 |
| colorama | 0.4.6 | BSD License | 1 |
| docopt | 0.6.2 | MIT | 1 |
| inflate64 | 1.0.4 | GNU Lesser General Public License v2 or later (LGPLv2+) | 1 |
| jsonschema | 4.25.1 | MIT | 1 |
| jsonschema-specifications | 2025.9.1 | MIT | 1 |
| multivolumefile | 0.2.3 | GNU Lesser General Public License v2 or later (LGPLv2+) | 1 |
| ninja | 1.13.2 | Apache-2.0 | 1 |
| packaging | 25.0 | Apache Software License; BSD License | 5 |
| pip | 26.2 | MIT | 44 |
| psutil | 7.2.2 | BSD-3-Clause | 1 |
| py7zr | 1.1.4 | LGPL-2.1-or-later | 1 |
| pybcj | 1.0.8 | LGPL-2.1-or-later | 1 |
| pycryptodomex | 3.24.1 | BSD License; Public Domain | 2 |
| pyelftools | 0.32 | Public domain | 1 |
| pykwalify | 1.8.0 | MIT License | 1 |
| pyppmd | 1.3.1 | LGPL-2.1-or-later | 1 |
| python-dateutil | 2.9.0.post0 | BSD License; Apache Software License | 1 |
| pyyaml | 6.0.3 | MIT License | 1 |
| referencing | 0.37.0 | MIT | 1 |
| rpds-py | 2026.9.1 | MIT | 1 |
| ruamel-yaml | 0.17.21 | MIT License | 1 |
| setuptools | 84.1.0 | MIT | 19 |
| six | 1.17.0 | MIT License | 1 |
| texttable | 1.7.2 | MIT License | 1 |
| typing-extensions | 4.16.0 | PSF-2.0 | 1 |
| tzdata | 2026.5 | Apache-2.0 | 2 |
| west | 1.5.0 | Apache Software License | 1 |
| wheel | 0.46.2 | MIT License | 1 |

#### ESP32-S3 Windows Python 3.13 (16 entries)

| Package | Version | Declared licence (not independent clearance) | Licence files recorded |
|---|---|---|---:|
| bitstring | 5.0.0 | MIT | 1 |
| cffi | 2.1.1 | MIT-0 | 1 |
| click | 8.5.0 | BSD-3-Clause | 1 |
| cryptography | 50.0.2 | Apache-2.0 OR BSD-3-Clause | 3 |
| intelhex | 2.3.0 | BSD | 2 |
| markdown-it-py | 4.2.0 | MIT | 2 |
| mdurl | 0.1.2 | MIT | 1 |
| pycparser | 3.12 | BSD-3-Clause | 1 |
| Pygments | 2.21.0 | BSD-2-Clause | 2 |
| pyserial | 3.5 | BSD-3-Clause | 0 |
| PyYAML | 6.0.3 | MIT | 1 |
| reedsolo | 1.7.0 | Unlicense OR MIT-0 | 1 |
| rich | 15.0.0 | MIT | 1 |
| rich-click | 1.9.9 | MIT text in lock; full notice retained there | 1 |
| tibs | 2.0.2 | MIT text in lock; full notice retained there | 1 |
| esptool | 5.2.0 | GPL-2.0-or-later | 3 |

#### MCUboot signing Windows Python 3.13 (7 entries)

| Package | Version | Declared licence (not independent clearance) | Licence files recorded |
|---|---|---|---:|
| cbor2 | 5.9.0 | MIT | 1 |
| cffi | 2.1.1 | MIT-0 | 1 |
| click | 8.5.0 | BSD-3-Clause | 1 |
| cryptography | 50.0.2 | Apache-2.0 OR BSD-3-Clause | 3 |
| intelhex | 2.3.0 | BSD | 2 |
| pycparser | 3.12 | BSD-3-Clause | 1 |
| PyYAML | 6.0.3 | MIT | 1 |

Notes: "Public domain" label (pyelftools), "BSD License", mixed Apache/BSD and "See upstream wheel notices" are unnormalized metadata requiring actual licence-file review, not clearance. LGPL dependencies inflate64, multivolumefile, py7zr, pybcj and pyppmd require applicable notices, source and linking/modification obligations if redistributed. cryptography can include native OpenSSL/Rust/other dependencies and exact alternative-licence notices; CMake wheel includes native CMake and its notices; compiled extensions (rpds-py, brotli, cffi, psutil etc.) need embedded-library closure. esptool GPL-2.0-or-later does not become Apache merely because a Workbench helper invokes it. All board-specific packages are external, not shipped by p2. CI-only PyPI kconfiglib 14.1.0, PyYAML 6.0.3, west 1.5.0, jsonschema 4.25.1 and pytest 8.4.2 are declared in workflows; selected Zephyr checkout's Kconfiglib and edtlib have distinct ISC/BSD-3-Clause provenance (see audit).

### SDK 1.0.1 Windows target archive catalogue

Upstream verification, 3 December 2026: the [v1.0.1 release](https://github.com/zephyrproject-rtos/sdk-ng/releases/tag/v1.0.1) was published 25 March 2026 at 02:04 UTC. Its GitHub asset metadata gives the exact SHA-256 values in our lock for the Windows minimal archive (104,319,274 bytes) and x86_64 toolchain (59,281,601 bytes). This confirms release existence and recorded digest agreement, not independent download or licence-file inspection.

Exact integrity inventory; each target archive has mixed compiler, debugger, runtime and dependencies. No per-target redistribution approval inferred from the lock. Names below use the archive stem `toolchain_gnu_windows-x86_64_<target>.7z` from the pinned [SDK release](https://github.com/zephyrproject-rtos/sdk-ng/releases/tag/v1.0.1).

| Target | Archive bytes | SHA-256 |
|---|---:|---|
| aarch64-zephyr-elf | 59795459 | `17ebc57dc47bf75f8f08b429cc1c72ff5ca5c917bda1d582048cd9b399cb7579` |
| arc-zephyr-elf | 60851650 | `a67f772c157f04c0e120cdd30979bb8e09561eaa53c46a025da2e45b94d992f0` |
| arc64-zephyr-elf | 50604721 | `7e32f4784e10193b710f84db519bb67d2bca29089e7537e3efb2b6561f52eda4` |
| arm-zephyr-eabi | 79217349 | `d08df2e83378dc8d28d0c67ab72d021ca633344b7a2bc053ababf9b8e677aa8d` |
| microblazeel-zephyr-elf | 53114989 | `8e193fdc1249eb137e2882214d49bf8975288b44da96557dc4fe527e1ae5d8bb` |
| mips-zephyr-elf | 54246153 | `b9a749bbce81e78c0b16920419ec48faa8345a6316f41fa37fa2da9e5189d42e` |
| or1k-zephyr-elf | 45560292 | `4f07a5a08eb7980966be35d9d4ae668b7282962d86d74a7e5709d9a06e24cd2a` |
| riscv64-zephyr-elf | 130298572 | `8d816b4452c4e6e08630f7e9837a6cca7d80ec88584e26997f63a4442831003a` |
| rx-zephyr-elf | 55438459 | `1a1b11f306427384a7978f77f8b9786ed9bc0b395462ce17ede1d2b074e6f521` |
| sparc-zephyr-elf | 56452253 | `58c2c7560e023e1f5db30cd413fe37f9baca9e4700c258947610db8d426c6463` |
| x86_64-zephyr-elf | 59281601 | `fc1267f928f1bae6a7fdc5733b89ac09dc20fdb05fadcd165913907c94866873` |
| xtensa-amd_acp_6_0_adsp_zephyr-elf | 49863455 | `cb89f5d502dfca05dc5a2fd72d69aad1562c881697014f90d4b51c6f78671228` |
| xtensa-amd_acp_7_0_adsp_zephyr-elf | 49962203 | `5e948a7ec941f93c410f7d284791d3a29e5de7107b383192f1d62fc2de0e5656` |
| xtensa-amd_acp_7_3_adsp_zephyr-elf | 50229995 | `72269a921fc8025456d648d631293d16e506e2c7227af12032eee5b5dfdf8299` |
| xtensa-dc233c_zephyr-elf | 47309892 | `a8d6e9e3c3f3c83b587e2bc1977351dddf9c16d592edc1cfa422aedf7d8c66b3` |
| xtensa-espressif_esp32s2_zephyr-elf | 47487396 | `23d826be2071232169a37592a3545ca84569e1c4dde210735fa9087f6ff43713` |
| xtensa-espressif_esp32s3_zephyr-elf | 47622966 | `a3af742531382e94a378cb3d5f36c11150f54832037ab399ff765c830d5a5901` |
| xtensa-espressif_esp32_zephyr-elf | 47534756 | `53324eb84525498574689e3e30a99d2d3ca37a34bfd323786312f7133ad4d5ef` |
| xtensa-intel_ace15_mtpm_zephyr-elf | 48563501 | `73fd6cf7017c469802418bdb73d81b04a068d97b909158219f2ac19d636b537c` |
| xtensa-intel_ace30_ptl_zephyr-elf | 48544765 | `d1c653275a2df33913bfcd181eb6b34cfe2844cecb4a4e48c4ed32d86cdc89d5` |
| xtensa-intel_ace40_zephyr-elf | 50190830 | `ed988fcc683cc531e579a4f4df3c838df550030b7805efebed6ff319b4f2f775` |
| xtensa-intel_tgl_adsp_zephyr-elf | 47675048 | `24581560a7b94a256fbe8b40ba10d768db7059a900e10ab8c7dad0ff593a5cba` |
| xtensa-mtk_mt818x_adsp_zephyr-elf | 49915356 | `83e5996c78503e4c2c96881eecb70c4ee2df00890900ff3d50e9dc7d54e7445d` |
| xtensa-mtk_mt8195_adsp_zephyr-elf | 48552413 | `5361d2ae12f08779073bd99f3fc5fc2e93b04800427999962ec44cb828c452b8` |
| xtensa-mtk_mt8196_adsp_zephyr-elf | 49942722 | `9a5dd142629becec9aff0a64d77b15a89e1144e96778172fcbd173a478516d31` |
| xtensa-mtk_mt8365_adsp_zephyr-elf | 48540259 | `1c3642b4b4c3618f107664c77aa1399753a0e9f8892fc63ae6daf326c79640cf` |
| xtensa-nxp_imx8m_adsp_zephyr-elf | 48562280 | `16f2ada6cb46e657cda73ae4828d161ce92e606f23a81f5989541c249c9a815d` |
| xtensa-nxp_imx8ulp_adsp_zephyr-elf | 48587393 | `213a8fb736a114f2ba5d94e488f14d5fc6cd6181d61c650b066c2fb44d8e1e34` |
| xtensa-nxp_imx_adsp_zephyr-elf | 48571185 | `9883c4cdb840bcc9e385239e5ae01e6c3dc829f3e85b314b1f34e31e4e5221ab` |
| xtensa-nxp_rt500_adsp_zephyr-elf | 47648783 | `284475579f33ba871ec680d579d0946d5241b68b2e943157b1f303ebfa92cb15` |
| xtensa-nxp_rt600_adsp_zephyr-elf | 48579811 | `6e62a1e07bf7fbd7f63c21e469c1104fc7364c0bafc0de1bd89336d9265b31f4` |
| xtensa-nxp_rt700_hifi1_zephyr-elf | 47699002 | `50ccb1e6f198e0db01641fd5c9856c26d65363dcbbf05957f852f7441aaf41e8` |
| xtensa-nxp_rt700_hifi4_zephyr-elf | 48538741 | `8cea1acd7f847c9018c3709518970bb05180815ed87f922adcb16a2e6c68d2a5` |
| xtensa-sample_controller32_zephyr-elf | 47259873 | `b0e3bb0c052023f9a5f428e91854d3a79aeb4f8660d21729bb75448ddb0ae608` |
| xtensa-sample_controller_zephyr-elf | 47255295 | `11f643699c57523c80381d01780cacc07bc262ec83378f6fe3a0b375bf058cfc` |

### Current target and build tooling (not bundled)

- releng/workbench.target references immutable Eclipse 4.41 R-4.41-202608281142, CDT 12.6.0 (core 9.3.200.202607131546), SimRel 2026-09/202609091000 ICU4J 78.3.0 and JUnit test dependency; 0.0.0 units resolve via the target snapshot. UI Require-Bundle manifest enumerates 26 external host bundle requirements plus Workbench core (see actual manifest, not a fully resolved p2 SBOM). Target platform includes Linux GTK and Windows x64. Collect actual installed p2 IUs, transitive/native licences, source offers and about.html for both supported hosts before redistribution. No host image in audited package.
- Current parent POM: 0.1.21-SNAPSHOT, Tycho 5.0.4, JavaSE-21; exact resolved Maven/JDK/ECJ graph and licences still required. CI action refs and image digests pinned in workflows; inspect exact version and notices if ever redistributed. Do not infer current versions from historical inventory.
- Zephyr/HAL dependency BOM requires the actual selected checkout's frozen West manifest and per-image link graph; use upstream SPDX tooling where available, not the board catalogue as a licence declaration. Capture actual version/path/hash, file-level licence/notice, linked objects and runtime exceptions and unknowns; record proprietary blobs separately.

**Decision:** existing build-use-only approvals unchanged; no new binary, wheel, SDK, HAL, vendor pack, host IDE or firmware distribution approval. Complete actual resolved SBOM, notices, ownership review and legal review remain REL-06/G0 blockers.

### 3 December licence-label correction

[reedsolo 1.7.0](https://pypi.org/project/reedsolo/1.7.0/) offers Unlicense OR MIT-0; the ESP32-S3 lock and attribution index now reflect that choice. The historical lock blob IDs above refer to the original snapshot; notice counts now reflect the 3 December archive inspection. No package URL, size or SHA-256 changed. See [all profile declarations and notice gaps](../THIRD_PARTY_NOTICES.md#external-python-dependency-attribution-index--3-december-2026).


Actual notice archive evidence: [CI run 47065952109](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47065952109), artifact 15697934446, independently downloaded and SHA-256 checked (`8a5d489e1d9cc7d04b5801efbfd3acffb6502f1c4a80d837b9b0f11966f7b9de`); CRC and all 137 distinct notice-file SHA-256 values recomputed from embedded original bytes. 48 distinct pinned Python archives, 55 profile rows, all 112 prior pins matched; new total 147 profile notice pins (115 base, 22 ESP32-S3, 10 MCUboot). 54/55 profile package entries now have archive notice pins. The pyserial 3.5 wheel has no named notice file observed; the exact [v3.5 upstream LICENSE](https://github.com/pyserial/pyserial/blob/0e7634747568547b8a7f9fd0c48ed74f16af4b23/LICENSE.txt) was read, blob `8920d4ee89b8e7ad5ea54eb91d48e33473c3a9a1`, BSD-3-Clause. This source notice is not a fabricated wheel hash. Reedsolo actual LICENSE confirms the dual choice; markdown-it-py and mdurl actual notice files declare MIT, with separate attribution for markdown-it. esptool source archive includes GPL-2.0 and stub-flasher Apache/MIT notices; keep their separate terms. These external archives remain unbundled; exact native/transitive contents, pyserial wheel correspondence, and actual distribution obligations require separate review. The reproducible collector retains full original notice bytes in its evidence artifact; no legal clearance inferred.

### Proprietary-tool boundary — 3 December 2026

Do not bundle or automatically provision proprietary probe tooling. Optional J-Link use is an explicit independent installation; the managed Windows binding rejects a selected pair within the managed setup. OpenOCD and pyOCD remain supported external open-source tools. No change to upstream Zephyr/SDK licences, optional RTT API integration or actual firmware licensing obligations. Expanded p2 payload guards reject common installer/container formats. External user-installed tools remain subject to their own terms.
