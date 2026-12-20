# Third-party notices — standalone Workbench CLI

Original Workbench material is Apache-2.0; see LICENSE. This Python zipapp packages the Workbench entry point, evidence modules, schema and documentation, not a Python interpreter, vendor SDK, SVD pack or installed third-party wheel.

The CLI uses the separately installed Python standard library and optional selected Zephyr/West/CMake/Ninja/Kconfig/devicetree tools for semantic observation. These retain their own terms. In particular, the selected Zephyr checkout's kconfiglib and edtlib have separate file-specific ISC and BSD-3-Clause notices respectively:

- https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/scripts/kconfig/kconfiglib.py
- https://github.com/zephyrproject-rtos/zephyr/blob/684c9e8f32e4373a21098559f748f06915f950c9/scripts/dts/python-devicetree/src/devicetree/edtlib.py

Optional installed PyYAML and other external packages retain their actual upstream licences. No external dependency redistribution or complete transitive SBOM is approved by this notice. If future zipapps include upstream components, review their exact bytes, terms, licence/NOTICE and source-availability obligations before distribution. Original source/asset rights and release approval remain subject to independent review.
