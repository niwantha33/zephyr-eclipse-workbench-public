<!-- SPDX-License-Identifier: Apache-2.0 -->
# Safe migration copy and rollback (issue #128)

1. Snapshot the original application and preserve production firmware and its Git revision.
2. Install a separate **ready** candidate environment. A source-only candidate (even with SDK provisioned) is not ready.
3. In Project Environment Manager select Preview Upgrade to inspect differences, then Create Migration Copy. Select a new application directory outside both setups and the original project. Confirm execution of trusted candidate tools.
4. The helper verifies the original lock and frozen manifest, probes the candidate separately and exclusively creates the copy of fingerprinted application files and a new lock. No original build output or Git history is copied; original application and setup binding are untouched.
5. Import the copy explicitly, select the candidate environment and run a pristine build, then run relevant tests and physical checks. The migration-copy result is unbuilt and unpromoted. Do not treat a new lock as a successful build.
6. Roll back by reopening the untouched original project and its original setup. Keep both projects, source locks and production outputs until independent review. No in-place promotion, destructive rollback or automatic rewrite is performed.

An interrupted copy may leave an incomplete destination; inspect it and choose a new empty directory. Do not attach a partial copy. This is a safe-copy UI and destination preflight improvement, not validation of actual cross-version builds or a complete promotion workflow. G0 remains open.

## Build Migration Trial

The Environment Manager can explicitly create and compile a fresh migration copy using a separate ready managed Windows candidate. It requires a separate SDK/setup, the original matching lock, explicit trust of the selected tools and application, and a new destination. The trial invokes West with a pristine build and the candidate's selected tool environment. It records hashes and byte counts of ELF, generated Kconfig and Devicetree outputs in `.zew-build/migration-trial.json` and retains `migration-trial.log`. A failed build leaves incomplete local evidence; never promote an incomplete copy. No automatic promotion, flash, debug, network sandbox or new SDK compatibility is asserted. To roll back, return to the untouched original application and environment. Real alternate-release setup provisioning, cross-version native qualification and physical evidence remain separate acceptance tasks.
