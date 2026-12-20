// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.ProjectEnvironmentSelection;
import java.io.IOException;
import java.util.Properties;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectEnvironmentSelectionTest {
    private static Properties settings(String root) {
        Properties p = new Properties();
        p.setProperty("workspace", root + "/workspace");
        p.setProperty("python", root + "/python/python.exe");
        p.setProperty("tools.sdk", root + "/sdk");
        return p;
    }
    @Test public void managedStarterAndAlternateReleaseHaveDifferentBoardScopes() {
        Properties starter = settings("C:/Tools/Zephyr_4_4");
        Properties alternate = settings("C:/Tools/Zephyr_4_5");
        alternate.setProperty(ProjectEnvironmentSelection.PROFILE, "a".repeat(64));
        alternate.setProperty(ProjectEnvironmentSelection.RELEASE, "v4.5.0");
        assertTrue(ProjectEnvironmentSelection.supportsBoard(starter, "nucleo_f446re"));
        assertTrue(ProjectEnvironmentSelection.supportsBoard(alternate, "qemu_x86/atom"));
        assertFalse(ProjectEnvironmentSelection.supportsBoard(alternate, "nucleo_f446re"));
        assertFalse(ProjectEnvironmentSelection.supportsBoard(alternate, "qemu_x86"));
        assertFalse(ProjectEnvironmentSelection.supportsBoard(starter, ""));
        assertThrows(IOException.class, () -> ProjectEnvironmentSelection.requireUnchanged(starter, alternate));
        assertEquals("C:/Tools/Zephyr_4_4/sdk", starter.getProperty("tools.sdk"));
    }
    @Test public void changedProfileAndToolsRequireReloadEvenAtSameRoot() throws Exception {
        Properties loaded = settings("C:/Tools/Zephyr_4_5");
        loaded.setProperty(ProjectEnvironmentSelection.PROFILE, "a".repeat(64));
        Properties current = (Properties) loaded.clone();
        ProjectEnvironmentSelection.requireUnchanged(loaded, current);
        current.setProperty(ProjectEnvironmentSelection.PROFILE, "b".repeat(64));
        assertThrows(IOException.class, () -> ProjectEnvironmentSelection.requireUnchanged(loaded, current));
        current.setProperty(ProjectEnvironmentSelection.PROFILE, "a".repeat(64));
        current.setProperty("python", "C:/Tools/Zephyr_4_4/python/python.exe");
        assertThrows(IOException.class, () -> ProjectEnvironmentSelection.requireUnchanged(loaded, current));
        assertThrows(IOException.class, () -> ProjectEnvironmentSelection.requireUnchanged(null, current));
    }
}
