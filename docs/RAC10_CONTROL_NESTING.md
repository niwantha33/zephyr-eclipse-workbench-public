<!-- SPDX-License-Identifier: Apache-2.0 -->
# RAC-10 — HP-06 keep nesting shallow

Advisory lexical review of recognized braced control constructs inside
simple free functions. Counts nested if/for/while/switch/catch and
else/do/try bodies rather than raw brace depth. Sibling else-if branches
do not add artificial depth. Plain scopes and initializer braces do not
increase the metric. One finding per function at the deepest recognized
control statement if the configured limit is exceeded.

The shared CodeFunctionStructure recognizer reuses the HP-01 tokenization,
delimiter matching and function scope. Comments and ordinary literals
are blanked before tokenization. This is not a full C/C++ parser.
Unbraced control nesting, macros, conditional preprocessing, classes,
namespaces, lambdas and complex declarators are not fully assessed.
Malformed delimiters, unsupported lexical forms and oversized files
are skipped by the existing bounded recognizer. Reported nesting is
a lexical indicator, not an exact semantic metric or proof of coverage.

## Project readability profile

Optional top-level settings in .zew-rules version 1:

```yaml
hp06-max-nesting: 3
hp01-max-code-lines: 40
hp01-max-decision-score: 10
```

Defaults are engineering choices, not Zephyr requirements.
Valid ranges: nesting 1..16, code lines 1..1000, decision score 1..100.
Invalid values warn and retain the previous valid value or default.
Repeated valid values use the last valid value. Existing configuration
constructors, severity overrides and off lists remain compatible.
HP-01 and HP-06 retain distinct metrics and findings. Review guard
clauses and cohesive helpers while preserving timing, cleanup and
behavior. No automated refactoring or authorship inference.

Trust boundary: untrusted source/config; bounded input, iterative
delimiter pairing and nesting stack, no code execution, dependencies,
network access or user-source writes. No change to release/sign-off gates.
Regression cases cover thresholds, else-if, mixed control constructs,
comments/literals, initializers, unsupported input and config validation.
Full local build blocked by GitHub DNS in the execution environment;
local compile and exact-head CI not verified. Native Eclipse and
hardware qualification remain outstanding. Rollback: revert RAC-10
commit. Independent owner review required.
