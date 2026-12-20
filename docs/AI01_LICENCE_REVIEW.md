<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI-01 — Zephyr Embedded AI Studio: community open-source compliance design review

Date: 2026-12-05. Status: upstream/project-level screening; exact artifact qualification pending. This is an engineering review, not legal advice or release approval. No third-party software, models, packs or binaries are added by this document. Existing REL-06 policy, G0, publication hold and engineering gates remain unchanged. See [REL-06](LICENSE_AUDIT.md).

## Objective and boundary

Develop Zephyr Embedded AI Studio exclusively in the community repository as an optional, native Workbench feature. Keep Workbench's owned code Apache-2.0, freely reusable including in commercial contexts, and capable of CPU inference without proprietary tools, paid accounts or cloud services. Design and implement our own independent AI development workflow using qualified open-source dependencies. The optional AI module should use the matching Zephyr workspace and SDK, not replace or modify another installed version. Separate Workbench payload, external source acquisition, host Python tools, target firmware, example assets and optional vendor tools. Downloading separately does not waive licence conditions or permit unauthorized redistribution.

## Candidate register

Project-level licences below are screening results, not approvals of arbitrary tags, archives or wheels. Source references are upstream moving branches or project pages; capture exact commits and licence files when selecting versions. All candidates remain unqualified at artifact level.

| Component | Expected upstream licence | Proposed disposition | Evidence |
|---|---|---|---|
| Zephyr | Apache-2.0 | Existing external workspace; inspect actual module pins | https://github.com/zephyrproject-rtos/zephyr |
| ExecuTorch portable runtime and Cortex-M backend | BSD-3-Clause | CPU-first optional external module; check per-file exceptions | https://github.com/pytorch/executorch/blob/main/LICENSE |
| ExecuTorch Zephyr integration | BSD-3-Clause candidate | Use upstream west integration, pin compatible revision | https://github.com/pytorch/executorch/tree/main/zephyr |
| PyTorch host export | BSD-3-Clause principal licence | Separate isolated host environment; audit wheel contents and native libraries | https://github.com/pytorch/pytorch/blob/main/LICENSE |
| CMSIS Core | Apache-2.0 current upstream | Use version already selected by Zephyr where possible; older versions may differ | https://github.com/ARM-software/CMSIS_6 |
| CMSIS-NN | Apache-2.0 | CPU kernels; preserve notices | https://github.com/ARM-software/CMSIS-NN |
| CMSIS-DSP | Apache-2.0 | Signal processing; audit tables, examples and Python artifacts separately | https://github.com/ARM-software/CMSIS-DSP/blob/main/LICENSE |
| TensorFlow Lite Micro | Apache-2.0 | Alternative runtime; exact Zephyr module pin and dependencies | https://github.com/tensorflow/tflite-micro/blob/main/LICENSE |
| FlatBuffers | Apache-2.0 | Audit runtime headers, codegen tool and generated output | https://github.com/google/flatbuffers/blob/master/LICENSE |
| gemmlowp, ruy | Apache-2.0 expected | Verify selected TFLM revisions and actual linkage | https://github.com/google/gemmlowp ; https://github.com/google/ruy |
| KissFFT | BSD-3-Clause | Verify selected revision and individual files | https://github.com/mborgerding/kissfft/blob/master/COPYING |
| Open-CMSIS-Pack specification | Apache-2.0 | Optional interoperability; not blanket pack permission | https://github.com/Open-CMSIS-Pack/Open-CMSIS-Pack-Spec |
| Open-CMSIS-Pack devtools / cbuild | Apache-2.0 principal licence | Optional external tools; verify each binary distribution and third-party licences | https://github.com/Open-CMSIS-Pack/devtools ; https://github.com/Open-CMSIS-Pack/cbuild |
| SDS Framework | Apache-2.0 principal licence | Optional capture/replay; inspect host packages and examples | https://github.com/ARM-software/SDS-Framework |
| CMSIS-Ethos-U / core driver | Apache-2.0 | Optional hardware backend; verify target HAL and driver pin | https://github.com/ARM-software/CMSIS-Ethos-U |
| Ethos-U Vela | Apache-2.0 principal licence | Optional host compiler; audit wheel and dependencies | https://pypi.org/project/ethos-u-vela/ |
| Vendor device packs, HALs, firmware and NPU blobs | Varies by artifact | Not bundled without specific permission; optional, explicit acquisition | Exact vendor pack PDSC, license and module.yml required |
| Arm Virtual Hardware / FVP / AVH-MLOps | Mixed code and separately licensed simulator/service | Optional external integration only; no proprietary simulator or image redistribution; workflow code itself requires review | https://github.com/ARM-software/AVH-MLOps |
| AI coding agents, SDKs, inference services and models | Provider and artifact specific | Optional adapter; no default account, bundled agent or mandatory paid API | Exact provider terms, SDK licence, model licence and data policy required |

The Arm AVH-MLOps template uses an Arm licence activation mechanism; its existence does not make the underlying FVP freely redistributable. Implement local MLOps workflows using Zephyr, real hardware, and independently qualified open-source test tools. CMSIS-Packs are a packaging format, not a licence. Ethos-U software licensing does not license the hardware IP, vendor firmware or third-party silicon documentation.

## Transitive review

