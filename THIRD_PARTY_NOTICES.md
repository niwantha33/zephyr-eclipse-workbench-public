# Third-party notices and attribution — source distribution

Scope: the Workbench source distribution. Original Workbench material remains Apache-2.0 (see LICENSE); third-party materials retain their own terms. This record helps recipients retain the correct upstream attribution; it is not a complete resolved dependency SBOM.

## Distribution-specific records

- [Installable feature](features/io.github.niwantha33.zew.feature/THIRD_PARTY_NOTICES.md)
- [Core plug-in](plugins/io.github.niwantha33.zew.core/THIRD_PARTY_NOTICES.md)
- [UI plug-in](plugins/io.github.niwantha33.zew.ui/THIRD_PARTY_NOTICES.md)
- [Standalone CLI](notices/cli/THIRD_PARTY_NOTICES.md)

## Source-only third-party material and historical attribution

The Nordic and RP2040 SVD excerpts listed below were removed from the current tree on 3 December 2026 at the owner's request. Their notices and original provenance remain here for historical copies; the former derived ADC overlay has also been replaced. No vendor SVD/DFP may be committed.

- Nordic Semiconductor ASA: nRF52840 trimmed SVD (BSD-3-Clause), pinned nrfx revision 5822caf07442042310103c391dd91cbcaaaa1beb. Retain embedded complete BSD text, copyright and modification provenance in the source fixture.
- Raspberry Pi Ltd.: RP2040 trimmed SVD (BSD-3-Clause), pinned pico-sdk revision 079c6f39023649b154152db30f1d781e884879bc. Retain the embedded copyright/SPDX declaration and the complete applicable upstream BSD terms. The complete [pinned upstream licence text](tests/fixtures/svd-vendors/LICENSE-RP2040.txt) is retained beside the fixture, from [the exact pico-sdk revision](https://github.com/raspberrypi/pico-sdk/blob/079c6f39023649b154152db30f1d781e884879bc/LICENSE.TXT). P02 retained the same upstream text.
- Historical ADC overlay: Nordic Semiconductor ASA, copyright 2022, Apache-2.0. The [retired Workbench version](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/7fb2dc3bed665e09ce842a37583e8e330914531f/examples/adc_safe_probe/boards/nrf52840dk_nrf52840.overlay) was derived from the [pinned upstream Zephyr sample](https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/samples/drivers/adc/adc_dt/boards/nrf52840dk_nrf52840.overlay). The current single internal-supply configuration is newly authored Workbench material. Preserve historical attribution and applicable notices for older copies.
- See [fixture origins](tests/fixtures/svd-vendors/README.md) and [source audit](docs/LICENSE_AUDIT.md) for historical vendor excerpts with unresolved provenance. Do not distribute uncleared vendor files; independently authored synthetic test fixtures are the preferred replacement. Historical notices must not be stripped or relicensed.

These test fixtures and the ADC example are not part of the audited p2 or CLI product payloads. A source archive requires separate review; it must not be approved merely because a binary package passes the notice check.

## External dependencies

Eclipse Platform, CDT, Equinox, SWT, p2, Trace Compass, Java, Python, west, Zephyr, HALs, SDK, GCC, GDB, OpenOCD and vendor tools retain their exact upstream licences. They are not relicensed by Workbench. See [dependency register](docs/DEPENDENCIES.md), [licensing policy](docs/LICENSING.md) and the [audit](docs/LICENSE_AUDIT.md). The Workbench UI's tools/setup-licences.txt and locks record limited external build-use evidence, not a licence bundle or authority to redistribute those tools. If any future distribution actually includes these components, preserve their applicable licence/NOTICE/attribution texts, source availability and corresponding-source obligations after exact-version review.

Review actual distributed material and resolve concrete attribution or rights gaps before publishing a new package. Existing open-source grants remain unchanged; see the [community compliance checklist](docs/LICENSE_AUDIT.md).

## External Python dependency attribution index — 3 December 2026

External dependencies, not bundled Workbench code. Counts reflect observed exact archive notice-file hashes. Licence labels reflect declarations and selected actual notice evidence; see detailed records.

### Base setup

| Package / version | Licence declaration | Notice pins |
|---|---|---:|
| [attrs 26.1.0](https://pypi.org/project/attrs/26.1.0/) | MIT | 1 |
| [backports-zstd 1.8.0](https://pypi.org/project/backports-zstd/1.8.0/) | PSF-2.0 | 2 |
| [brotli 1.2.1](https://pypi.org/project/brotli/1.2.1/) | MIT | 1 |
| [cmake 3.31.10](https://pypi.org/project/cmake/3.31.10/) | Apache Software License; BSD License | 16 |
| [colorama 0.4.6](https://pypi.org/project/colorama/0.4.6/) | BSD License | 1 |
| [docopt 0.6.2](https://pypi.org/project/docopt/0.6.2/) | MIT | 1 |
| [inflate64 1.0.4](https://pypi.org/project/inflate64/1.0.4/) | GNU Lesser General Public License v2 or later (LGPLv2+) | 1 |
| [jsonschema 4.25.1](https://pypi.org/project/jsonschema/4.25.1/) | MIT | 1 |
| [jsonschema-specifications 2025.9.1](https://pypi.org/project/jsonschema-specifications/2025.9.1/) | MIT | 1 |
| [multivolumefile 0.2.3](https://pypi.org/project/multivolumefile/0.2.3/) | GNU Lesser General Public License v2 or later (LGPLv2+) | 1 |
| [ninja 1.13.2](https://pypi.org/project/ninja/1.13.2/) | Apache-2.0 | 1 |
| [packaging 25.0](https://pypi.org/project/packaging/25.0/) | Apache Software License; BSD License | 5 |
| [pip 26.2](https://pypi.org/project/pip/26.2/) | MIT | 44 |
| [psutil 7.2.2](https://pypi.org/project/psutil/7.2.2/) | BSD-3-Clause | 1 |
| [py7zr 1.1.4](https://pypi.org/project/py7zr/1.1.4/) | LGPL-2.1-or-later | 1 |
| [pybcj 1.0.8](https://pypi.org/project/pybcj/1.0.8/) | LGPL-2.1-or-later | 1 |
| [pycryptodomex 3.24.1](https://pypi.org/project/pycryptodomex/3.24.1/) | BSD License; Public Domain | 2 |
| [pyelftools 0.32](https://pypi.org/project/pyelftools/0.32/) | Public domain | 1 |
| [pykwalify 1.8.0](https://pypi.org/project/pykwalify/1.8.0/) | MIT License | 1 |
| [pyppmd 1.3.1](https://pypi.org/project/pyppmd/1.3.1/) | LGPL-2.1-or-later | 1 |
| [python-dateutil 2.9.0.post0](https://pypi.org/project/python-dateutil/2.9.0.post0/) | BSD License; Apache Software License | 1 |
| [pyyaml 6.0.3](https://pypi.org/project/pyyaml/6.0.3/) | MIT License | 1 |
| [referencing 0.37.0](https://pypi.org/project/referencing/0.37.0/) | MIT | 1 |
| [rpds-py 2026.9.1](https://pypi.org/project/rpds-py/2026.9.1/) | MIT | 1 |
| [ruamel-yaml 0.17.21](https://pypi.org/project/ruamel-yaml/0.17.21/) | MIT License | 1 |
| [setuptools 84.1.0](https://pypi.org/project/setuptools/84.1.0/) | MIT | 19 |
| [six 1.17.0](https://pypi.org/project/six/1.17.0/) | MIT License | 1 |
| [texttable 1.7.2](https://pypi.org/project/texttable/1.7.2/) | MIT License | 1 |
| [typing-extensions 4.16.0](https://pypi.org/project/typing-extensions/4.16.0/) | PSF-2.0 | 1 |
| [tzdata 2026.5](https://pypi.org/project/tzdata/2026.5/) | Apache-2.0 | 2 |
| [west 1.5.0](https://pypi.org/project/west/1.5.0/) | Apache Software License | 1 |
| [wheel 0.46.2](https://pypi.org/project/wheel/0.46.2/) | MIT License | 1 |

### ESP32-S3

| Package / version | Licence declaration | Notice pins |
|---|---|---:|
| [bitstring 5.0.0](https://pypi.org/project/bitstring/5.0.0/) | MIT | 1 |
| [cffi 2.1.1](https://pypi.org/project/cffi/2.1.1/) | MIT-0 | 1 |
| [click 8.5.0](https://pypi.org/project/click/8.5.0/) | BSD-3-Clause | 1 |
| [cryptography 50.0.2](https://pypi.org/project/cryptography/50.0.2/) | Apache-2.0 OR BSD-3-Clause | 3 |
| [intelhex 2.3.0](https://pypi.org/project/intelhex/2.3.0/) | BSD | 2 |
| [markdown-it-py 4.2.0](https://pypi.org/project/markdown-it-py/4.2.0/) | MIT | 2 |
| [mdurl 0.1.2](https://pypi.org/project/mdurl/0.1.2/) | MIT | 1 |
| [pycparser 3.12](https://pypi.org/project/pycparser/3.12/) | BSD-3-Clause | 1 |
| [Pygments 2.21.0](https://pypi.org/project/Pygments/2.21.0/) | BSD-2-Clause | 2 |
| [pyserial 3.5](https://pypi.org/project/pyserial/3.5/) | BSD-3-Clause | 0 |
| [PyYAML 6.0.3](https://pypi.org/project/PyYAML/6.0.3/) | MIT | 1 |
| [reedsolo 1.7.0](https://pypi.org/project/reedsolo/1.7.0/) | Unlicense OR MIT-0 | 1 |
| [rich 15.0.0](https://pypi.org/project/rich/15.0.0/) | MIT | 1 |
| [rich-click 1.9.9](https://pypi.org/project/rich-click/1.9.9/) | MIT (full text in lock) | 1 |
| [tibs 2.0.2](https://pypi.org/project/tibs/2.0.2/) | MIT (full text in lock) | 1 |
| [esptool 5.2.0](https://pypi.org/project/esptool/5.2.0/) | GPL-2.0-or-later | 3 |

### MCUboot

| Package / version | Licence declaration | Notice pins |
|---|---|---:|
| [cbor2 5.9.0](https://pypi.org/project/cbor2/5.9.0/) | MIT | 1 |
| [cffi 2.1.1](https://pypi.org/project/cffi/2.1.1/) | MIT-0 | 1 |
| [click 8.5.0](https://pypi.org/project/click/8.5.0/) | BSD-3-Clause | 1 |
| [cryptography 50.0.2](https://pypi.org/project/cryptography/50.0.2/) | Apache-2.0 OR BSD-3-Clause | 3 |
| [intelhex 2.3.0](https://pypi.org/project/intelhex/2.3.0/) | BSD | 2 |
| [pycparser 3.12](https://pypi.org/project/pycparser/3.12/) | BSD-3-Clause | 1 |
| [PyYAML 6.0.3](https://pypi.org/project/PyYAML/6.0.3/) | MIT | 1 |


Actual notice archive evidence: [CI run 47065952109](https://github.com/niwantha33/zephyr-eclipse-workbench/actions/runs/47065952109), artifact 15697934446, independently downloaded and SHA-256 checked (`8a5d489e1d9cc7d04b5801efbfd3acffb6502f1c4a80d837b9b0f11966f7b9de`); CRC and all 137 distinct notice-file SHA-256 values recomputed from embedded original bytes. 48 distinct pinned Python archives, 55 profile rows, all 112 prior pins matched; new total 147 profile notice pins (115 base, 22 ESP32-S3, 10 MCUboot). 54/55 profile package entries now have archive notice pins. The pyserial 3.5 wheel has no named notice file observed; the exact [v3.5 upstream LICENSE](https://github.com/pyserial/pyserial/blob/0e7634747568547b8a7f9fd0c48ed74f16af4b23/LICENSE.txt) was read, blob `8920d4ee89b8e7ad5ea54eb91d48e33473c3a9a1`, BSD-3-Clause. This source notice is not a fabricated wheel hash. Reedsolo actual LICENSE confirms the dual choice; markdown-it-py and mdurl actual notice files declare MIT, with separate attribution for markdown-it. esptool source archive includes GPL-2.0 and stub-flasher Apache/MIT notices; keep their separate terms. These external archives remain unbundled; exact native/transitive contents, pyserial wheel correspondence, and actual distribution obligations require separate review. The reproducible collector retains full original notice bytes in its evidence artifact; no legal clearance inferred.

### pyserial 3.5 — upstream BSD-3-Clause licence text

The pinned ESP32-S3 Python environment references pyserial 3.5. The exact wheel contained no separately named licence file in the inspected archive. The upstream v3.5 source tag resolves to commit `0e7634747568547b8a7f9fd0c48ed74f16af4b23`; its LICENSE.txt blob is `8920d4ee89b8e7ad5ea54eb91d48e33473c3a9a1`. The full source licence text is retained verbatim at `notices/python/pyserial-3.5-LICENSE.txt`. This is upstream source licence evidence, **not** a claim that the wheel carried this file or that Workbench distributes pyserial. If a pyserial wheel is bundled, verify its own contents and include the required BSD notice in that distribution.
