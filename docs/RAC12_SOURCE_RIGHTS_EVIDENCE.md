<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-12 — R-01 source rights evidence

Extend scripts/source_provenance.py and the existing schema-1
docs/source-provenance-ledger.json. No second ledger, automatic licence
assignment, similarity classifier, legal determination or external upload.
Every inventoried path now has a rights_evidence state independent of
its existing status. Missing and stale records remain unresolved.
Matching blob records without review metadata are evidence-missing.
A matching record can contain an optional rights_review object:

```json
{
  "reviewer": "reviewer label",
  "date": "2026-12-07",
  "decision": "evidence-recorded",
  "evidence": ["reference to reviewed upstream source and notice"]
}
```

This is an illustrative schema, not a real review. Decision is either
evidence-recorded or unresolved. Fields are bounded and validated;
unknown fields and invalid dates, labels and references fail validation.
Existing records remain unchanged and compatible. No generated review
records, no claims of rights from SPDX headers or author history.
Use non-sensitive evidence references, not private source, credentials
or employment documents. Evidence references are not fetched or verified.
A matching record is metadata about bytes, not proof of permission,
reviewer identity, attribution completeness or licence compatibility.
The existing ownership_verified and redistribution_approved values stay
false. Mode-only changes are listed separately from byte changes;
a blob-bound record does not verify a new mode.

Use the existing inventory command; it now includes rights evidence counts.
For a change-specific comparison, from a checkout containing both commits:

```sh
python scripts/source_provenance.py --check-device-data --base-commit FULL_BASE_SHA > source-provenance.json
```

The base must be an exact locally available ancestor commit, not a branch,
abbreviated hash or tag. No automatic fetch. Comparison is by committed
path, mode and object, including additions, removals and mode changes.
Renames are removal/addition; removal is not legal clearance. Dirty and
untracked files are not included. Missing/nonancestor base fails rather
than silently narrowing review. Existing device-data policy and exit
semantics are unchanged. Existing package CI artifact automatically
receives full-tree rights states; per-change reporting requires explicit
base selection, not automatic CI enforcement. Source-only editor scans
disclose that R-01 needs ledger evidence; project rule severity/off
settings do not suppress this independent inventory.

Trust boundary: ledger and Git objects are untrusted metadata. Bounded
fields, exact object IDs, no shell interpolation, no network/approval
actions, no weakening of existing licence and release gates. Strict
trusted review identity, policy binding and enforcement remain RAC-14/15.
Added positive and adversarial unit tests including a temporary Git repo,
stale/unknown evidence, unsupported modes, invalid fields and explicit
base comparison. Full local/CI qualification not verified.
Rollback: revert RAC-12 commit; prior ledger records are untouched.
Independent owner review required.
