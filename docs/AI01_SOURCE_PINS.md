<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P01 — release-specific source pin discovery

The first CPU-only qualification increment reuses the community Version
Manager's fully frozen source-prepared workspace. No new runtime,
host wheel, accelerator, model or third-party code is bundled.
The three candidate release/SDK pairs are v3.7.0 / 0.16.8,
v4.3.0 / 0.17.4 and v4.5.0 / 1.0.1. These are the Version Manager's
candidate pairs, not AI compatibility approvals.

From the trusted community checkout, use its Python environment with
the existing source verifier dependencies. Select one prepared root and
its own managed Python/Git executable paths:

    python scripts/ai_source_pins.py --root <root> --release v4.5.0 --python <managed-python> --git <managed-git>

The command re-verifies the frozen manifest and module checkout identities
with the existing source verifier before producing JSON on stdout.
It records exact source commits for recognized candidate West module names,
the manifest digest and the selected release/SDK candidate. Missing names
are explicitly reported rather than downloaded or substituted. The list of
names is a discovery heuristic, not an exhaustive dependency graph.
An observed origin is not evidence of public availability or upstream
ownership; review the exact repository and source before trusting it.
Keep reports local until independently reviewed.

SOURCE_PINS_ONLY is not an acceptance result. The SDK recommendation is
not an installed SDK check. All candidates remain pending; in particular,
a runtime missing from the existing West manifest needs a separately
selected exact compatible revision. The host export wheel closure,
transitive dependencies, model assets, licensing, compiler/linker and
CPU firmware compatibility remain unqualified. Do not change the frozen
workspace or another release to accommodate an optional runtime.

Next: inspect exact upstream source/runtime compatibility and actual
licence/notice files, independently review the candidate source and
host-wheel graph, then implement isolated acquisition and build
qualification as defined in [AI-01](AI01_LICENCE_REVIEW.md).
No gate, publication or hardware status changes.
