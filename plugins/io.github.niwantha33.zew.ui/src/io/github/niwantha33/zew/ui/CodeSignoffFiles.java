// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeSignoff;
import io.github.niwantha33.zew.core.CodeSignoffStore;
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
 * Bounded reads and writes of the per-project sign-off sidecar
 * ({@code .zew-signoff}). The sidecar is data, never source: it lives
 * in the project root next to {@code .zew-rules} and
 * {@code .zew-provenance}, it is never a source file, and deleting it
 * only turns every sign-off back to unsigned.
 *
 * <p>Fail closed, like the rest of the checker: a missing, unreadable
 * or corrupt sidecar reads as an empty store; a failed write is
 * ignored. Nothing here ever throws to its callers, and nothing ever
 * writes to a source file.</p>
 */
public final class CodeSignoffFiles {
    private CodeSignoffFiles() {}

    /** The sign-offs recorded for one file, or empty ones when nothing is recorded. */
    public static CodeSignoff signoffFor(IFile file) {
        if (file == null) return CodeSignoff.empty();
        return loadStore(file.getProject())
                .forFile(file.getProjectRelativePath().toPortableString());
    }

    /** The whole project's store, or empty when the sidecar is missing or unusable. */
    public static CodeSignoffStore loadStore(IProject project) {
        try {
            if (project == null || !project.isAccessible()) return new CodeSignoffStore();
            IFile sidecar = project.getFile(CodeSignoffStore.FILE_NAME);
            if (!sidecar.exists() || !sidecar.isAccessible()) return new CodeSignoffStore();
            try (InputStream in = sidecar.getContents()) {
                byte[] bytes = readBounded(in, CodeSignoffStore.MAX_BYTES);
                if (bytes.length > CodeSignoffStore.MAX_BYTES) return new CodeSignoffStore();
                return CodeSignoffStore.parse(
                        new String(bytes, StandardCharsets.UTF_8)).store();
            }
        } catch (Exception unreadable) {
            return new CodeSignoffStore();
        }
    }

    /** Write one file's sign-offs into the project's sidecar. Never throws. */
    public static void saveFile(IProject project, String relativePath, CodeSignoff signoff) {
        if (project == null || !project.isAccessible() || relativePath == null) return;
        try {
            CodeSignoffStore store = loadStore(project);
            store.put(relativePath, signoff);
            saveStore(project, store);
        } catch (Exception ignored) {
            // A failed write loses sign-offs, never source. The next sign-off retries.
        }
    }

    private static void saveStore(IProject project, CodeSignoffStore store)
            throws CoreException, IOException {
        IFile sidecar = project.getFile(CodeSignoffStore.FILE_NAME);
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
