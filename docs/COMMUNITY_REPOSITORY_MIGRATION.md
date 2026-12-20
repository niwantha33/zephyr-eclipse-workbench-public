<!-- SPDX-License-Identifier: Apache-2.0 -->
# Community repository migration

The original repository remains private. The community repository received the
audited root commit `103260c842e201d7282be91df8f4ee78ead4fd6a` and exact source tree
`2d2a7afec8ab73aed80fcb4e03518856cd2d4569`. The maintainer reported a
Gitleaks 8.30.1 scan with zero findings for that snapshot, not this changed
candidate. No old updates, release assets or tags have been imported.

- Full ordinary PR/main qualification remains enabled. Publisher qualification
  now accepts an authenticated successful missing-ref result (Git exit 2)
  when reserving a version for an initial build. Other query errors fail.
  Existing-channel version ordering remains unchanged.
- The publisher and Pages jobs additionally require the community repository
  identity, public visibility and explicit owner opt-in. The former historical
  release operation remains restricted to the old repository; historical
  inventory runs only there while private.
- Updater transport and newly configured credentials are scoped to the
  community repository. Existing private tokens are not reused. No automatic
  update from the legacy channel is attempted by this new configuration.
- Public-facing README, website links and installation entry points target
  the new repository. A community installer, stable p2 URL and Pages deployment
  are not claimed to exist. Old historical evidence links retain their meaning.
- First actual update publication now supports an independently initialized
  branch after exact-head Linux package/native UI and Windows firmware
  qualification. Both `ZEW_PUBLICATION_APPROVED=true` and the one-time
  `ZEW_FIRST_CHANNEL_APPROVED=true` are required when the branch is absent.
  No placeholder channel, old package or dummy release is created.
  The root commit contains only fresh p2 artifacts; a second commit activates
  the verified manifest. One non-force push creates the branch atomically.
  Remove the first-channel approval variable after successful initialization.
  The installer workflow packages the exact activated immutable bytes into a ZIP,
  verifies full p2 contents and SHA-256, and creates a new version-specific GitHub
  prerelease only after the existing publication gates. Pages is dispatched manually
  from the same qualified main commit after the channel is activated. It deploys
  only four website assets plus the verified p2 site; historical audit documents
  are not separately deployed. The anonymous HTTPS byte check runs after deployment.
  Actual hosted deployment, clean Eclipse URL provisioning and real release evidence
  remain pending. If release creation fails after channel activation, do not overwrite
  the existing version: review the failed run and qualify a new version.
  A failed release operation may leave an exact-source version tag without a
  downloadable release. Do not reuse or force-update that tag.
- Source rights declaration and fresh exact-head Gitleaks/CI remain outstanding.
  Keep G0 open; do not set ZEW_PUBLICATION_APPROVED or change visibility here.

Repository settings (Actions access, branch protection, required checks and
Pages deployment source) must be independently configured and verified by the
maintainer. This PR does not change repository settings or grant permissions.
