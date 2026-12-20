# Historical vendor SVD attribution

**Current policy (3 December 2026): no vendor SVD/DFP files in the repository.** Both previously licensed subsets have been removed at the owner's request. The original attribution and full RP2040 BSD notice below are retained for historical copies. Tests now generate fictional XML in memory or temporary directories; genuine vendor file acceptance and physical hardware qualification remain separate. Do not use synthetic data on hardware.

## Earlier evidence (historical only)

These are **subsets of real upstream vendor XML**, not generated register data.
Only selected complete `<peripheral>` elements were retained; the original XML
device header, original copyright and license text remain intact.
The fixtures are used **only in offline parser tests**, never to authorize
physical register access or to replace the complete vendor SVD.

| Fixture | Official upstream source | Git blob | License retained | Included original peripherals |
|---|---|---|---|---|
| `nrf52840_trimmed.svd` | [Nordic nrfx MDK nRF52840 SVD](https://github.com/nordicsemi/nrfx/blob/5822caf07442042310103c391dd91cbcaaaa1beb/bsp/stable/mdk/nrf52/nrf52840/nrf52840.svd) | `739949b39ab286ece4cd6c54919d70238dc1a957` | BSD-3-Clause `<licenseText>` | APPROTECT, SWI0, SWI1 (derivedFrom) |
| `rp2040_trimmed.svd` | [Raspberry Pi pico-sdk RP2040 SVD](https://github.com/raspberrypi/pico-sdk/blob/079c6f39023649b154152db30f1d781e884879bc/src/rp2040/hardware_regs/RP2040.svd) | `4c4e249ca06f6c5750c7bf5d3dd40eeb7ecab24e` | BSD-3-Clause header and licenseText | PLL_SYS, PLL_USB (derivedFrom), SYSINFO, TBMAN |

**Not yet included:** a reviewable official STM32F103 DFP/PDSC excerpt and
Microchip SAMD21 DFP SVD excerpt. Existing tests exercise **synthetic** exact
PDSC-to-family SVD mappings, not genuine pack acceptance for those two vendors.
Do not label them as real-vendor fixture passes until official distributable
source files have been extracted, licensed and committed with traceable blob
or pack hashes.

Hardware-in-loop acceptance is pending for **all** vendors.

## REL06-P02 source provenance review — 1 December 2026

The two retained fixtures are unchanged Git blobs: Nordic `8f1b3f70d4e90839dc483891bac0b22f6912635d`, Raspberry Pi `e600bf94d08f2c79800e1545e01bb67f3254b2ed`. Compared with the pinned upstream files above, all seven selected peripheral elements and both embedded licenceText elements matched after normalizing CRLF and trimming outer whitespace. This is a source excerpt comparison, not physical-register or complete pack qualification. The RP2040 fixture's embedded text is a copyright/SPDX declaration; the full [upstream BSD licence text](LICENSE-RP2040.txt) is retained here from the same [pico-sdk revision](https://github.com/raspberrypi/pico-sdk/blob/079c6f39023649b154152db30f1d781e884879bc/LICENSE.TXT). Preserve the separate Raspberry Pi 2021 SVD copyright as well. The Nordic fixture retains its complete BSD terms in the XML.

The separate, less well-provenanced `tests/fixtures/vendor-svd/` copies have been removed from the current tree. The core regression generates independently authored fictional registers in temporary directories instead (real device identifiers are used only to exercise matching). Do not use these temporary maps for physical access. No other device pack may be committed without reviewed provenance and explicit policy update; `scripts/source_provenance.py --check-device-data` checks the exact allowed fixture and notice blobs. This does not withdraw historical grants or rewrite Git history. See [source provenance review](../../../docs/REL06_SOURCE_PROVENANCE.md).
