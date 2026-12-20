// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeOrigin;
import io.github.niwantha33.zew.core.CodeProvenance;
import io.github.niwantha33.zew.core.CodeProvenanceEdit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.IResourceChangeListener;
import org.eclipse.core.resources.IResourceDelta;
import org.eclipse.core.resources.IResourceDeltaVisitor;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentListener;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IFileEditorInput;
import org.eclipse.ui.IPartListener;
import org.eclipse.ui.IWindowListener;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.texteditor.ITextEditor;

/**
 * Write-time provenance recorder: watches C/C++ editors in Zephyr
 * projects and records how each line arrived — typed, pasted, or
 * accepted from AI. The record lives in memory while editing and in the
 * project's {@code .zew-provenance} sidecar on save. Source files are
 * never modified to store it.
 *
 * <p>How it hooks in: a part listener attaches one document listener
 * per open document (a shared document is attached once — the listener
 * sees every change to it no matter which editor made it). Listeners
 * are never detached on close: the listener holds no strong reference
 * to its document, so a closed editor's document is collected with it,
 * and the weak map forgets it. The save hook persists provenance on
 * save, mirroring the rule save check.</p>
 *
 * <p>What an event means is decided by {@link CodeProvenanceEdit}: a
 * multi-line insert in one event reads as pasted, anything else as
 * typed. An AI acceptance is never inferred from an event — the future
 * assistant declares it through {@link #recordAiAccepted}, which
 * re-marks the range after inserting the text.</p>
 */
public final class CodeProvenanceRecorder implements IPartListener, IResourceChangeListener {
    /** In-memory provenance per file; eldest entries are dropped past the cap. */
    private static final int MAX_SESSION_FILES = 200;

    private static volatile CodeProvenanceRecorder instance;
    private static volatile IWindowListener windowListener;

    private final Object sessionLock = new Object();
    private final Map<IFile, CodeProvenance> session = new LinkedHashMap<>();
    private final Map<IDocument, DocumentListener> attached = new WeakHashMap<>();

    /** Start recording. Safe to call twice; the second call does nothing. */
    static void start() {
        if (instance != null) return;
        var recorder = new CodeProvenanceRecorder();
        instance = recorder;
        try {
            var workbench = PlatformUI.getWorkbench();
            for (IWorkbenchWindow window : workbench.getWorkbenchWindows()) {
                attachToWindow(window, recorder);
            }
            windowListener = new IWindowListener() {
                @Override public void windowActivated(IWorkbenchWindow w) {}
                @Override public void windowDeactivated(IWorkbenchWindow w) {}
                @Override public void windowClosed(IWorkbenchWindow w) {}
                @Override public void windowOpened(IWorkbenchWindow w) {
                    attachToWindow(w, recorder);
                }
            };
            workbench.addWindowListener(windowListener);
            ResourcesPlugin.getWorkspace().addResourceChangeListener(recorder,
                    IResourceChangeEvent.POST_CHANGE);
        } catch (Exception unavailable) {
            instance = null;
        }
    }

    /** Stop recording and drop the listeners. Safe to call when not started. */
    static void stop() {
        CodeProvenanceRecorder recorder = instance;
        instance = null;
        IWindowListener listener = windowListener;
        windowListener = null;
        if (recorder == null) return;
        try {
            ResourcesPlugin.getWorkspace().removeResourceChangeListener(recorder);
            if (listener != null) PlatformUI.getWorkbench().removeWindowListener(listener);
            var workbench = PlatformUI.getWorkbench();
            for (IWorkbenchWindow window : workbench.getWorkbenchWindows()) {
                for (IWorkbenchPage page : window.getPages()) {
                    page.removePartListener(recorder);
                }
            }
        } catch (Exception ignored) {
            // Shutdown is best-effort; listeners die with the workbench.
        }
    }

    /**
     * Declare that lines were accepted from an AI assistant. Call AFTER
     * the text is in the document: the call re-marks the range, overriding
     * the listener's provisional typed/pasted classification. Persists
     * immediately. Never throws. A null file, an empty range, or a
     * recorder that is not started is silently ignored.
     */
    public static void recordAiAccepted(IFile file, int firstLine, int lastLine, String source) {
        CodeProvenanceRecorder recorder = instance;
        if (recorder == null || file == null || firstLine < 1 || lastLine < firstLine) return;
        try {
            CodeProvenance provenance = recorder.sessionFor(file);
            provenance.recordAiAccepted(firstLine, lastLine, source);
            recorder.persist(file, provenance);
            ITextEditor editor = findEditor(file);
            if (editor != null) CodeProvenanceDisplay.refresh(editor, provenance);
        } catch (Exception ignored) {
            // Declaring provenance must never break the assistant that calls it.
        }
    }

    private static void attachToWindow(IWorkbenchWindow window, CodeProvenanceRecorder recorder) {
        if (window == null) return;
        for (IWorkbenchPage page : window.getPages()) {
            page.addPartListener(recorder);
            for (IEditorPart editor : page.getEditors()) {
                recorder.maybeAttach(editor);
            }
        }
    }

    @Override public void partOpened(IWorkbenchPart part) {
        maybeAttach(part);
    }

    @Override public void partActivated(IWorkbenchPart part) {
        maybeAttach(part);
    }

    @Override public void partBroughtToTop(IWorkbenchPart part) {}
    @Override public void partClosed(IWorkbenchPart part) {}
    @Override public void partDeactivated(IWorkbenchPart part) {}

