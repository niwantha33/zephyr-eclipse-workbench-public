<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P02 — host wheel dependency and licence evidence

This increment complements AI01-P01 and the source dependency graph.
It operates offline, on the intended Windows or Linux x86-64 host
interpreter, with trusted checkout tooling, packaging and the existing
wheel inspector dependencies. It does not install packages or execute
their code. Use an isolated review environment, not the production
Zephyr Python environment.

Prepare a private local directory of exact candidate wheels, with a
JSON request (schema 1) containing:
- release: one supported exact Zephyr tag, for example v4.5.0;
- roots: exact name[extras]==version requests (no floating roots);
- wheels: one record per canonical distribution name, each with name,
  version, file (wheel basename), size (integer bytes) and sha256
  (64 lowercase hexadecimal characters).

Record each hash from a separately obtained trusted upstream artifact
record and verify its provenance independently; calculating a hash of
an arbitrary local file is not provenance verification. No actual
PyTorch, ExecuTorch or other export dependency version is approved by
this increment. The release field identifies the intended Zephyr/SDK
candidate pair, not a verified source checkout or compatibility claim.

    python scripts/ai_host_wheel_evidence.py --request <request.json> --wheel-dir <local-wheel-directory>

The command emits JSON to stdout. It checks wheel identity, hashes,
host interpreter compatibility tags, bounded archive metadata and
licence notice candidates using the existing wheel inspector. It
records Requires-Dist, Requires-Python, Provides-Extra, declared
licence expressions and declared licence file paths/hashes, flags
missing notice candidates and records likely native payload names.
Native payload detection and name-based notice discovery are not
exhaustive. Declared SPDX expressions are not independently verified.
All licence decisions remain pending.

The dependency graph follows requirements against the exact supplied
wheel set, evaluating markers for the current interpreter and
propagating requested extras until stable. Missing wheels, version
mismatches, unprovided extras, incompatible Requires-Python and direct
references are unresolved. Extra unused wheels are reported. A true
declared_metadata_closure only means that the inspected metadata graph
has no identified unresolved conditions under that environment; it
does not prove pip installation, imports, compiled-library closure,
runtime functionality, source provenance or licence compliance.

Limits include 512 MiB per wheel and 2 GiB for the request, inherited
from the reviewed wheel tooling. Larger native export wheels need a
separately reviewed resource policy; do not bypass these bounds.
Keep reports private until reviewed: dependency metadata may include
private direct references or other sensitive upstream text.

Next: select exact compatible runtime and CPU-only host export
versions, acquire their artifacts independently, review all scopes
including native payloads and model/data assets, and bind the evidence
to the exact source and firmware qualification profile. No gate,
publication or hardware status changes.
