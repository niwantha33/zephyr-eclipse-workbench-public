// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IStartup;
import org.eclipse.ui.PlatformUI;

/**
 * Starts write-time provenance recording once, at workbench startup.
 * Mirrors {@link SmartCompletionStartup}: the hookup runs on the display
 * thread after startup, so it is safe whether or not a window exists yet,
 * and {@link #stop()} removes the listeners when the bundle stops.
 */
public final class CodeProvenanceStartup implements IStartup {
    @Override public void earlyStartup() {
        Display display = PlatformUI.getWorkbench().getDisplay();
        display.asyncExec(() -> {
            if (display.isDisposed()) return;
            CodeProvenanceRecorder.start();
        });
    }

    /** Remove the provenance listeners when this bundle is stopped or upgraded. */
    static void stop() {
        CodeProvenanceRecorder.stop();
    }
}
