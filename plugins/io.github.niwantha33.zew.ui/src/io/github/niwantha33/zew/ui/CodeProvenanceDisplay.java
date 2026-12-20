// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.CodeOrigin;
import io.github.niwantha33.zew.core.CodeProvenance;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.eclipse.jface.text.source.IAnnotationModelExtension;
import org.eclipse.ui.texteditor.IDocumentProvider;
import org.eclipse.ui.texteditor.ITextEditor;

/**
 * Light-touch provenance display: AI-accepted ranges show as info
 * annotations in the editor, with a hover that names the origin and the
 * assistant. Only AI-accepted ranges are annotated — typed and pasted
 * lines are the normal case and need no marking, and unknown lines get
 * no annotation, because an absent record must never look like an
 * accusation.
 *
 * <p>Info annotations are not problem markers: they draw no squiggle in
 * the Problems view and never appear there. The annotation type is the
 * platform's stock info type, so no new extension is needed. Annotations
 * are replaced, never accumulated: the previously shown set for an
 * editor is remembered (weakly, so a closed editor is forgotten) and
 * removed when the ranges change.</p>
 */
public final class CodeProvenanceDisplay {
    /** Stock info annotation type: a subtle marker with a hover, not a problem. */
    public static final String ANNOTATION_TYPE = "org.eclipse.ui.workbench.texteditor.info";

    private static final Map<ITextEditor, Set<Annotation>> SHOWN = new WeakHashMap<>();

    private CodeProvenanceDisplay() {}

    /** Replace an editor's provenance annotations with its current AI-accepted ranges. */
    public static void refresh(ITextEditor editor, CodeProvenance provenance) {
        if (editor == null) return;
        try {
            IDocumentProvider provider = editor.getDocumentProvider();
            if (provider == null) return;
            IDocument document = provider.getDocument(editor.getEditorInput());
            IAnnotationModel model = provider.getAnnotationModel(editor.getEditorInput());
            if (document == null || model == null) return;
            Map<Annotation, Position> next = new LinkedHashMap<>();
            if (provenance != null) {
                for (CodeProvenance.Range range : provenance.ranges()) {
                    if (range.origin() != CodeOrigin.AI_ACCEPTED) continue;
                    int offset = document.getLineOffset(range.firstLine() - 1);
                    int end = document.getLineOffset(range.lastLine() - 1)
                            + document.getLineLength(range.lastLine() - 1);
                    String source = range.source().isEmpty() ? "AI"
                            : "AI (" + range.source() + ")";
                    next.put(new Annotation(ANNOTATION_TYPE, false,
                                    "AI-written — accepted from " + source
                                            + ". Review it before you sign it off."),
                            new Position(offset, Math.max(0, end - offset)));
                }
            }
            Set<Annotation> old = SHOWN.remove(editor);
            if (old == null) old = Set.of();
            if (model instanceof IAnnotationModelExtension extension) {
                extension.replaceAnnotations(old.toArray(Annotation[]::new), next);
            } else {
                for (Annotation annotation : old) model.removeAnnotation(annotation);
                next.forEach(model::addAnnotation);
            }
            SHOWN.put(editor, new HashSet<>(next.keySet()));
        } catch (Exception unavailable) {
            // Annotations are a nicety: a closed editor or a bad offset
            // must never break recording or checking.
        }
    }

    /** Forget an editor's annotations, e.g. when it closes. */
    public static void clear(ITextEditor editor) {
        if (editor == null) return;
        Set<Annotation> old = SHOWN.remove(editor);
        if (old == null || old.isEmpty()) return;
        try {
            IDocumentProvider provider = editor.getDocumentProvider();
            if (provider == null) return;
            IAnnotationModel model = provider.getAnnotationModel(editor.getEditorInput());
            if (model == null) return;
            if (model instanceof IAnnotationModelExtension extension) {
                extension.replaceAnnotations(old.toArray(Annotation[]::new), Map.of());
            } else {
                for (Annotation annotation : old) model.removeAnnotation(annotation);
            }
        } catch (Exception ignored) {
            // The editor is closing; there is nothing left to clean.
        }
    }
}