    /** Attach a document listener to a C/C++ editor in a Zephyr project, once per document. */
    private void maybeAttach(IWorkbenchPart part) {
        try {
            if (!(part instanceof ITextEditor editor)) return;
            if (!(editor.getEditorInput() instanceof IFileEditorInput input)) return;
            IFile file = input.getFile();
            if (!CodeRuleMarkers.isSourceFile(file.getName())
                    || !CodeRuleCheck.isZephyrProject(file.getProject())) return;
            IDocument document = editor.getDocumentProvider().getDocument(editor.getEditorInput());
            if (document == null) return;
            synchronized (attached) {
                if (attached.containsKey(document)) return;
                var listener = new DocumentListener(file, editor, this);
                document.addDocumentListener(listener);
                attached.put(document, listener);
            }
            CodeProvenance provenance = sessionFor(file);
            CodeProvenanceDisplay.refresh(editor, provenance);
        } catch (Exception unavailable) {
            // A file that cannot be observed simply has no provenance.
        }
    }

    /** In-memory provenance for a file, loaded from the sidecar on first use. */
    CodeProvenance sessionFor(IFile file) {
        synchronized (sessionLock) {
            CodeProvenance provenance = session.get(file);
            if (provenance == null) {
                provenance = CodeProvenanceFiles.provenanceFor(file);
                if (session.size() >= MAX_SESSION_FILES) {
                    session.remove(session.keySet().iterator().next());
                }
                session.put(file, provenance);
            }
            return provenance;
        }
    }

    /** Persist one file's provenance to the project's sidecar. */
    void persist(IFile file, CodeProvenance provenance) {
        if (file == null || provenance == null) return;
        CodeProvenanceFiles.saveFile(file.getProject(),
                file.getProjectRelativePath().toPortableString(), provenance);
    }

    /** Save hook: persist provenance for saved C/C++ files in Zephyr projects. */
    @Override public void resourceChanged(IResourceChangeEvent event) {
        if (event.getType() != IResourceChangeEvent.POST_CHANGE || event.getDelta() == null) return;
        try {
            event.getDelta().accept((IResourceDeltaVisitor) delta -> {
                IResource resource = delta.getResource();
                if (resource instanceof IFile file
                        && (delta.getKind() == IResourceDelta.ADDED
                                || delta.getKind() == IResourceDelta.CHANGED)
                        && (delta.getFlags() & IResourceDelta.CONTENT) != 0
                        && CodeRuleMarkers.isSourceFile(file.getName())
                        && !file.isDerived()
                        && CodeRuleCheck.isZephyrProject(file.getProject())) {
                    CodeProvenance provenance;
                    synchronized (sessionLock) {
                        provenance = session.get(file);
                    }
                    if (provenance != null) persist(file, provenance);
                }
                return true;
            });
        } catch (CoreException ignored) {
            // A missed save only delays persistence to the next save.
        }
    }

    /** The open editor for a file, or null when it is not open. */
    private static ITextEditor findEditor(IFile file) {
        try {
            for (IWorkbenchWindow window : PlatformUI.getWorkbench().getWorkbenchWindows()) {
                for (IWorkbenchPage page : window.getPages()) {
                    for (IEditorPart editor : page.getEditors()) {
                        if (editor instanceof ITextEditor textEditor
                                && editor.getEditorInput() instanceof IFileEditorInput input
                                && file.equals(input.getFile())) {
                            return textEditor;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // No editor found.
        }
        return null;
    }

    /** One document's listener: captures the pre-change span, then records the change. */
    private static final class DocumentListener implements IDocumentListener {
        private final IFile file;
        private final ITextEditor editor;
        private final CodeProvenanceRecorder recorder;
        private int pendingFirstLine = -1;
        private int pendingReplacedLines;
        private String pendingReplacedText = "";
        private boolean pendingValid;

        DocumentListener(IFile file, ITextEditor editor, CodeProvenanceRecorder recorder) {
            this.file = file;
            this.editor = editor;
            this.recorder = recorder;
        }

        @Override public void documentAboutToBeChanged(DocumentEvent event) {
            pendingValid = false;
            try {
                IDocument document = event.getDocument();
                int offset = event.getOffset();
                int length = event.getLength();
                pendingFirstLine = document.getLineOfOffset(offset) + 1;
                if (length == 0) {
                    pendingReplacedLines = 0;
                    pendingReplacedText = "";
                } else {
                    pendingReplacedLines = document.getLineOfOffset(offset + length - 1)
                            + 1 - pendingFirstLine + 1;
                    pendingReplacedText = document.get(offset, length);
                }
                pendingValid = true;
            } catch (BadLocationException | RuntimeException unreadable) {
                // An event we cannot place is skipped, never allowed to break typing.
            }
        }

        @Override public void documentChanged(DocumentEvent event) {
            if (!pendingValid) return;
            pendingValid = false;
            try {
                var classified = CodeProvenanceEdit.classify(pendingFirstLine,
                        pendingReplacedLines, event.getText(), pendingReplacedText);
                CodeProvenance provenance = recorder.sessionFor(file);
                int touchedLast = Math.max(classified.lastLine(), classified.firstLine());
                boolean hadAi = provenance.hasAiAccepted(
                        classified.firstLine(), touchedLast);
                provenance.applyEdit(classified.firstLine(), classified.lastLine(),
                        classified.newLineCount(), classified.origin(), "");
                if (classified.markTouchedLine()) {
                    provenance.applyEdit(classified.firstLine(), classified.firstLine(), 1,
                            classified.origin(), "");
                }
                if (hadAi) CodeProvenanceDisplay.refresh(editor, provenance);
            } catch (RuntimeException skipped) {
                // Recording must never break editing.
            }
        }
    }
}
