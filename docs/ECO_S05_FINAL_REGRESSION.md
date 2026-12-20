<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-S05 — Final stabilization regression

ECO-S01–04 are merged at baseline
`676aa17a6453638b1ea67b60d7311e6385530aca` (PRs 126–129).
This is an implementation milestone, not release or hardware approval.

## One-command local regression

After reviewing/merging ECO-S05, use a trusted local checkout of the exact
candidate commit, JDK 21, and the Python environment required by the
existing test_core.py suite. Choose a new output directory outside the
checkout.

Windows PowerShell:

    python scripts/qualify_eco_local.py --output C:\working_Temp\zew-eco-s05-receipt

Linux:

    python3 scripts/qualify_eco_local.py --output /tmp/zew-eco-s05-receipt

The runner reads the committed HEAD, creates a disposable local clone
and checks out that exact commit. Uncommitted modifications and old
build-core-tests classes from the original checkout are not tested or
copied. It invokes the existing complete core suite, including Python
tools, Java core, lifecycle, native ecosystem, VSD and other regressions.
It disables ambient Git configuration and permits file Git transport
only, removes selected Python/Java injection variables, and preserves
the selected local tool environment otherwise. It does not fetch a
remote checkout or install dependencies. The suite itself is trusted
code, not a sandbox; the outer timeout does not guarantee descendant
containment. Ensure sufficient disk space and inspect logs locally
before sharing.

A new receipt.json identifies the commit, host, Python version, exit
status and SHA-256 of regression.log. CORE_PASS_ONLY is deliberately
limited to successful completion of test_core.py; it is not an
assertion of zero skips or complete release qualification. Any tracked
source change during testing invalidates the result. Nonzero suite
exit, missing prerequisites and timeout do not pass. The original
checkout remains unchanged. A receipt directory cannot be reused.

## Package and final acceptance

The existing verify_site.py now requires the ecosystem Java classes and
exact source bytes for the packaged project-version, trace, Twister and
security helpers, in addition to the existing package checks. Run
the normal Tycho build and site verifier on the same candidate;
the local core runner does not produce an Eclipse package.

| Check | Current evidence |
|---|---|
| ECO-S01–04 implementation | Merged |
| New clean-runner regression fixtures | Four passed locally, matching committed Git blobs |
| Complete Java/Python core suite on candidate | Not run; local checkout unavailable |
| Main Actions at baseline | Failed; package job has zero recorded steps and logs return 404 |
| Exact-head package/site and installed SWT smoke | Pending |
| Real Windows/Linux version/SDK matrix and native reports | Pending |
| Real upstream CTF/Perfetto, Twister, SPDX/hardening replay | Pending |
| Two independent approved MCP clients | Pending |
| Owner physical hardware acceptance | Pending |

The local fixture tests exercise the new runner with small synthetic
Git repositories, not the Workbench suite. Main CI failure cause is
unconfirmed. DNS prevented cloning the actual Workbench repository in
the local test environment. No scanner or gate is disabled, no release
is published, and no new dependency is introduced. Keep G0/G4 and
release acceptance open until independent evidence is recorded.
Rollback: revert ECO-S05.
