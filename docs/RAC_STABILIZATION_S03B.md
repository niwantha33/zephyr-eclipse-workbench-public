<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S03b — committed source and finding boundaries

Baseline main a24cb9fbdc1b34fdb91c266129ccf07f7cbbabaa includes S03a. Stabilization only.

## Defects and corrections

Python splitlines/code-point length did not enforce the Java UTF-16
line-width budget consistently. Control characters and nonstandard
line separators could reach the scanner with ambiguous editor line
locations. Also, the protocol's generic line-number ceiling did not
bind findings to the actual number of lines in the corresponding
committed input.

Measure source line width in UTF-16 code units. Accept CR, LF, CRLF
and horizontal tab, preserve empty and trailing lines, and conservatively
mark sources with other control/line-separator characters unassessed.
This is a scope restriction, not a claim that those characters always
make C/C++ invalid. The exact original UTF-8 bytes remain unchanged.
Reject finding indices and line numbers outside the selected inputs
before accepting findings into an assessment; collection errors use
the existing ERROR contract. No policy floor or authorization change.

## Executed targeted regression

Linux, Python 3.13.5. GitHub checkout remains blocked by DNS.
Reconstructed source collection/read_blob and provenance Git tree/path
helpers from exact main source excerpts. Verified excerpt hashes:
- Baseline collection dd1bc9f64adc72056f53303ed9b5ad7717539a0d.
- Git helpers 0777b25d17e610da559bfba5a302dfad05798b1c.
- Path helpers eca7a883bce4499026d21d8fd5b31f00ac43d697.

Baseline failed the two committed-source regressions: an over-width
UTF-16 line and seven unsupported control/separator cases were admitted.
After the patch, all 5/5 regression methods passed using real temporary
Git repositories and actual committed blob reads. Coverage includes
dirty and untracked files, hash mismatch, UTF-16 boundary, ordinary
line endings, malformed UTF-8, control bytes and out-of-file locations.
The two new helper-specific methods could not run on baseline because
the helpers were not yet present.

Patched collection/helper excerpt b2b5ba0f9511e1875ceee83b193729414ea0f522
matches the excerpt in uploaded script blob
c664c2d874e0c8d65964faf79845bcadc6febb3e.
Regression blob 5c2d4761e62a5fbf9cdf43bde694d47c3c012aa3 matches the
executed file. The local tests exercised selected functions with test
inventories derived from Git, not a full provenance scan or actual
Java engine. Added an assessment integration regression with an
injected invalid finding to the existing CLI tests; this integration
test and the full end-to-end RAC17 round trip remain unexecuted here.

## Remaining qualification

Full checkout, Java-to-Python round trip, full CI, native Windows and
installed Eclipse qualification remain open. Baseline checks reported
16 failures and two skips; actual failure cause not established. Main
protection remains inactive. No merge, settings, dependencies, gate
relaxation or hardware changes. Owner review/merge only.

Rollback: revert the stabilization commit.
