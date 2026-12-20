<!-- SPDX-License-Identifier: Apache-2.0 -->
# AI01-P04 — reviewed AI host acquisition and isolated installation

The first implementation increment supports optional CPU host export
wheel acquisition on Windows/Linux x86-64 using an independent trusted
Python 3.12+ interpreter. It does not acquire or build target runtimes,
change existing Zephyr installations, install proprietary tools,
automatically accept terms or redistribute wheels. No real runtime
version or artifact is approved by this implementation.

First collect the exact host wheel evidence described in
[AI02_HOST_WHEEL_EVIDENCE.md](AI02_HOST_WHEEL_EVIDENCE.md). An independent
reviewer must check upstream provenance, applicable notices, all
transitive/native contents, CPU-only compatibility and local build
rights. The reviewed manifest is a JSON object with:
- schema: 1; kind: ai-reviewed-host-manifest;
- release, sdk_candidate, zephyr_commit, manifest_sha256: the exact
  selected source-prepared release identity and candidate SDK;
- host_evidence_sha256: SHA-256 of the canonical evidence JSON
  (ASCII, sorted keys, compact separators, no trailing newline);
- reviewer, review_date (ISO date), scope: local-cpu-build-use;
- roots: the exact name[extras]==version roots from the evidence;
- wheels: the exact name, version, file, size and sha256 records from
  the evidence, plus url, review=approved-build-use,
  mandatory_fees=false, cpu_only_reviewed=true, a nonempty rationale
  and license_files (selected applicable path and sha256 objects).

These are independently supplied review assertions, not automated
legal approval or a signed attestation. Do not fill them based on
metadata alone. All declared licence files must be present and covered
by the review. Only exact files.pythonhosted.org HTTPS wheel URLs are
accepted in this increment; separate official CPU wheel repositories
are unsupported until their acquisition policy is reviewed. Existing
512 MiB per-wheel and 2 GiB total limits are retained.

Run from the trusted checkout and independent review interpreter:

    python scripts/ai_host_install.py --source-root <managed-root> --python <managed-python> --git <managed-git> --destination <new-absolute-AI-root> --manifest <reviewed.json>

Review the returned plan and digest. Repeat with
--execute --approve-plan <exact-plan-sha256>. The plan binds the
selected source lock, review manifest, host marker environment,
interpreter hash and fresh destination. Before creating the destination,
the command revalidates the plan. Downloads use exclusive files and
the exact reviewed byte counts and hashes; redirects and unapproved
origins are rejected. The downloaded evidence must exactly match the
previously reviewed evidence on the same host environment. Unresolved
requirements and unused wheels prevent installation.

A new virtual environment is created in the independent AI root with
a private HOME/temp and restricted child environment. The trusted
interpreter's standard library and bundled ensurepip are host
prerequisites. The reviewed wheels are installed without a package
index, dependency resolution, source builds or bytecode compilation,
using exact local file hashes. Installed distribution metadata is
checked without starting the installed Python after installation.
Reviewed Python packages are executable code; this is isolation from
the Zephyr setup, not an OS security sandbox. Review wheel contents
before use. Stop other writers during the operation.

On success the receipt is HOST_PACKAGES_INSTALLED_ONLY, not proof of
runtime imports, native library integrity, firmware linkage or hardware
functionality. Failed attempts are retained; no overwrites or deletion
are performed. Source and toolchain qualification and a safe reviewed
uninstall/restore mechanism remain separate follow-up tasks. Do not
use the new environment as a replacement for managed Zephyr Python.
No release, hardware or distribution approval is implied.
