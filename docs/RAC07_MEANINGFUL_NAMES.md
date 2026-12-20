<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-07 — HP-02 meaningful names

Advisory source review of a deliberately small list of placeholder-like
lowercase names (foo/bar/baz, var/func, dummy, etc., including numbered
forms and numbered tmp/temp/data/value). Names such as i, x, ret, len,
buf, reg, ADC and meaningful compound names are not flagged by default.
These are review prompts, not proof of unclear design or AI authorship.
Domain conventions may justify a name. Do not automatically rename
symbols, change ABI or alter user code.

The rule recognizes simple declaration prefixes on a line for built-in
and selected embedded fixed-width types, including pointers, and simple
function definitions with an opening brace on the signature line or next
nonblank line. Prototypes and ordinary references are not classified.
It is not a semantic parser; multi-declarators, arbitrary typedefs,
function parameters, complex C++ declarations, macros, and declarations
later on the same line are not comprehensively recognized. Conditional
preprocessor regions (including guarded headers) are not evaluated.
Unsupported lexical constructs, malformed conditional nesting, oversized
files and lines are skipped. A clean result is not proof of naming quality.

## Project vocabulary and explicit scope

Add optional sections to the existing .zew-rules version 1 format:

```yaml
hp02-allow:
  - temp1
hp02-exclude:
  - generated
  - third_party/vendor
```

Names are exact, case-sensitive identifiers, at most 64 characters.
Directory exclusions are exact project-relative prefixes using forward
slashes, at most 256 characters; no absolute paths, traversal, or
wildcards. Each list has a 128-entry limit. Invalid entries warn and
are ignored. Existing severity/off configuration remains available.
These exceptions affect HP-02 only, not reliability or other rules.
The existing derived/build filtering remains unchanged.
Project owners should explicitly list the generated/upstream directories
they intend to exclude; no source provenance is inferred from paths.
Strict policy hash and exception review remain RAC-14/15 work.

Trust boundary: untrusted source and config; bounded text scanning,
exact match exceptions, no network, source execution, dependencies or
user-source writes. Regression fixtures cover placeholder declarations,
normal embedded names, excluded scope, invalid config, limits and other
rules remaining active. Full CI/native UI qualification pending.
Rollback: revert RAC-07 commit. Existing security and release gates unchanged.
