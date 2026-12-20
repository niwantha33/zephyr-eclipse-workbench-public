<!-- SPDX-License-Identifier: Apache-2.0 -->
# Bounded ADC diagnostic — nRF52840 DK, Zephyr 4.4.0

This is a **standalone diagnostic firmware**, not a patch to an existing application.
No programming is started by merely opening or building this project. Flash it only
after reviewing the board revision, hardware connections and the exact target.

The explicitly supported target is **nrf52840dk/nrf52840**. The Workbench
overlay selects one internal SAADC VDD input using logical channel 3,
12-bit resolution, internal reference, gain 1/6 and a 40 us acquisition.
It does not sample external analog pads, configure a differential pair or
require wiring. The ADC result is a raw count, not a calibrated voltage
measurement. The existing application performs five bounded sampling cycles.

For external ADC work, create and review your own board-specific application
overlay against the installed Zephyr bindings, board schematics and electrical
limits. Do not connect unknown voltages or infer physical pin mappings from
the channel index. The previous multi-input Nordic-derived configuration
has been retired; its attribution remains in the source notice history.

## Workflow

1. Import this folder using File > Import > Zephyr > Existing Zephyr Application.
2. Select **nrf52840dk/nrf52840**, an appropriate Debug build and its source overlay.
3. In Configuration Studio > Hardware, inspect the selected ADC node and channel
   parameters (gain, reference, resolution, acquisition time and pin route).
4. Build. The code requires a real zephyr,user io-channels binding and cannot
   silently guess an ADC channel.
5. When safe and explicitly intended, flash your physical board using its
   supported runner. This **replaces the currently installed firmware**.
6. Inspect the serial console: five bounded sampling cycles are printed,
   with an explicit result/error for each channel.

Command-line reproducibility (inside a prepared Zephyr v4.4.0 workspace):

```sh
west build -b nrf52840dk/nrf52840 -d build .
```

The CI firmware matrix compiles this application on Windows using the managed
Zephyr 4.4.0 toolchain. A successful CI build does **not** establish ADC signal
accuracy, pad voltage safety, connected probe support or a physical test result.

A reported ADC read is a software observation. Electrical validation requires a
known reference voltage, calibrated source, wiring/probe revision, measured
raw count and expected tolerance recorded by the operator. Do not connect
unknown voltages or automatically scan unrelated GPIO pins.
