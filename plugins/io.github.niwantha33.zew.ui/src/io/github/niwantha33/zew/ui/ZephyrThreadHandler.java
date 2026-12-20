// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.ui.handlers.HandlerUtil;

/**
 * Opens the Zephyr Threads snapshot view without requiring a project or a
 * target connection; the view itself reads no hardware.
 */
public final class ZephyrThreadHandler extends AbstractHandler {
    @Override
    public Object execute(ExecutionEvent event) throws ExecutionException {
        try {
            HandlerUtil.getActiveWorkbenchWindowChecked(event)
                    .getActivePage().showView(ZephyrThreadView.ID);
        } catch (Exception error) {
            throw new ExecutionException(
                    "Could not open Zephyr Threads.", error);
        }
        return null;
    }
}
