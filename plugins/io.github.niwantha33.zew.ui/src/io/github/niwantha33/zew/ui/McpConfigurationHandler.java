// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.McpLaunchPreview;
import java.nio.file.Path;
import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.handlers.HandlerUtil;

/** Explicitly reviewed configuration preview, without launching or configuring a client. */
public final class McpConfigurationHandler extends AbstractHandler {
    @Override public Object execute(ExecutionEvent event) {
        Shell shell = HandlerUtil.getActiveShell(event);
        if (!MessageDialog.openConfirm(shell, "Read-only MCP configuration",
                "Select a trusted local Python executable, an updated trusted Workbench source checkout "
                + "and an owner-reviewed evidence ZIP. The selected client could disclose private evidence "
                + "to an external service. No client will be started or configured by this action."))
            return null;
        String python = choose(shell, "Select trusted Python executable", "*");
        if (python == null) return null;
        String cli = choose(shell, "Select trusted Workbench zew.py (ECO-07E or newer)", "zew.py");
        if (cli == null) return null;
        String bundle = choose(shell, "Select owner-reviewed evidence ZIP", "*.zip");
        if (bundle == null) return null;
        var hash = new InputDialog(shell, "Reviewed graph identity",
                "Enter graph_sha256 from the independently inspected and reviewed bundle. "
                + "This is the graph hash, not the ZIP file hash.",
                "", value -> value.matches("[0-9a-f]{64}") ? null : "Enter 64 lowercase hexadecimal digits.");
        if (hash.open() != Window.OK) return null;
        if (!MessageDialog.openConfirm(shell, "Authorize configuration preview",
                "Only copy this configuration into an explicitly approved local client. "
                + "The server will refuse a different graph hash. Review the client data handling "
                + "separately before enabling it. This is not authorization for onward transmission."))
            return null;
        try {
            String configuration = McpLaunchPreview.create(Path.of(python), Path.of(cli),
                    Path.of(bundle), hash.getValue(), true);
            new Preview(shell, configuration).open();
        } catch (IllegalArgumentException failure) {
            MessageDialog.openError(shell, "MCP configuration", "Invalid local selection or graph hash.");
        }
        return null;
    }

    private static String choose(Shell shell, String title, String extension) {
        var dialog = new FileDialog(shell, SWT.OPEN);
        dialog.setText(title);
        dialog.setFilterExtensions(new String[] {extension});
        return dialog.open();
    }

    private static final class Preview extends TitleAreaDialog {
        private final String configuration;
        Preview(Shell shell, String configuration) {
            super(shell);
            this.configuration = configuration;
            setShellStyle(getShellStyle() | SWT.RESIZE);
        }
        @Override protected Control createDialogArea(Composite parent) {
            setTitle("Local stdio MCP configuration preview");
            setMessage("Generic command/args object. Adapt to your approved client manually. "
                    + "No configuration file was written; the selected checkout and client are not verified.");
            Composite area = (Composite) super.createDialogArea(parent);
            Text text = new Text(area, SWT.BORDER | SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL);
            GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
            data.widthHint = 820;
            data.heightHint = 420;
            text.setLayoutData(data);
            text.setText(configuration);
            return area;
        }
    }
}
