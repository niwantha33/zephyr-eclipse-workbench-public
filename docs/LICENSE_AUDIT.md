<!-- SPDX-License-Identifier: Apache-2.0 -->
# REL-06 — Open-source compliance and release checklist

**Goal:** make the Workbench freely available to the community, with the right
licences, credits and source access. This is a practical maintainer checklist,
not a commercial certification process or an additional licence for recipients.
See [licensing](LICENSING.md) and [community direction](REL06_LICENCE_DECISION.md).

## What we distribute

| Boundary | Approach |
|---|---|
| Workbench feature, core and UI plug-ins, CLI and original source | Apache-2.0 where owned; include licence and attribution |
| Source-only test fixtures and copied/adapted examples | Retain actual upstream licence, copyright and modification notices |
| Eclipse, CDT, Trace Compass, Zephyr, Python, SDK, GDB and other external tools | Reference/install separately; their own open-source terms apply |
| Optional proprietary tools, device packs and vendor blobs | Not required by the open-source core; do not bundle unresolved material |
| User-built firmware | Assess the actual linked firmware and its upstream terms when distributing it; building with Workbench does not relicense it |

We distinguish what the package actually contains from what we use on the
development host. Installed-tool inventories are useful for transparency and
future bundles, but a host-only component does not become our distributed
payload merely because we use it. A project licence is not a blanket licence
for third-party content, and a review gap does not automatically mean a
licence violation.

## Work packages and evidence

Implementation and verification are different. The status below is the
documentation-revision baseline, not a live CI dashboard.

| Task | Practical purpose | Implementation/evidence |
|---|---|---|
| REL06-P01 | Exclude build caches and verify clean packages | Packaging remediation merged; inspect chosen release bytes |
| REL06-P02 | Keep source origins and attribution clear | [Source provenance](REL06_SOURCE_PROVENANCE.md); unverified vendor excerpts replaced by synthetic test data |
| REL06-P03 | Include required notices | [Notice checks](REL06_DISTRIBUTION_NOTICES.md); verify final archives |
| REL06-P04 | Record Eclipse/CDT host dependencies | [Windows/Linux inventory](REL06_ECLIPSE_HOST_INVENTORY.md); review actual shipped scope |
| REL06-P05 | Record managed Python/SDK terms | [Managed tools](REL06_MANAGED_TOOL_INVENTORY.md); reconcile notice gaps |
| REL06-P06 | Record firmware dependencies | [Firmware evidence](REL06_FIRMWARE_LICENCE_EVIDENCE.md); upstream SPDX, headers and linked contents need actual review |
| REL06-P07 | Keep vendor data and binaries separate | [Vendor boundary](REL06_VENDOR_BOUNDARY.md); package checks merged in #372 on 3 December; actual candidate and individual vendor review remain |
| REL06-P08 | Review historical releases and distribution channels | [Historical channel inventory](REL06_HISTORICAL_RELEASES.md); metadata recorded, archive inspection pending |
| REL06-P09 | Confirm community policy and rights to contributions | [Direction selected](REL06_LICENCE_DECISION.md); resolve genuine ownership questions |
| REL06-P10 | Prepare the community release | [Candidate readiness record](REL06_COMMUNITY_RELEASE_READINESS.md); exact candidate, licence/notice review, engineering tests and maintainer approval pending |

P01–P09 implementation is merged as of 3 December 2026 (through #375; follow-ups #376–#379 also merged); underlying rights review, historical inspection and exact-head qualification remain incomplete. P10 prepares the candidate review record; no release is approved. Technical details
and historical counts remain in the linked records.

## Before the next public release

- [ ] Confirm we have rights to our original and contributed material; preserve
  copied-source notices and exclude or replace unresolved assets.
- [ ] Inspect the exact source and package contents. Include required licence
  files, notices and applicable source availability for the components we ship.
- [ ] Check the open-source core has no mandatory proprietary dependency.
  Document any existing optional external integration and limitations honestly.
- [ ] Resolve concrete discrepancies relevant to the intended distribution
  (including historical channel findings where relevant). Track non-shipped
  tool and optional firmware gaps separately; don't claim their clearance.
- [ ] Run existing exact-head CI and appropriate release acceptance checks.
  Keep hardware results distinct from software licence compliance.
- [ ] Record reviewer, candidate digest and maintainer release decision.

This checklist does not change any existing engineering gate or repository
setting. G0 remains open; the temporary private/publication hold remains until
explicit maintainer approval under the current release process. This is an
internal release decision, not a legal prohibition on redistributing
properly licensed material already received. The project does not require
additional permissions for ordinary open-source reuse where licence conditions
are met.

## Historical evidence

- [Original inspected package inventory](REL06_PACKAGE_INVENTORY.md)
- [Exact earlier audit and detailed component decisions](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/LICENSE_AUDIT.md)
- [Dependency register](DEPENDENCIES.md)
- [Third-party notices](../THIRD_PARTY_NOTICES.md)

Historical audit statements describe their own dated snapshot, not a change
to Apache-2.0 or a standing prohibition. Retain those records for traceability.

## Public source visibility review

See [public repository readiness](REL06_PUBLIC_READINESS.md) for the exact historical source objects, actual retained October preview inspection, and the distinction between exposing old history and publishing a reviewed clean source snapshot. Existing publication controls and owner rights review remain in place. No blanket clearance.
