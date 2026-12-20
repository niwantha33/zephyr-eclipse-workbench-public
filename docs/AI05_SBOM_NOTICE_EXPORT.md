<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P05 — scoped SBOM and licence notice evidence export

This offline review utility separates Workbench release containers,
Zephyr source candidates, host Python wheels and firmware evidence.
It is not an alternative to Zephyr's upstream firmware SBOM generator.
Nothing is uploaded, installed, executed from the evidence or approved
for distribution.

Run from the trusted community checkout:

    python scripts/ai_sbom_export.py --scope source --evidence <AI02-source.json> --output <new-absolute-output>
    python scripts/ai_sbom_export.py --scope host --evidence <AI02-host.json> --output <new-absolute-output>

Source and host inputs are the exact JSON reports produced by
AI01-P02. The exporter emits a partial SPDX 2.3 JSON candidate
inventory, not a complete or schema-validated SBOM. Source versions
record observed commits; West membership is not converted into an
assertion of linkage. Host packages record exact wheel versions and
SHA-256 checksums; relationships are declared metadata dependencies,
not proof of installation or native linkage. Licence conclusions and
declarations remain NOASSERTION rather than accepting unverified
upstream metadata. Retain the original evidence reports.

For release containers, supply a local JSON request with schema 1,
kind=ai-workbench-release-artifacts, source_commit (full lowercase Git
SHA) and artifacts (list of path, size, sha256 and optional notices
list of path/sha256 records). Paths are relative to a stable local
artifact directory. The exact outer artifact bytes are verified.

    python scripts/ai_sbom_export.py --scope release --evidence <release-request.json> --artifact-root <absolute-artifact-directory> --output <new-absolute-output>

The release inventory does not enumerate nested JARs, archives or
individual source files, and the declared source commit is not verified
against the build. Existing REL-06 exact package inventory and per-file
rights review are still required.

For firmware, first generate upstream SPDX explicitly using the
selected Zephyr release's documented west spdx procedure. Supply
the exact existing image build directory and the AI01-P03 asset
provenance report containing its ELF identity.

    python scripts/ai_sbom_export.py --scope firmware --evidence <AI03-assets.json> --artifact-root <absolute-image-build-directory> --output <new-absolute-output>

The utility reuses the existing upstream SPDX observer and GNU
linker-map/archive/ELF audit. It checks the observed ELF against the
declared asset SHA-256 and size, inventories the available map,
configuration and compile database hashes, and compares available
link audit hashes. It preserves exact observed upstream SPDX document
bytes under upstream-spdx/ without rewriting their claims. No
synthetic firmware SBOM is generated if upstream documents are
missing. Use one image per invocation for sysbuild. Neither the
declared lineage nor the upstream documents are proved current
for the ELF; compile-source/header closure, SDK dependencies, actual
linked bytes and license coverage remain open. No schema conformance
is inferred from document presence.

For all scopes, add --notice-root <absolute-directory> to include
independently collected exact notice snapshots. Each snapshot must
be named by its lowercase SHA-256, without an extension. The exporter
checks its bytes against the evidence and deduplicates copies under
notice-by-sha256/. The notice-index.json maps each candidate component
and original notice path to its digest and observed/missing state.
Unprovided notice snapshots are explicitly counted. A missing notice
index entry for an unknown component is not clearance. The bundle is
local review evidence, not a complete redistribution notice bundle.
An independent reviewer must verify the applicability and permission
to distribute the actual notice texts.

Use a stable, quiescent input directory and a new output directory
separate from inputs and the checkout. Bounds include 64 MiB input
JSON, 20,000 components/notice references, 2 MiB per notice, 64 MiB
total notice bytes, and 512 MiB per release container/build artifact.
Retain reports locally: upstream SPDX, paths and package names may
contain private information. No automatic publication.

The receipt status PARTIAL_EVIDENCE_EXPORTED never establishes a
complete SBOM, SPDX validation, licence approval, hardware test or
release qualification. Seven fixture tests have been committed, not
executed. Exact native build and package verification, complete
dependency closure and independent review remain required.
Existing gates and publication hold are unchanged.
