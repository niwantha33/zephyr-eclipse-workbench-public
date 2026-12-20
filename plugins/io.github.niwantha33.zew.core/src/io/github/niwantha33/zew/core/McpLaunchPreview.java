// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Local preview only. Never starts a client or changes client configuration. */
public final class McpLaunchPreview {
    private McpLaunchPreview() {}

    public static String create(Path python, Path cli, Path bundle, String graphHash,
            boolean authorized) {
        if (!authorized) throw new IllegalArgumentException("Explicit disclosure authorization required.");
        validate(python);
        validate(cli);
        validate(bundle);
        if (!"zew.py".equals(cli.getFileName().toString())
                || !Files.isRegularFile(cli.getParent().resolve("zew_evidence/mcp_stdio.py"))
                || !bundle.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip"))
            throw new IllegalArgumentException("Select the trusted Evidence CLI checkout and reviewed ZIP.");
        if (graphHash == null || !graphHash.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Enter the reviewed graph SHA-256.");
        List<String> args = List.of("-I", "-X", "utf8", cli.toString(), "serve", "--mcp",
                "--bundle", bundle.toString(), "--expected-graph-sha256", graphHash,
                "--allow-client-read");
        return "{\n  \"command\": " + quote(python.toString()) + ",\n  \"args\": [\n    "
                + String.join(",\n    ", args.stream().map(McpLaunchPreview::quote).toList())
                + "\n  ]\n}\n";
    }

    private static void validate(Path path) {
        if (path == null || !path.isAbsolute() || Files.isSymbolicLink(path)
                || !Files.isRegularFile(path) || path.toString().length() > 4096
                || path.toString().chars().anyMatch(c -> c < 32 || c == 127))
            throw new IllegalArgumentException("Select an absolute regular local file without control characters.");
    }

    private static String quote(String text) {
        var result = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') result.append('\\').append(c);
            else if (c < 32 || c > 126) result.append(String.format("\\u%04x", (int)c));
            else result.append(c);
        }
        return result.append('"').toString();
    }
}
