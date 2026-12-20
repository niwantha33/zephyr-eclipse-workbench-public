<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC stabilization S02b — initialization and bounds diagnostics

Targeted follow-up to S02 for REL-03 and REL-04. Baseline main
ded897b80705c40180363f42d418182492302dbc. Exact baseline source blobs ac15b150a5f6326b02aea247066f562459e1a40b
and c35690336d93b8accaa5f03a215580d8d3c55ccd reproduced acceptance
of blank message bodies and lacked the control-character guard added
to REL-05/HP-05. Reject blank message bodies, ISO controls except tab,
and Unicode line/paragraph separators. Existing warning options,
severity/configuration behavior and diagnostic meaning unchanged.

Local Linux JDK 21.0.12.1: new regression fails against baseline,
passes 32/32 assertions with the fix. Exact tested source and test
blob identities:
- REL-03 0d4aa5ae2563a28ff558b94ba551b06ec865fa1b
- REL-04 abcc3fd968f53760d33d93a41fba864dfc0e03e0
- tests 1a6eb6a69863ff54f0ecc82d26c143caa4ffd9f5

The isolated harness uses a compile-only CodeRuleConfig stand-in
whose method throws if invoked; classification only is exercised,
not project configuration. No stand-in is committed. Real GCC 14.2
and Clang 17 diagnostics from a synthetic C fixture passed through
both classifiers: each compiler produced one initialization warning
and one bounds warning recognized by the patched code. Fixture never
executed. Existing full-suite runner includes the new regression.

All four compiler diagnostic classifiers now have targeted malformed
message fixes across S02 and S02b. Full Java source-rule tests, full
reactor, Windows, native Eclipse and exact-head CI remain unverified.
Local Git checkout still fails DNS resolution. No new features,
policy changes, dependencies, release or hardware operations.
Rollback: revert this commit. Owner merge only.
