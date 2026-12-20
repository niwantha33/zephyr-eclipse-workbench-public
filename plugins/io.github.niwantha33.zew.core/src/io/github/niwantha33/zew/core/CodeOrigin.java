// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

/**
 * How a line of code arrived in the file, as observed by the IDE while it
 * was written. This is provenance, not a guess: the IDE records what it
 * saw happen. Anything without a record is {@link #UNKNOWN} — never
 * inferred from how the code looks.
 */
public enum CodeOrigin {
    /** Typed by hand in the editor. */
    TYPED("typed"),
    /** Pasted in as a block (a multi-line insert in one edit). */
    PASTED("pasted"),
    /** Inserted by an AI assistant and accepted by the developer. */
    AI_ACCEPTED("AI-written"),
    /** No write-time record exists. Never means "AI-written" — it means unknown. */
    UNKNOWN("unknown origin");

    private final String label;

    CodeOrigin(String label) {
        this.label = label;
    }

    /** Short label for display, e.g. "AI-written" or "unknown origin". */
    public String label() {
        return label;
    }

    /** Parse a stored origin name; anything unrecognised is UNKNOWN, never an error. */
    public static CodeOrigin fromStored(String name) {
        if (name == null) return UNKNOWN;
        try {
            return CodeOrigin.valueOf(name.trim().toUpperCase());
        } catch (IllegalArgumentException unknown) {
            return UNKNOWN;
        }
    }
}
