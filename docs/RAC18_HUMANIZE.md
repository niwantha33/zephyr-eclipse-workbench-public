<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-18 — Humanize coaching transforms

Status: first implementation for owner review. This is not a qualification,
release approval, authorship classifier, or merge/flash authorization.

## Direction

AI writes code, the IDE coaches it into human quality, and the human
understands and owns it. Humanize does not fight AI code and does not
disguise where code came from. It turns selected rule findings into a
preview the human can accept or reject one change at a time.

## First step

The **Humanize AI-Written Code** command is available from Advanced
Diagnostics and Quick Access for a saved C/C++ file in a Zephyr project.
It reuses the existing rule scan and write-time provenance.

Only lines recorded as `AI_ACCEPTED` can be transformed. Unknown, typed
and pasted lines are left alone; provenance is never guessed from style.

Three deterministic transforms are implemented:

- **HP-03 magic numbers:** extract the literal into a
  `HUMANIZE_TODO_VALUE_<value>` named-constant placeholder with a
  `TODO(why)` note. The placeholder is deliberately obvious: the human
  must rename it to say what the value means and why it was chosen.
- **HP-04 why-comments:** insert a `TODO(why)` placeholder above the
  AI-written line for the human to replace with the real reason.
- **REL-01 return checks:** capture a discarded fallible return value
  into a `HUMANIZE_TODO_TYPE humanize_todo_ret_<line>` placeholder with a
  `TODO(why)` check skeleton. The real return type and the failure
  handling are never invented, so the skeleton deliberately does not
  compile until the human supplies both. The finding decides the call can
  fail; the transform only re-verifies the bare-statement shape, so a
  stale finding on an already-checked call proposes nothing.

No model or network call is made. Dead code is not removed: HP-05 compiler
evidence is a reason to review, not permission to delete. HP-02 renames are
not offered: a text scan cannot prove a rename is local and safe against
scope, shadowing, macros and other files. HP-01 and HP-06 restructuring is
not safely mechanical. Other rules are reported by the scan but are not
automatically rewritten in this step.

## Preview, provenance and sign-off

Proposing a plan writes nothing. The native preview lists each change with
a checkbox and a before/after preview. Only ticked changes are applied,
and the saved file is re-read before writing so a stale preview fails
closed instead of overwriting newer work.

Inserted define/comment lines are recorded as AI-written with source
`humanize`; replaced lines keep their AI-written range. Humanize never
reclassifies code as typed. Because the content changes, an earlier
sign-off for the affected range goes stale by design and the explain-back
sign-off is still required.

## Bounds and limits

- Saved-file input uses the existing 256 KiB rule-check bound.
- At most 50 changes are proposed for one preview.
- Oversized content, missing provenance and out-of-range findings produce
  no proposal.
- The transform is a bounded text scan, not a C parser. It reuses the
  rule engine's comment/string cleaning, but complex macros and unusual
  formatting still need human review in the preview.
- The team pattern library is RAC-19 (`docs/RAC19_TEAM_PATTERNS.md`):
  the brief teaches an assistant the team's style before it writes,
  and Humanize fixes what still does not match. Richer rewrites and
  editor quick-fix markers are later work. They must keep the same
  preview, provenance and sign-off rules.

## Verification boundary

Core transform behaviour is covered by `CodeHumanizeTests` in
`scripts/test_core.py`. Installed-Eclipse behaviour, exact-head CI,
Maven/Tycho packaging and real-hardware results are separate evidence and
are not claimed by the core tests.
