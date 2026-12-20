// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core.tests;

import io.github.niwantha33.zew.core.VisualSystemGenerator;
import io.github.niwantha33.zew.core.VisualSystemRegenerator;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class VisualSystemRegeneratorTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static Node add(VisualSystemModel model, String name, int priority) {
        Node node = model.add(Kind.THREAD, name, 0, 0);
        model.configureThread(node.id(), new ThreadSettings(priority, Activation.PERIODIC, 1000, 1000, 100, 512));
        return node;
    }
    private static String source(Node n) {
        return "user_thread_" + n.id().toString().replace("-", "") + ".c";
    }
    private Path export(VisualSystemModel model) throws IOException {
        Path root = temp.newFolder().toPath();
        for (var entry : VisualSystemGenerator.generate(model).files().entrySet())
            Files.writeString(root.resolve(entry.getKey()), entry.getValue());
        Files.writeString(root.resolve("design.zewsystem"), model.serialize());
        return root;
    }
    @Test public void renameAddAndRemovePreserveUserSourcesAndBackup() throws IOException {
        var model = new VisualSystemModel();
        Node old = add(model, "Sensor", 0);
        Node removed = add(model, "OldTask", 1);
        Path root = export(model);
        String previous = Files.readString(root.resolve("design.zewsystem"));
        Files.writeString(root.resolve(source(old)), "/* my edited source */");
        Files.writeString(root.resolve(source(removed)), "/* retired code */");
        Files.writeString(root.resolve("main.c"), "/* my main */");
        Files.writeString(root.resolve("extra.c"), "/* custom */");
        model.rename(old.id(), "SensorRenamed");
        model.remove(removed.id());
        Node added = add(model, "NewTask", 1);
        var plan = VisualSystemRegenerator.plan(root, model);
        assertTrue(plan.additions().containsKey(source(added)));
        assertTrue(plan.retainedRemovedSources().contains(source(removed)));
        Path backup = VisualSystemRegenerator.apply(plan, model);
        assertEquals(previous, Files.readString(backup.resolve("design.zewsystem")));
        assertEquals(model.serialize(), Files.readString(root.resolve("design.zewsystem")));
        assertEquals("/* my edited source */", Files.readString(root.resolve(source(old))));
        assertEquals("/* retired code */", Files.readString(root.resolve(source(removed))));
        assertEquals("/* my main */", Files.readString(root.resolve("main.c")));
        assertEquals("/* custom */", Files.readString(root.resolve("extra.c")));
        assertTrue(Files.isRegularFile(root.resolve(source(added))));
        assertFalse(Files.readString(root.resolve("CMakeLists.txt")).contains(source(removed)));
    }
    @Test public void refusesModifiedManagedFileAndStalePlan() throws IOException {
        var model = new VisualSystemModel();
        Node old = add(model, "Sensor", 0);
        Path root = export(model);
        model.rename(old.id(), "Renamed");
        var plan = VisualSystemRegenerator.plan(root, model);
        Files.writeString(root.resolve("zew_names.h"), "/* custom header */");
        assertThrows(IOException.class, () -> VisualSystemRegenerator.apply(plan, model));
        assertEquals("/* custom header */", Files.readString(root.resolve("zew_names.h")));
        assertThrows(IOException.class, () -> VisualSystemRegenerator.plan(root, model));
    }
    @Test public void refusesExistingNewSourceCollision() throws IOException {
        var model = new VisualSystemModel();
        add(model, "Sensor", 0);
        Path root = export(model);
        Node added = add(model, "NewTask", 1);
        Files.writeString(root.resolve(source(added)), "/* keep me */");
        assertThrows(IOException.class, () -> VisualSystemRegenerator.plan(root, model));
        assertEquals("/* keep me */", Files.readString(root.resolve(source(added))));
    }
}
