<!-- SPDX-License-Identifier: Apache-2.0 -->
# REL-06 — Observed release-package inventory

**Purpose:** identify what we actually distribute so we can fulfil the relevant licence conditions. This dated inventory is not the current release decision.
See [community licensing policy](LICENSING.md) and [release checklist](LICENSE_AUDIT.md).
## Evidence identity (30 November 2026)

Audited **development candidate**, not a published stable release. Exact PR #353 head `1e8ea79b4549c23067552c7b42fbdef110836b1d`, successful [build run 46497937933](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/46497937933), merged main `5a650fcdd593ba49c2f52e881153de57cc79cd6f`. GitHub compare reported zero changed files between this PR head and main. Both downloaded CI ZIP SHA-256 values matched the API artifact digest. This is actual archive inspection, not inference from build.properties. Published older GitHub release assets, updates branch channel files, user-installed hosts and arbitrary firmware were **not** downloaded/audited in this snapshot.

| Artifact | ID | ZIP bytes | Verified SHA-256 |
|---|---:|---:|---|
| zephyr-eclipse-workbench-development-site | 15416210935 | 2780324 | `ebac5c6a6c8b766a99905430b5f63ce0b6093122ae13a8798c0722ab4732acb2` |
| zew-evidence-cli-prototype | 15415840581 | 103164 | `0871df7437167d51cf5b728fc33f4b3e18fd7d79e688163455cb96bec299487f` |

### Exact p2 outer files (all eight, version 0.1.21.20261130194302)

| Entry | Bytes | SHA-256 |
|---|---:|---|
| artifacts.jar | 1136 | `ac902668c53a3bf19c5e564717400f1eaaa7b85202f2d227273962887533d289` |
| artifacts.xml.xz | 1048 | `f29817baf1683e7c22aa41f5d5d2bc4c0f19c90da6c022eb1628eca7d411c9e3` |
| content.jar | 3614 | `2756fbe8b424911ba73f2a4015212ec503a084d1443be66391e9514e7e436480` |
| content.xml.xz | 3240 | `17156bbc401c9cf62c21bb2b58cff1bbe3c693be647aa21fc25a856474848970` |
| p2.index | 172 | `2bccd4da3c99ede71c0e545b6d5f1de27d403a6102e5721ec3b7a3e705511238` |
| features/io.github.niwantha33.zew.feature_0.1.21.20261130194302.jar | 4682 | `66fb6af00b6640dfd3f7570365f1cfb80d991a2d373338a2409f397856f9a6af` |
| plugins/io.github.niwantha33.zew.core_0.1.21.20261130194302.jar | 670308 | `66eaa848daf152b4688f002f8add0cabea196a52eeaa9923ec88395d4f0639db` |
| plugins/io.github.niwantha33.zew.ui_0.1.21.20261130194302.jar | 2208774 | `9767239e30f28fa9ce6281054b103d669d9e2096932f35da01bece9590ddd083` |

Nested inspection (directory entries excluded):

| Container | Files | Contents / provenance / disposition |
|---|---:|---|
| artifacts.jar / content.jar | 1 each | artifacts.xml / content.xml; generated Tycho metadata |
| feature JAR | 3 | META-INF/MANIFEST.MF, LICENSE, feature.xml; Workbench feature, requires CDT DSF/GDB/UI, includes only Workbench core/UI |
| core JAR | 276 | 263 compiled Java classes under io/github/niwantha33/zew/, 7 Quick Help files, 2 SVD JSON catalogs, LICENSE, manifest, Maven pom.xml/pom.properties. Declared Apache-2.0, review embedded source/data authorship. |
| UI JAR | 611 | 457 compiled Java classes under io/github/niwantha33/zew/, 86 Python source files (all have Apache-2.0 SPDX headers in first 15 lines), **50 .pyc files**, 5 HTML, 2 PNG, 4 lock JSON, tools/setup-licences.txt, tools/rtos_analysis/Zephyr_RTOS_Timeline.xml, plugin.xml, LICENSE, manifest and Maven pom.xml/pom.properties. Declared Apache-2.0; exact asset rights and compiled cache provenance not fully cleared. |

