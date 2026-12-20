<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-19 — Team pattern library

Status: first implementation for owner review. This is not a
qualification, release approval, authorship classifier, or merge/flash
authorization.

## Direction

AI writes code, the IDE coaches it into human quality, and the human
understands and owns it. Humanize (RAC-18) fixes what does not match
after the code arrives. The team pattern library works before that:
the team writes down how it writes, and the IDE turns that file into a
plain-text brief the human gives to any AI assistant before it writes
code, so the code arrives in the team's style from the start.

## The pattern file

The library is a project sidecar, `.zew-patterns`, in the project root
next to `.zew-rules`, `.zew-provenance` and `.zew-signoff`. It is data,
never source, and the team owns and versions it with the project.

```text
version: 1
team: Sensor team

pattern: check-every-return
kind: error-handling
rule: REL-01
why: A failed transfer nobody checks becomes wrong data.
example: ret = spi_transfer(&ctx); if (ret < 0) { return ret; }
avoid: spi_transfer(&ctx);

pattern: name-the-number
kind: naming
rule: HP-03
why: A named constant says what the value means and why it was chosen.
example: #define SENSOR_POLL_MS 500
avoid: k_sleep(K_MSEC(500));
```

Each pattern has a plain name, a kind (`naming`, `error-handling`,
`comments`, `layout`, `api`, `banned`, `required`), a short `why`, and
the team's own `example` and `avoid` code shapes. The optional
`rule:` line links the pattern to the Responsible AI Code rule that
checks it. A line whose first character is `#` is a comment; `#`
inside an example is kept, so `#define` examples survive whole.

Backward compatibility matches `.zew-rules`: unknown entries, unknown
kinds, unknown or retired rule IDs, newer file versions and malformed
lines only ever produce warnings, never errors, and what is understood
is still applied. A bad pattern (duplicate name, unplain name) is
ignored without refusing the rest of the file. At most 64 patterns are
read, and long fields are shortened with a warning.

## The brief

**Team Pattern Brief** in Advanced Diagnostics and Quick Access shows
the brief built from the project's library, ready to copy. The brief
is deterministic plain text: the same pattern file always produces
the same brief. It lists each pattern with its why, example, avoid
shape and checking rule, and it ends by stating that a human reviews
and signs off every AI-written change.

When the selected file is a C/C++ source file, the existing rule scan
also runs and its findings are read back as broken team patterns, by
rule link only. Patterns without a rule link never appear there:
nothing checks them automatically, and the IDE does not guess.

When a project has no `.zew-patterns` yet, the command shows a small
starter example to copy and edit. Nothing is written for the team.

## Honest limits

- The brief is guidance the human carries. The IDE makes no model or
  network call and does not control external AI tools; an assistant
  can ignore the brief.
- A pattern with no rule link is advice only. Enforcement stays with
  the rule scan, Humanize preview and explain-back sign-off.
- The pattern file is read with the same 64 KiB bound as `.zew-rules`;
  an oversized or unreadable file reads as an empty library.
- Richer rewrites and editor quick-fix markers remain later work and
  must keep the same preview, provenance and sign-off rules.

## Verification boundary

Core loader, brief and mismatch behaviour is covered by
`CodeTeamPatternsTests` in `scripts/test_core.py`. Installed-Eclipse
behaviour, exact-head CI, Maven/Tycho packaging and real-hardware
results are separate evidence and are not claimed by the core tests.
