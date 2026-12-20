<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S01 — provenance input validation

No new feature, rule or gate. Baseline main 2eecad09dbd8e6ab6573172f4665c3e3b4c40e65 includes RAC-17.
The committed provenance ledger accepted a boolean schema version and
could raise AttributeError, KeyError or TypeError on malformed records.
AttributeError escaped the headless assurance CLI's documented error
contract. The standalone inventory could emit a traceback rather than
a controlled failure.

The inventory now validates the top-level object, exact integer schema,
record count and record shape before accessing fields. Reject malformed
relative paths, duplicate paths, non-string blob identities, nonfinite
numbers and excessive JSON nesting. Require a regular committed ledger
blob and check its tree-declared size before reading; reject mismatched
size. Preserve historical metadata, existing R-01/R-04 evidence semantics
and the device-data check. Standalone errors return 2 with a generic
diagnostic instead of dumping untrusted content; a device-data policy
violation still returns 1. No policy relaxation, licence determination,
merge/flash approval or modification of existing ledger records.

## Executed local qualification

Linux, Python 3.13.5, Git 2.47.3:
- Exact baseline source_provenance.py blob
  3b2bbaf55de2dd9949dbcd06fde9ead89ce528a4 reconstructed from the
  connector and verified with git hash-object.
- Reproduced AttributeError, acceptance of boolean schema, KeyError and
  TypeError in malformed synthetic ledgers.
- The initial regression found that this Python version accepts deeply
  nested JSON; added explicit depth and nonfinite-number validation.
- Patched source blob 831ddbbf7dc19aeb141b16ebdf2d2ae360a2ce4b and new
  test blob f8a047b0640caabc781ed4f9367ca8e9629857a7 match the actual
  locally executed files.
- Existing test_source_provenance.py and test_change_declarations.py
  match main blobs 387459ef6949d14959083d9092ac0a1901e91085 and
  e68c7af52a74ba7c22d737d409300bd2ac7654f7.
- 20/20 unittest methods passed (10 existing source provenance,
  5 existing change declaration, 5 new stabilization). Tests use
  actual temporary Git repositories, including committed malformed
  JSON, oversized ledger, dirty source, and valid review evidence.
  This was a targeted source reconstruction, not a full checkout.

## Remaining qualification

Baseline GitHub check-runs reported 16 failures and 2 skipped checks.
Package job 147674573824 and security job 147674574513 had empty step
lists and log retrieval returned 404 BlobNotFound. The actual CI
failure cause is not established; do not infer a code defect or
billing cause from absent logs. Full local checkout remains blocked
by DNS. Full reactor, exact-head CI, Windows, installed Eclipse,
trusted build coverage and independent reviewer deployment remain
open. Main protection remains inactive. No CI settings, trusted
review, release gate, firmware or hardware changes. No merge by agent.

Rollback: revert this stabilization commit.
