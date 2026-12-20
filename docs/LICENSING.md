<!-- SPDX-License-Identifier: Apache-2.0 -->
# Open-source licensing

Zephyr Eclipse Workbench is a free, community-developed IDE. We want everyone
to use, study, modify, share and redistribute it, at home, in education or at
work. The project has no paid edition, subscription or mandatory proprietary
software dependency. This is a project commitment to provide the IDE free of
charge, not a restriction on what recipients may do under open-source licences.

## What you may do

Our original code, documentation and templates are available under
[Apache-2.0](../LICENSE), except where a specific file notice identifies other
terms. Apache-2.0 allows source and binary distribution, modifications, forks,
commercial use and paid downstream services, subject to its conditions.
Previously granted rights remain in force. Repository visibility and our own
release process do not add restrictions to those rights.

Third-party components retain their original licences. Open-source licences
grant permission to redistribute when their conditions are met; normally no
separate permission from every upstream author is needed.

## Practical dependency guide

| Component or licence | What to do when sharing it |
|---|---|
| Apache-2.0 | Include the licence, retain applicable attribution/NOTICE and mark changes as required |
| MIT, BSD, ISC, PSF and similar terms | Keep the exact required copyright, licence and disclaimer text |
| Eclipse / CDT / EPL | Preserve the applicable licence and notices; make covered source available as required when distributing covered binaries |
| GPL / LGPL tools and libraries | Retain their rights and satisfy the particular licence's source and other distribution obligations if included; assess combined works and applicable exceptions |
| Zephyr and vendor HALs | Keep each component's own licence, including exceptions; evaluate the actual firmware when sharing it |
| Unclear or proprietary material | Resolve the specific issue, omit it, or replace it with an independently authored or properly licensed alternative |

Running an upstream compiler, debugger or other separate tool does not by
itself relicense the independent program it processes. Linked runtime code,
copied templates and combined libraries need their own assessment. A freely
downloadable binary is not necessarily open source.

## How we work

- Prefer established open-source dependencies, pinned upstream versions and
  existing package managers (p2, West and Python). Record their origin and licence.
- Keep the Workbench feature, plug-ins and CLI lightweight. Upstream tools
  installed separately are not part of our package; don't impose needless
  repackaging or corresponding-source work on components we don't distribute.
- When we actually ship upstream code or binaries, include the applicable
  licence/notice material and meet any source-delivery requirements.
- Respect the real author and employer/contributor rights. If we cannot establish
  the rights to a particular copied asset, remove or replace it.
- Prefer open-source build and debug workflows. Existing optional user-selected
  proprietary tools are outside the open-source core; they are not bundled or
  approved as a mandatory dependency. Hardware/driver/OS costs and terms are separate.
- Review changes in dependencies, packaging and actual licence obligations,
  not every unchanged dependency from scratch on every commit.

## Sharing a project release

Follow the short [release checklist](LICENSE_AUDIT.md) and maintain
[third-party notices](../THIRD_PARTY_NOTICES.md) and the
[dependency register](DEPENDENCIES.md). A review helps us comply; it is not a
new licence grant or a requirement imposed on downstream recipients.
The current temporary publication hold is a maintainer-controlled precaution.
It stays in place until the maintainer explicitly approves reopening and the
relevant release checks are met. G0 and existing engineering gates are separate.

## References

- [Open Source Definition](https://opensource.org/osd)
- [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0)
- [EPL-2.0](https://www.eclipse.org/legal/epl-2.0/)
- [GNU licence FAQ](https://www.gnu.org/licenses/gpl-faq.html)
- [Zephyr licensing](https://docs.zephyrproject.org/latest/LICENSING.html)

See [community project direction](REL06_LICENCE_DECISION.md). This replaces
earlier commercial/restricted-edition discussion; the historical policy is
available in [Git history](https://github.com/niwantha33/zephyr-eclipse-workbench/blob/6dd02301e5b62ce0cbb90b79004dbc5d0296ab76/docs/LICENSING.md).
