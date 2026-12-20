// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

/** Restrict project creation to the environment and board scope actually loaded. */
public final class ProjectEnvironmentSelection {
    private ProjectEnvironmentSelection() {}

    public static final String PROFILE = "zew.qualifiedProfile";
    public static final String RELEASE = "zew.qualifiedRelease";
    public static final String QUALIFIED_STARTER_BOARD = "qemu_x86/atom";

    private static final List<String> IDENTITY = List.of(
            PROFILE, RELEASE, "python", "workspace", "tools.sdk",
            "tools.cmake", "tools.ninja", "tools.git", "tools.compiler", "zew.setupRoot");

    public static boolean supportsBoard(Properties settings, String board) {
        if (board == null || board.isBlank()) return false;
        return settings.getProperty(PROFILE, "").isBlank() || QUALIFIED_STARTER_BOARD.equals(board);
    }

    public static void requireUnchanged(Properties loaded, Properties current) throws IOException {
        if (loaded == null || current == null)
            throw new IOException("Reload boards from the selected environment.");
        for (String key : IDENTITY) {
            if (!Objects.equals(loaded.getProperty(key), current.getProperty(key)))
                throw new IOException("Selected environment changed (" + key + "). Reload its board list.");
        }
    }
}
