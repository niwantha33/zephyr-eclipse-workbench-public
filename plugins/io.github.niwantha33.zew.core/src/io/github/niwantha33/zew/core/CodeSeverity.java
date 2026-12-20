// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

/**
 * How strongly a Responsible AI Code rule is enforced. REQUIRED findings
 * block a merge or flash until they are fixed; ADVISORY findings are
 * warnings the developer is expected to fix but that do not block.
 */
public enum CodeSeverity {
    REQUIRED,
    ADVISORY
}
