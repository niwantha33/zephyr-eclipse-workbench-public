// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeProvenance;
import io.github.niwantha33.zew.core.CodeProvenanceStore;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;

/**
 * Bounded reads and writes of the per-project provenance sidecar
 * ({@code .zew-provenance}). The sidecar is data, never source: it lives
 * in the project root next to {@code .zew-rules}, it is never a source
 * file, and deleting it only turns provenance back to UNKNOWN.
 *
 * <p>Fail closed, like the rest of the checker: a missing, unreadable or
 * corrupt sidecar reads as an empty store; a failed write is ignored.
 * Nothing here ever throws to its callers, and nothing ever writes to a
 * source file.</p>
 */
public final class CodeProvenanceFiles {
    private CodeProvenanceFiles() {}

    /** The provenance recorded for one file, or empty when nothing is recorded. */
    public static CodeProvenance provenanceFor(IFile file) {
        if (file == null) return CodeProvenance.empty();
        return loadStore(file.getProject())
                .forFile(file.getProjectRelativePath().toPortableString());
    }

    /** The whole project's store, or empty when the sidecar is missing or unusable. */
    public static CodeProvenanceStore loadStore(IProject project) {
        try {
            if (project == null || !project.isAccessible()) return new CodeProvenanceStore();
            IFile sidecar = project.getFile(CodeProvenanceStore.FILE_NAME);
            if (!sidecar.exists() || !sidecar.isAccessible()) return new CodeProvenanceStore();
            try (InputStream in = sidecar.getContents()) {
                byte[] bytes = readBounded(in, CodeProvenanceStore.MAX_BYTES);
                if (bytes.length > CodeProvenanceStore.MAX_BYTES) return new CodeProvenanceStore();
                return CodeProvenanceStore.parse(
                        new String(bytes, StandardCharsets.UTF_8)).store();
            }
        } catch (Exception unreadable) {
            return new CodeProvenanceStore();
        }
    }

    /** Write one file's provenance into the project's sidecar. Never throws. */
    public static void saveFile(IProject project, String relativePath, CodeProvenance provenance) {
        if (project == null || !project.isAccessible() || relativePath == null) return;
        try {
            CodeProvenanceStore store = loadStore(project);
            store.put(relativePath, provenance);
            saveStore(project, store);
        } catch (Exception ignored) {
            // A failed write loses provenance, never source. The next save retries.
        }
    }

    private static void saveStore(IProject project, CodeProvenanceStore store)
            throws CoreException, IOException {
        IFile sidecar = project.getFile(CodeProvenanceStore.FILE_NAME);
        if (store.isEmpty()) {
            if (sidecar.exists()) sidecar.delete(true, new NullProgressMonitor());
            return;
        }
        byte[] bytes = store.serialize().getBytes(StandardCharsets.UTF_8);
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            if (sidecar.exists()) {
                sidecar.setContents(in, IFile.FORCE, new NullProgressMonitor());
            } else {
                sidecar.create(in, IFile.FORCE, new NullProgressMonitor());
            }
        }
    }

    /** Read at most limit + 1 bytes, so a huge file is detected without being loaded. */
    private static byte[] readBounded(InputStream in, int limit) throws IOException {
        var out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
            if (out.size() > limit) break;
        }
        return out.toByteArray();
    }
}
