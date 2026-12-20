<!-- SPDX-License-Identifier: Apache-2.0 -->
# ECO-S04 — Managed environment and SDK isolation

Managed Windows project helper, build and target launches now use the
selected managed PATH policy, rather than allowing ordinary helper
launches to append the host PATH. Registered release profiles retain
their stricter existing selection and offline checks. Explicit external
(non-managed) installations retain the existing environment behavior.

The Java process environment and Python Windows installer/version-probe
filters now reject inherited Python, pip, Git, West, Zephyr, CMake,
Conda, toolchain, compiler-cache, compiler/include/library and loader
search overrides. Explicit selected values are reapplied; OS state such
as TEMP remains available. The managed Java launch disables ambient Git
system and pip configuration files as well. The version-probe's existing
offline restrictions are retained. This is targeted build-environment
isolation, not a security sandbox or a complete environment allowlist.

Before constructing an isolated Java tool search path, verify that
selected Python, CMake, Ninja, Git, SDK and configured workspace
paths are absolute, normalized and beneath the selected setup root.
Check existing ancestors to reject redirected paths escaping that root,
including SDK host tools and board-specific Python search directories.
Optional missing directories remain supported; file presence and
artifact identity remain the responsibility of existing build/profile
verification. A deliberately selected external DTC remains an explicit
exception to the managed-root restriction. Existing Windows system
directories remain available. These checks cannot prevent changes to
the filesystem after validation.

Regression coverage added to SetupTests, test_setup.py and
test_project_versions.py for cross-installation tool/SDK/workspace
selection, redirected SDK paths where symlinks are supported, mixed-case
foreign compiler and loader variables, selected overrides and external
environment compatibility. Full qualification remains pending: this
environment cannot clone GitHub due to DNS failure. No test pass or
Windows runtime qualification is claimed. No new dependencies, no
automatic migration, no SDK replacement and no changes to release gates.
Rollback: revert ECO-S04.
