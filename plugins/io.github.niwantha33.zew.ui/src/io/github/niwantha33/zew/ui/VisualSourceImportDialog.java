// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualSourceImporter;
import io.github.niwantha33.zew.core.VisualSourceImporter.Source;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;

/** Read-only source discovery and review; no source files are edited. */
final class VisualSourceImportDialog extends TitleAreaDialog {
    private final VisualSourceImporter.Result result;
    private static final int MAX_BYTES = 2_000_000, MAX_ENTRIES = 10_000;
    private static final Set<String> EXCLUDED = Set.of("build", "out", "zephyr-sdk", "modules", "zew-system-generated");

    VisualSourceImportDialog(Shell shell, VisualSourceImporter.Result result) {
        super(shell);
        this.result = result;
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }
    @Override protected Control createDialogArea(Composite parent) {
        setTitle("Review discovered architecture");
        setMessage("OK imports lexical candidates into the empty design; Cancel leaves it unchanged.");
        Composite area = (Composite) super.createDialogArea(parent);
        Text text = new Text(area, SWT.BORDER | SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = 800; data.heightHint = 480;
        text.setLayoutData(data);
        StringBuilder report = new StringBuilder("Discovered ").append(result.model().nodes().size())
                .append(" blocks and ").append(result.model().links().size()).append(" candidate operations.\n\nLIMITATIONS\n");
        for (String s : result.limitations()) report.append("- ").append(s).append('\n');
        report.append("\nDECLARATIONS\n");
        for (var n : result.model().nodes()) {
            var evidence = result.model().sourceEvidence(n.id()).orElseThrow();
            report.append(n.kind()).append(' ').append(n.name()).append(" — ").append(evidence.path())
                    .append(':').append(evidence.line()).append(" — ").append(evidence.observation()).append('\n');
        }
        report.append("\nSOURCE OBSERVATIONS\n");
        for (String s : result.observations()) report.append(s).append('\n');
        text.setText(report.toString());
        return area;
    }

    static List<Source> readSources(Path root) throws IOException {
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(root))
            throw new IOException("Select a real source directory, not a symbolic link.");
        List<Source> sources = new ArrayList<>();
        int[] bytes = {0}, entries = {0};
        Files.walkFileTree(root, Set.of(), 12, new SimpleFileVisitor<Path>() {
            private void count() throws IOException {
                if (++entries[0] > MAX_ENTRIES) throw new IOException("Directory entry limit exceeded; choose a smaller source directory.");
            }
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                count();
                String name = dir.getFileName() == null ? "" : dir.getFileName().toString().toLowerCase(Locale.ROOT);
                if (!dir.equals(root) && (name.startsWith(".") || EXCLUDED.contains(name) || name.startsWith("build-")))
                    return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                count();
                if (attrs.isDirectory()) throw new IOException("Directory depth limit exceeded; choose a smaller source directory.");
                if (!attrs.isRegularFile() || Files.isSymbolicLink(path)) return FileVisitResult.CONTINUE;
                String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                if (!name.endsWith(".c") && !name.endsWith(".h")) return FileVisitResult.CONTINUE;
                if (sources.size() >= VisualSourceImporter.MAX_FILES) throw new IOException("Source file limit exceeded.");
                byte[] raw;
                try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                    raw = stream.readNBytes(MAX_BYTES - bytes[0] + 1);
                }
                bytes[0] += raw.length;
                if (bytes[0] > MAX_BYTES) throw new IOException("Source byte limit exceeded; select fewer sources.");
                String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString();
                sources.add(new Source(root.relativize(path).toString().replace('\\', '/'), text));
                return FileVisitResult.CONTINUE;
            }
        });
        return List.copyOf(sources);
    }
}
