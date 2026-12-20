// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeRuleConfig;
import io.github.niwantha33.zew.core.CodeRuleConfigLoader;
import io.github.niwantha33.zew.core.CodeRuleEngine;
import io.github.niwantha33.zew.core.CodeRuleRegistry;
import io.github.niwantha33.zew.core.CodeTeamPatterns;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceVisitor;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;

/**
 * Shared saved-file checking used by the Scan command and the save hook.
 * Reads saved content only — never unsaved editor text, never the network,
 * never a guessed board. The engine never writes to source files; only
 * problem markers are published. All inputs are bounded: oversized files
 * and configs are skipped instead of read without limit, and a project
 * scan stops after {@link CodeRuleMarkers#MAX_PROJECT_FILES} files.
 */
public final class CodeRuleCheck {
    private static final String CONFIG_FILE = ".zew-rules";
    private static final int MAX_CONFIG_BYTES = 64 * 1024;
    private static final int READ_CHUNK = 8192;

    private CodeRuleCheck() {}

    /** A project is in scope when it is open and carries the Zephyr nature. Fail closed. */
    public static boolean isZephyrProject(IProject project) {
        try {
            return project != null && project.isOpen()
                    && project.hasNature(ZephyrProjectNature.ID);
        } catch (CoreException unavailable) {
            return false;
        }
    }

    /**
     * Project config, or pack defaults when the project has no .zew-rules
     * file or it cannot be read. Never throws: a bad config must never
     * break a check, and the loader already warns instead of failing.
     */
    public static CodeRuleConfig configFor(IProject project) {
        try {
            if (project == null || !project.isAccessible()) return CodeRuleConfig.defaults();
            IFile config = project.getFile(CONFIG_FILE);
            if (!config.exists() || !config.isAccessible()) return CodeRuleConfig.defaults();
            try (InputStream in = config.getContents()) {
                byte[] bytes = readBounded(in, MAX_CONFIG_BYTES);
                if (bytes.length > MAX_CONFIG_BYTES) return CodeRuleConfig.defaults();
                return CodeRuleConfigLoader.load(new String(bytes, StandardCharsets.UTF_8));
            }
        } catch (Exception unreadable) {
            return CodeRuleConfig.defaults();
        }
    }

    /**
     * Team pattern library from the project's .zew-patterns sidecar, or
     * an empty library when the project has none or it cannot be read.
     * Never throws, like {@link #configFor}: a bad pattern file must
     * never break a check, and the loader warns instead of failing.
     */
    public static CodeTeamPatterns patternsFor(IProject project) {
        try {
            if (project == null || !project.isAccessible()) return CodeTeamPatterns.empty();
            IFile patterns = project.getFile(CodeTeamPatterns.FILE_NAME);
            if (!patterns.exists() || !patterns.isAccessible()) {
                return CodeTeamPatterns.empty();
            }
            try (InputStream in = patterns.getContents()) {
                byte[] bytes = readBounded(in, MAX_CONFIG_BYTES);
                if (bytes.length > MAX_CONFIG_BYTES) return CodeTeamPatterns.empty();
                return CodeTeamPatterns.load(new String(bytes, StandardCharsets.UTF_8));
            }
        } catch (Exception unreadable) {
            return CodeTeamPatterns.empty();
        }
    }

    /** Check one saved file with its project config and its write-time provenance. */
    public static CodeRuleEngine.Report checkFile(IFile file) throws IOException, CoreException {
        String content = readSavedContent(file);
        String name = file.getProjectRelativePath().toPortableString();
        return CodeRuleEngine.check(name, content, configFor(file.getProject()),
                CodeRuleRegistry.v1(), CodeProvenanceFiles.provenanceFor(file));
    }

    /** Saved file content as UTF-8 text. Refuses oversized files instead of truncating them. */
    public static String readSavedContent(IFile file) throws IOException, CoreException {
        try (InputStream in = file.getContents()) {
            byte[] bytes = readBounded(in, CodeRuleMarkers.MAX_FILE_BYTES);
            if (CodeRuleMarkers.tooLarge(bytes.length)) {
                throw new IOException("File is over the " + CodeRuleMarkers.MAX_FILE_BYTES
                        + " byte check limit: " + file.getProjectRelativePath());
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    /** Publish a report's markers on its file. */
    public static void publish(IFile file, CodeRuleEngine.Report report,
                               IProgressMonitor monitor) throws CoreException {
        CodeRuleProblems.replace(file, report, monitor);
    }

    /**
     * C/C++ source files in a project, in traversal order, bounded. Skips
     * build output, derived files and anything over the size limit is left
     * to the per-file check to refuse.
     */
    public static List<IFile> collectSourceFiles(IProject project,
                                                 IProgressMonitor monitor) throws CoreException {
        var files = new ArrayList<IFile>();
        if (project == null || !project.isAccessible()) return files;
        project.accept((IResourceVisitor) resource -> {
            if (monitor.isCanceled() || files.size() >= CodeRuleMarkers.MAX_PROJECT_FILES) return false;
            if (resource.getType() == IResource.FOLDER && "build".equals(resource.getName())) return false;
            if (resource instanceof IFile file && CodeRuleMarkers.isSourceFile(file.getName())
                    && !file.isDerived()) {
                files.add(file);
            }
            return true;
        }, IResource.DEPTH_INFINITE, false);
        return List.copyOf(files);
    }

    /** Read at most limit + 1 bytes, so a huge file is detected without being loaded. */
    private static byte[] readBounded(InputStream in, int limit) throws IOException {
        var out = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_CHUNK];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
            if (out.size() > limit) break;
        }
        return out.toByteArray();
    }
}