No foreign Java class namespace, third-party JAR, native EXE/DLL/SO, wheel, SVD XML, device pack, SDK, firmware image, HAL/blob, font or separate browser engine was found in the inspected p2 archive. This is an inventory observation, not proof that Workbench-namespaced code or original-looking resources have no third-party derivation. The three feature/core/UI LICENSE texts and CLI LICENSE had identical SHA-256 `074e6e32c86a4c0ef8b3ed25b721ca23aca83df277cd88106ef7177c354615ff`. No separate NOTICE file was found in them; root NOTICE lookup returned not found. Apache §4(d) is conditional on existing applicable notices; absence is not by itself a licence violation, but provenance/notice closure must be reviewed.

### Embedded data and UI resources

- Core: `svd-download-catalog.json`, `svd-part-mappings.json`; pointers/identity data, not vendor SVD payloads. `quick-help/v1/index.txt` and `gpio_pin_toggle_dt.help`, `k_msgq_put.help`, `k_mutex_lock.help`, `k_sem_take.help`, `k_thread_create.help`, `k_timer_start.help` under that directory. [Quick Help provenance](QUICK_HELP.md) identifies original summaries/examples and versioned upstream Zephyr references; verify actual examples and attribution before relicensing.
- UI: `configuration-studio/index.html`, `developer-dashboard/index.html`, `getting-started/index.html`, `hardware-studio/index.html`, `hardware-studio/package.html`, `icons/debug.png`, `icons/flash.png`, `tools/rtos_analysis/Zephyr_RTOS_Timeline.xml`. Original declaration alone does not prove icon/diagram/XML ownership. The package HTML explicitly cites TI SLASEX6C §6.1 fig. 6-2 and SLAU873E §1.4 as sources for factual pin/part information; confirm transcription provenance, avoid vendor artwork/database copying and implied endorsement. Audit images, inline SVG/CSS and template snippets before approval.
- UI Python source groups: `scripts/` observation/Studio/YAML/DTS/memory scripts and `scripts/zew_evidence/` shared collector/Studio modules; `tools/` setup, inventory, board/dependency/environment/archive/project versions and flash helpers; `tools/rtos_analysis/` trace capture/parser/analysis and serial helpers. See exact source/asset map in build.properties, scripts/sync_studio_resources.py and scripts/verify_site.py. `tools/setup-lock.json`, `tools/esp32s3-python-lock.json`, `tools/mcuboot-python-lock.json`, `tools/sdk-toolchains-windows-1.0.1.json` are data records, not installed packages.
- **Packaging defect REL06-P01:** 50 `__pycache__/*.cpython-312.pyc` members (10 under scripts including shared evidence, 40 under tools including RTOS analysis). They were not an intended source-only payload; remove/exclude in a separate reviewed PR, add negative packaged-cache test, rebuild and inspect. No inference of malicious content. Do not count a green package check as licence clearance.
- **REL06-P02:** Complete per-file ownership and third-party notice review, including icons and generated/template text; no blanket permission to relicense. Do not copy upstream licence texts without verifying the exact source and rights.

### Separate CLI artifact

