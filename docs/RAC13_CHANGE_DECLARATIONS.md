<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-13 — R-04 committed change declarations

Extend the existing source provenance ledger and R-01 exact-base report.
Keep IDE write-time provenance and all existing records unchanged.
Typing, pasting or editing code does not establish human authorship.
Never infer AI use from style, comments or code similarity.

Run the existing inventory on committed HEAD and an exact locally
available ancestor commit:

```sh
python scripts/source_provenance.py --check-device-data --base-commit FULL_BASE_SHA > provenance.json
```

The r04_change_review section reports added, modified, mode-changed and
removed C/C++ source/header paths, including missing, stale, unsupported
and explicitly unknown origins. Non-C/C++ paths are counted separately.
A rename is a removal and addition, not inferred continuity. Without an
explicit base the report states base-required, not pass.

After examining the change, add an optional top-level
change_declarations list to the existing docs/source-provenance-ledger.json
(schema 1). Copy the path, base_commit and change_sha256 fields from the
report, and explicitly select origin: human, ai-assisted, ai-generated
or unknown. Human/AI origin describes the contribution to this change,
not the origin of the entire file. When contributions are mixed, use
ai-assisted; if not established, use unknown. For a deletion, declare
the origin of the change, not authorship of removed content.

The digest is SHA-256 over canonical ASCII JSON (sorted keys, compact
separators, escaped Unicode), with schema 1, exact base commit, path,
change kind, base/head Git object IDs and modes. This binds the byte
transition, not a textual patch, authorship, signature or independent
approval. The outer inventory records actual HEAD. The declaration
itself is not part of the digest: committing the ledger after source
review does not invalidate the reviewed source transition. Any change
to base, path, mode or source object requires a matching declaration.
No auto-generation of origin declarations. The schema accepts only
four bounded fields per entry, at most 10,000 declarations; duplicate
path/base pairs and duplicate JSON keys are rejected.

Scope: exact C/C++ source/header suffixes, not all project artifacts,
generated binaries or arbitrary extensionless sources. Symlinks and
gitlinks are unsupported. A declaration covers a whole path transition,
not per-hunk evidence. It is editable, unauthenticated metadata; no
claim of verified authorship, legal rights, or independent approval.
Explicit unknown is still unresolved. No prompts, source snippets,
model transcripts or personal identifiers are required in declarations.
Do not place private evidence in the shared ledger. Existing R-01
rights metadata and device-data gate are preserved. No new network,
dependencies, source rewrites, merge/flash authorization or CI policy
enforcement. Exact-base CI selection and strict fail-closed coverage
belong to RAC-14; trusted review identity belongs to RAC-15.

Regression fixtures cover origin states, changed objects/modes/base/path,
malformed or duplicate metadata, removal, scope and a temporary Git
repository declaration round trip. Full local/CI qualification remains
unverified. Rollback: revert RAC-13 commit; existing records preserved.
