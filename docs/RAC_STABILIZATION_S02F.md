<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S02f — readability-rule evidence boundaries

Targeted accuracy fix for HP-01, HP-02 and HP-06. Baseline main
aac9e5b58e27d6424fd417e329f4f3498e04c34f. C and C++ permit %: as an alternative preprocessing token
for # (and %:%: for ##). Existing conservative digraph guards missed
this form. All three rules could report findings in an inactive
%:if 0 branch. Headless input status also failed to report the
alternate directive as partial coverage.

Add %: to the existing unsupported lexical-form guard in the shared
function structure, meaningful-name rule and headless input status.
This conservatively declines the whole file containing that token,
including otherwise active code and literal/comment occurrences. It
does not preprocess, expand macros or establish that a scan is safe.
R-03 also uses the shared structure and inherits the boundary change;
its dedicated regression suite remains to be run. Other lexical
rules' individual coverage is not established by this fix.
Existing severity, rule IDs, readability limits, naming vocabulary
and directory exclusion semantics are unchanged.

## Executed targeted qualification

Linux JDK 21.0.12.1. Reconstructed exact baseline HP-01/HP-02/HP-06
rule sources, shared structure, cleaner, input status, interface,
finding, severity and configuration. Git blob identities verified.
One unused compile-only CodeProvenance parameter type is local only,
never instantiated or committed. The initial baseline regression
reported 17 failures: five alternate-directive cases per rule and
two partial-coverage cases. Patched regression passed 39/39
assertions with the real immutable CodeRuleConfig class.
Tests cover normal findings, locations and advisory severity,
ordinary and alternative directives, comments, malformed structure,
custom thresholds, exact naming allowances and directory boundaries.
GCC and G++ preprocessing of a synthetic %:if 0 fixture removed
the inactive function, retaining only the active function.
A second local compilation and execution reproduced the 39/39 pass.

Tested blob identities:
- shared structure 3799622f260331c6e8cd32efe3943424a8801c90
- meaningful name 8e2f5464841a95c88ffd23988ef4ed464a095c77
- input status c34a4c068f932ef4d68f7bb99a6f5b756b8eb0a4
- regression 64ad57b3185f57a69a341f73ae6f9f0dc320a86a

Regression registered in the existing core runner. Full checkout
still fails DNS; full reactor, configuration loader, installed
Eclipse and exact-head CI remain unverified. PRs #112 and #114 are
separate pending fixes. No new dependencies, features, policy
relaxation, merge, flash or hardware action. Owner review/merge
only. Rollback: revert this commit.