`SHA256SUMS` (80 bytes, SHA-256 `c6b59956335e6b2935e6b5b460f0460b6b2bac533a6934ca58742072fee53b4d`) and `zew-0.1.1.pyz` (392956 bytes, SHA-256 `d3a85b1a43697944924dfc9ac2c0b0cd6e48e170164db057c75b9da5f30fd6b0`). Zipapp contains 44 files: LICENSE, __main__.py, CLI_REFERENCE.md, CONFIGURATION_STUDIO_CLI.md, CONFIGURATION_STUDIO_ROADMAP.md, schemas/evidence-graph-0.1.0.json and 38 zew_evidence/*.py modules. No installed Python interpreter, wheels, Eclipse, SDK, SVD or vendor binary payload. `scripts/package_cli.py` packages stdlib-based original code and documents; runtime/optional semantic adapters can use separately installed upstream code. No separate NOTICE in zipapp.

## Reproduce complete entry-level inventory

Download **these exact** two CI artifacts by ID from the run while retained. Record the digest, source commit, reviewer, and output; do not substitute another build. The following offline read-only audit snippet enumerates every actual non-directory member, including classes, scripts and binary assets, with sizes and hashes, without extracting/executing files. Run only against trusted already size/digest-verified CI artifacts; do not use this as an unbounded arbitrary archive parser. Expected 946 rows excluding header for the two observed artifacts. This is the reproducible detailed inventory, not a component licence verdict.

```python
import csv, hashlib, io, sys, zipfile
from pathlib import Path

writer = csv.writer(sys.stdout, lineterminator="\n")
writer.writerow(["container", "entry", "bytes", "sha256"])
def row(container, name, data):
    writer.writerow([container, name, len(data), hashlib.sha256(data).hexdigest()])
for name in sys.argv[1:]:
    path = Path(name)
    with zipfile.ZipFile(path) as outer:
        for entry in sorted(outer.namelist()):
            if entry.endswith("/"):
                continue
            data = outer.read(entry)
            row(path.name, entry, data)
            if entry.endswith((".jar", ".pyz")):
                with zipfile.ZipFile(io.BytesIO(data)) as inner:
                    for member in sorted(inner.namelist()):
                        if not member.endswith("/"):
                            row(entry, member, inner.read(member))
```

A separate owner-handoff CSV of the 946 entries (including artifact ID, container, entry, length, SHA-256 and role) was generated directly from the downloaded archives: REL06_exact_archive_inventory.csv, 201236 bytes, SHA-256 `1a4473609a8363e813b634ff965d459015dbd5e74d4d908c57153edae27e4250`. It is supplementary evidence, not part of the product or a legal determination. The reproduction snippet above is included so that the underlying inventory remains reproducible without that CSV.

The archived candidate itself is hash-identified above, so inventory is reproducible independently of a later changed source tree. A file list is not an SPDX SBOM or legal approval. Retain an owner-reviewed immutable copy of the artifact and full inventory before GitHub retention expiry. Repeat for every candidate/host bundle, and inspect historical public release assets before claiming release-wide coverage.

## Current community interpretation

Apply upstream licence conditions to what is actually distributed. Missing evidence is a review item, not proof that an open-source licence prohibits redistribution. This technical record does not impose new terms on recipients. Existing project release checks remain unchanged. [Historical wording and evidence](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/REL06_PACKAGE_INVENTORY.md).

## Actual package reinspection — 3 December 2026

Source run [47059675347](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47059675347), main 1f4b0538e0a6e3b175952a9513a94a1244f73a8e (after P01–P07 and community documentation merge). Downloaded and opened the original Actions artifact ZIPs; independently recomputed SHA-256 matching API metadata and verified CRCs of outer and nested archives. The earlier November inventory is retained as history, not current package evidence.

| Artifact | ID | SHA-256 | Result |
|---|---:|---|---|
| p2 site | 15697517106 | 9734acfdcee473a6703be5ae4178b769aec62a300a837156b473fe1e6ef88514 | Eight outer files, all five JARs opened and CRC checked |
| CLI | 15696501820 | f568eb392f69250d7f91869a72f4a4c013d1385c40a14d81429134791d172bb4 | 45 zipapp members, opened and CRC checked |

| Package | Non-directory members | Python cache entries | LICENSE / THIRD_PARTY_NOTICES.md |
|---|---:|---:|---|
| Feature | 4 | 0 | Both present |
| Core | 277 | 0 | Both present |
| UI | 565 | 0 | Both present |
| CLI | 45 | 0 | Both present |

No EXE, DLL, SO, SVD, pack, nested JAR, wheel, BIN or PDSC suffix member was observed in those product archives. All three JAR licence bytes match the historical Apache licence SHA-256. No separate NOTICE member was observed. P01 cache defect is fixed in this actual candidate. P03 attribution is present; completeness depends on actual source rights and applicable upstream notices. Apache-2.0 §4(d) applies when an upstream distributed work includes NOTICE, and allows readable relevant attribution in a NOTICE file, supplied source/docs or customary display; not every Apache-licensed work is required to create a new NOTICE. Our scoped THIRD_PARTY_NOTICES.md files are the current attribution mechanism. Review actual upstream NOTICE content and carry forward applicable attribution, in addition to §4(a) licence, §4(b) modifications and §4(c) relevant source notices. No inference of clearance from absence or presence of a filename. See https://www.apache.org/licenses/LICENSE-2.0. The initial TI PDF URLs were inaccessible, but the alternate official SLASEX6C datasheet (https://www.ti.com/lit/ds/symlink/mspm0g3507.pdf#page=7) rendered page 7; all 64 primary pin identifiers match the source table. SLAU873E section 1.4 extracted text from https://www.ti.com/lit/ug/slau873e/slau873e.pdf?ts=1795263349700#page=2 confirms MSPM0G3507SPMR (guide screenshot unavailable). This confirms the cited factual mapping, not UI authorship or electrical qualification. Exact new PR artifacts remain to be inspected.

A separate scoped NOTICE file is now proposed for source, feature, core/UI and CLI, in addition to the existing THIRD_PARTY_NOTICES.md. It does not relicense external components or substitute for any actual upstream notices. New package verification requires exact NOTICE bytes; new archive reinspection remains pending.

## SDK zstd empty notice — exact observation

The inspected Windows SDK installation inventory contains four target-specific copies of the same zero-byte file:

- `gnu/arm-zephyr-eabi/share/licenses/zstd/build/LICENSE`
- `gnu/riscv64-zephyr-elf/share/licenses/zstd/build/LICENSE`
- `gnu/x86_64-zephyr-elf/share/licenses/zstd/build/LICENSE`
- `gnu/xtensa-espressif_esp32s3_zephyr-elf/share/licenses/zstd/build/LICENSE`

Each has size 0 and SHA-256 `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855`. These are four copies of one empty path, not four independent licence texts. The path is specifically the zstd **build** subdirectory, not the zstd package's top-level licence.

### SDK manifest evidence — 12 December 2026

The Workbench pins Zephyr SDK 1.0.1 in `setup-lock.json` and
`sdk-toolchains-windows-1.0.1.json`. The upstream
[Zephyr SDK 1.0.1 release](https://github.com/zephyrproject-rtos/sdk-ng/releases/tag/v1.0.1)
is at sdk-ng commit
[`cb61ae18a0de934660d42c75f2d2e862ec96bd2c`](https://github.com/zephyrproject-rtos/sdk-ng/commit/cb61ae18a0de934660d42c75f2d2e862ec96bd2c),
which pins its crosstool-NG submodule to
[`998ad4de23a1cfab0da6ce77e36d288cc9dd60c6`](https://github.com/zephyrproject-rtos/crosstool-ng/commit/998ad4de23a1cfab0da6ce77e36d288cc9dd60c6).
That crosstool-NG tree offers zstd 1.5.2, 1.5.5 and 1.5.6; its bootstrap
sorts package versions descending, the sdk-ng target configs contain no
`CT_ZSTD_VERSION` override, and the sdk-ng CI build resolves the merged
config through `ct-ng defconfig`. The selected zstd version is therefore
1.5.6, whose source archive SHA-256 in crosstool-NG
`packages/zstd/1.5.6/chksum` is
`8c29e06cf42aacc1eafc4077ae2ec6c6fcb96a626157e0593d5e82a34fd403c1`.
No installed crosstool `.config` was retained, so this version conclusion
rests on the pinned manifest/default-selection chain plus the notice hashes
below, not on a retained build log.

Crosstool-NG's `CT_InstallCopyingInformation` copies every `COPYING*`,
`LICENSE*` and `COPYRIGHT*` file under the extracted sources into
`share/licenses`, preserving the relative path. In upstream zstd v1.5.6
(commit
[`794ea1b0afca0f020f4e57b6732332231fb23c70`](https://github.com/meta/zstd/commit/794ea1b0afca0f020f4e57b6732332231fb23c70)),
`build/LICENSE` is itself an empty file (Git blob
`e69de29bb2d1d6434b8b29ae775ad8c2e48c5391`), while the root notices are
present and match the SDK lock exactly:

| zstd v1.5.6 file | Terms | SHA-256 |
|---|---|---|
| `LICENSE` | BSD licence for Zstandard | `7055266497633c9025b777c78eb7235af13922117480ed5c674677adc381c9d8` |
| `COPYING` | GPLv2 | `f9c375a1be4a41f7b70301dd83c91cb89e41567478859b77eef375a52d782505` |
| `build/LICENSE` | empty upstream file | `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855` |

Upstream describes zstd as dual BSD OR GPLv2 licensed. The empty
`build/LICENSE` is therefore an upstream source placeholder faithfully
copied by the SDK licence collector, not a notice deleted by Workbench
tooling and not a missing root licence. Do not fill it with copied text:
that would misrepresent the upstream archive. The empty file alone is not
compliance evidence; the adjacent root `LICENSE` and `COPYING` are the
notices to preserve.

The Workbench does not bundle the SDK or these notice copies:
`setup-lock.json` is metadata, records the SDK archives as
`approved-build-use` with redistribution `not approved; download from
upstream`, and a repository search found no `share/licenses/zstd` path or
SDK archive filename in the tree. This closes the zstd question for the
pinned SDK 1.0.1 external-host-tool use. It does not approve SDK
redistribution, other SDK versions/hosts/targets, or the exact release
candidate; those still require their own archive inspection and review.
