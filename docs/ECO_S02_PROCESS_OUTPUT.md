<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-S02 — Bound logical native process output

The shared ProcessRunner previously used BufferedReader.readLine(), which
allocates a whole logical line before the retained output cap is checked.
A malfunctioning or hostile native tool could emit an arbitrarily large
line, including one with no newline, despite the 2,000,000-character cap.

Read in fixed chunks, accumulate at most 1,999,999 UTF-16 code units per
logical line, reserve one code unit for the normalized newline, and fail
with IOException when a line exceeds the limit. The existing process
failure/termination path handles that error. Do not split or silently drop
a line because line-oriented command scanners and JSON protocols would
then see misleading input. Preserve CR, LF, CRLF and final unterminated
line behavior. Retain only a contiguous prefix of complete lines; normal
multiline output continues streaming to consumers after capture is full.
Existing successful build-output and requireCompleteOutput semantics stay
unchanged for ordinary multiline output.

Added actual Java child-process fixtures for an oversized unterminated
line followed by a long sleep, mixed line endings and a capture boundary
followed by a shorter line. Existing CoreTests also exercise cancellation,
timeout, child cleanup, large command listings and environment precedence.
No new dependencies or CI-policy changes.

This bounds the runner's own logical-line and retained-output storage,
not caller-owned console buffers, arbitrary output callbacks, total
process output or OS-level process containment. A legitimate tool with an
over-limit single line now fails explicitly; do not widen the limit or
split structured output as a workaround. Full cancellation and managed
environment isolation review remain open. Exact-head CI and installed
Windows/Linux execution remain pending. Rollback: revert this PR.
