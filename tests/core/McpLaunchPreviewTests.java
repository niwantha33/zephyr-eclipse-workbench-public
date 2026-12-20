// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class McpLaunchPreviewTests {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("zew mcp ");
        try {
            Path python = Files.writeString(root.resolve("python.exe"), "fixture");
            Path cli = Files.writeString(root.resolve("zew.py"), "fixture");
            Files.createDirectory(root.resolve("zew_evidence"));
            Files.writeString(root.resolve("zew_evidence/mcp_stdio.py"), "fixture");
            Path bundle = Files.writeString(root.resolve("reviewed snapshot.zip"), "fixture");
            String hash = "a".repeat(64);
            reject(() -> McpLaunchPreview.create(python, cli, bundle, hash, false));
            reject(() -> McpLaunchPreview.create(python, cli, bundle, "bad", true));
            reject(() -> McpLaunchPreview.create(Path.of("python"), cli, bundle, hash, true));
            String preview = McpLaunchPreview.create(python, cli, bundle, hash, true);
            check(preview.contains("\"--expected-graph-sha256\"") && preview.contains(hash),
                    "graph pin required");
            check(preview.contains("\"--allow-client-read\""), "explicit authorization");
            check(preview.contains("\"-I\"") && preview.contains("\"-X\""), "isolated interpreter");
            check(preview.contains(bundle.toString().replace("\\", "\\\\")), "escaped path with spaces");
            check(preview.equals(McpLaunchPreview.create(python, cli, bundle, hash, true)),
                    "deterministic preview");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList())
                    Files.deleteIfExists(path);
            }
        }
        System.out.println("McpLaunchPreviewTests passed");
    }
    private static void reject(Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Expected refusal");
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