For each pinned runtime and configuration, resolve git submodules, west imports, CMake FetchContent, generated headers and operators, third-party source directories and prebuilt libraries. ExecuTorch includes FlatBuffers and may use PyTorch-derived code, with additional backend dependencies (e.g. XNNPACK, cpuinfo and their subdependencies) when enabled; do not assume these are linked on Cortex-M. See https://github.com/pytorch/executorch/blob/main/CMakeLists.txt and https://github.com/pytorch/executorch/blob/main/backends/xnnpack/cmake/Dependencies.cmake. TFLM candidates include FlatBuffers, gemmlowp, ruy and KissFFT; verify the actual build. Host export environments may additionally resolve NumPy, packaging, quantization/export tools, compiler libraries, accelerator runtimes and other platform-specific packages; do not approve them by name alone. Inspect installed wheel .dist-info metadata, license files, native libraries, bundled contents and lockfiles. Prefer CPU-only host wheels; exclude CUDA/proprietary SDKs from the default path. Review Python, Java/Eclipse, build tools and SDK components under existing REL-06 scopes; avoid duplicate redistribution.

## Obligations and special cases

- Apache-2.0: retain relevant copyright, licence and attribution notices, include the licence and applicable NOTICE content, and mark modified files as required. Patent grant is scoped; trademark rights are not granted.
- BSD-3-Clause: retain copyright, conditions and disclaimer in source and reproduce them in binary distribution documentation/materials; no endorsement using contributor names without permission. Do not relicense third-party code as solely Apache-2.0.
- MIT and other permissive dependencies: retain required notices and licence text; inspect actual exceptions. Copyleft is not inherently prohibited: assess GPL/LGPL/MPL/EPL and linking/distribution boundaries case by case, including corresponding-source and relinking obligations where applicable. Do not automatically admit incompatible combined works into the Apache-2.0 core; GPL-2.0-only and Apache-2.0 combinations require particular care.
- Source-available, non-commercial, research-only, field-of-use, click-through, no-redistribution and unknown terms: not part of the default open-source payload; evaluate optional external integrations individually, without bypassing terms or requiring them.
- Models and datasets are separate from the framework licence: record model weights, model card, datasets, samples, calibration data and derived/quantized exports. Check commercial use, redistribution, attribution, share-alike, acceptable-use restrictions, data collection consent/privacy and training provenance. Prefer original synthetic test data and original small example models with explicit permissions. Do not assume format conversion removes restrictions.
- Generated firmware/model output: verify embedded weights, generated templates, runtime libraries, startup code, HAL, linker and compiler runtime exceptions, and actual linked inputs. User-created firmware is not automatically Apache-2.0. Provide a per-build notice/SBOM export rather than claiming universal clearance.
- AI agents: separate SDK, agent code, model weights, service terms and generated code provenance; optional explicit opt-in, disclose remote transfer and retention, never include secrets or proprietary source by default. Review copied/generated snippets for third-party rights; do not assume all AI-generated code is freely reusable.
- Use Arm, PyTorch, Zephyr and vendor names descriptively without implying endorsement. Review any logos and branding independently.

## Proposed implementation acceptance (not implemented by this documentation PR)

1. AI01-P01: choose exact supported Zephyr/SDK/runtime combinations; pin all dependencies including host wheels for Windows/Linux and record SHA-256 and provenance. Keep separate environments per SDK/workspace; never silently upgrade another installation.
2. AI01-P02: enumerate complete source, host and firmware dependency graphs and licenses. Record name, version, commit, source URL, archive hash, SPDX expression, file-level exceptions, scope, notice paths/hashes, obligations, disposition, reviewer and review date. Distinguish installed-only, shipped, linked and user assets; record unknowns.
3. AI01-P03: audit model/dataset/template provenance and vendor pack/firmware boundaries. Review every vendor pack by version and PDSC licence; do not accept terms on behalf of the user.
4. AI01-P04: implement manifest-driven optional acquisition, exact-hash verification, isolated installation and uninstall; allow only qualified artifacts for managed default downloads. For optional external proprietary components use user-controlled installation if terms allow. Avoid redistributing caches, tools or wheels in the Workbench package without review.
5. AI01-P05: generate separate SPDX or CycloneDX SBOMs and notice bundles for Workbench release, host toolchain and actual linked firmware. Combine west manifest/module metadata, west spdx where available, link map, compiler inputs and archive inspection. SPDX scanner results are evidence, not legal approval.
6. AI01-P06: automate CI checks for new/changed dependencies, absent notices, unknown licence expressions, unapproved bundled files, checksum changes, source obligations and prohibited default dependencies. Test both positive and negative cases; preserve existing gates and require exact candidate inspection. Unknown in an optional non-shipped component does not itself invalidate unrelated core source; do not release affected artifacts until resolved.
7. AI01-P07: implement local CPU-first regression, then optional SDS capture/replay and Ethos-U tests using real hardware. Hardware accuracy, timing, memory and power qualification is separate from licensing.
8. AI01-P08: independent owner review of exact candidate, all applicable notices/source availability, scope, SBOM, provenance and remaining gaps. No blanket approval; no gate closure or automatic release.

## Decision

Proceed with design and dependency qualification for CPU-first ExecuTorch, CMSIS-NN/DSP and optional TFLM. Use our own independent Zephyr-native development, deployment and validation workflow, and do not distribute unresolved models, vendor binaries, packs, or host wheels. SDS, Open-CMSIS-Pack tools and Ethos-U are optional candidates. No exact dependency versions have been selected; no archives, complete dependency graph, installed runtime, model assets or firmware were inspected; no build, CI or hardware evidence is claimed. Revisit before implementation and each artifact release. This document does not change the project's Apache-2.0 licence or add restrictions to recipients.
