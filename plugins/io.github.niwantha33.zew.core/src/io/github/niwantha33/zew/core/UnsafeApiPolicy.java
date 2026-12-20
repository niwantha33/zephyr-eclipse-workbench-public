// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.Map;

/** Versioned, immutable R-03 review policy. No runtime library substitution. */
final class UnsafeApiPolicy {
    static final String VERSION = "1.0";
    record Entry(String risk, String guidance) {}

    static final Map<String, Entry> ENTRIES = Map.ofEntries(
            Map.entry("gets", new Entry("input has no destination capacity argument",
                    "Use fgets with the actual buffer capacity; handle EOF, errors and newline/truncation.")),
            Map.entry("strcpy", new Entry("copy has no destination capacity argument",
                    "Check source length including the terminator against destination byte capacity; use a checked copy or bounded formatting and handle truncation.")),
            Map.entry("strcat", new Entry("append has no destination capacity argument",
                    "Verify existing termination and remaining destination capacity including the terminator before appending.")),
            Map.entry("sprintf", new Entry("formatted output has no destination capacity argument",
                    "Use snprintf with the actual destination capacity; check negative results and results greater than or equal to that capacity.")),
            Map.entry("vsprintf", new Entry("formatted output has no destination capacity argument",
                    "Use vsnprintf with the actual destination capacity; check negative results and truncation; respect va_list lifetime.")),
            Map.entry("atoi", new Entry("integer conversion cannot reliably report invalid input or range errors",
                    "Use strtol with end-pointer, errno and destination-type range checks; reject unexpected trailing input.")),
            Map.entry("atol", new Entry("integer conversion cannot reliably report invalid input or range errors",
                    "Use strtol with end-pointer and errno checks; validate the accepted syntax and range.")),
            Map.entry("atoll", new Entry("integer conversion cannot reliably report invalid input or range errors",
                    "Use strtoll with end-pointer and errno checks; validate the accepted syntax and range.")),
            Map.entry("strtok", new Entry("tokenizer uses hidden state that can interfere with other calls",
                    "Use explicit per-parser state, or strtok_r where supported; verify input mutability, lifetime and concurrent use.")));

    private UnsafeApiPolicy() {}
}
