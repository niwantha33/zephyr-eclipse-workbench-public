<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P03 — model, data and generated asset provenance

This optional offline review command records exact asset bytes and
declared lineage for one intended Zephyr/SDK candidate pair. Use a
private, stable review directory with trusted inputs, outside the
managed Zephyr installation. It reads files only; it does not train,
load or execute models, extract vendor packs, build firmware, contact
external services or accept licence terms.

Prepare a JSON request with schema 1, release (an exact supported
Zephyr tag, such as v4.5.0) and assets (a list of records). Each record
requires id (unique identifier), kind, scope, path (relative to the
review directory), size (integer bytes), sha256 (64 lowercase hex
characters), and origin_statement (a nonempty human-supplied statement).
Optional derived_from, licence_evidence and supporting_evidence fields
are lists of other asset IDs. All references must exist; derivation
cycles and self-references are rejected. Licence references must point
to licence assets.

Supported kinds: model, dataset, calibration, model-card, template,
generator, generated-model, generated-source, firmware, vendor-pack,
vendor-pdsc, vendor-blob, licence and build-record.

Supported scopes: local-review, local-build, proposed-distribution and
external-only. Scope is a requested disposition, not permission.
Vendor-pack, vendor-pdsc and vendor-blob records require external-only
scope and a declared vendor_version. Include the exact PDSC as supporting
evidence for a vendor pack, and the relevant licence files separately.
The collector does not verify correspondence of a descriptor or
licence with the actual vendor artifact, or inspect embedded pack
contents; an independent reviewer must do so. Vendor terms are never
accepted automatically.

    python scripts/ai_asset_provenance.py --root <absolute-review-directory> --request <request.json>

The command emits JSON to stdout, checking exact SHA-256 and sizes
twice, refusing unsafe or duplicate paths, symlinks, reparse points
and hard links. Limits: 1024 assets, 2 GiB per file, 8 GiB total and
4 MiB request. Keep the review directory quiescent throughout; this
is not a sandbox or a defence against a malicious concurrent writer.

Missing licences, model cards, generated-asset parents, firmware build
records and pack descriptors are flagged. Dataset and calibration data
require independent rights/privacy review. Preserve the source model,
calibration data, templates, generator and build record as distinct
evidence inputs. A declared edge does not establish that a generator
actually consumed those inputs. Quantization, export and compilation
do not clear obligations inherited from source assets.

The output status is REVIEW_REQUIRED. Every asset remains pending.
Actual source origin, complete training lineage, data rights, licence
applicability, linked firmware inputs, vendor terms and redistribution
rights remain unverified. No model or dataset contents are included
in the output; paths and origin statements may still contain private
information, so do not upload the report without review.

Next: independently select exact runtime/export dependencies and
review their artifacts, then implement manifest-driven optional
acquisition and isolated installation. Bind source, host, asset and
actual link/build evidence before claiming a qualified firmware.
No existing release or acceptance gate changes.
