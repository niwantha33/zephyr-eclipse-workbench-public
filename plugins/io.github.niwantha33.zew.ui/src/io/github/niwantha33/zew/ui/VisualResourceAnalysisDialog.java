// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualResourceAnalysis;
import io.github.niwantha33.zew.core.VisualSystemModel;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

/** Reports design-time risks without claiming runtime deadlock evidence. */
final class VisualResourceAnalysisDialog extends TitleAreaDialog {
    private final VisualSystemModel model;
    private final VisualResourceAnalysis.Report report;

    VisualResourceAnalysisDialog(Shell shell, VisualSystemModel model) {
        super(shell);
        this.model = model;
        this.report = VisualResourceAnalysis.analyze(model);
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }
    @Override protected Control createDialogArea(Composite parent) {
        setTitle("Deadlock, priority inversion and resource risks");
        setMessage("Potential risks and missing evidence only. Review acquisition order and runtime behavior.");
        Composite area = (Composite) super.createDialogArea(parent);
        Text text = new Text(area, SWT.BORDER | SWT.READ_ONLY | SWT.MULTI | SWT.V_SCROLL | SWT.H_SCROLL);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = 750;
        data.heightHint = 440;
        text.setLayoutData(data);
        StringBuilder output = new StringBuilder("RESOURCE RISK SCREENING\n")
                .append(report.findings().size()).append(" findings\n");
        if (report.findings().isEmpty()) output.append("No modeled risks identified. This is not a safety pass.\n");
        for (var f : report.findings()) {
            output.append("\n").append(f.code()).append("\n").append(f.detail()).append("\n");
            for (var id : f.nodes()) {
                var n = model.node(id);
                output.append("  ").append(n.kind()).append(" ").append(n.name())
                        .append(" [").append(id).append("]\n");
            }
            if (f.code() == VisualResourceAnalysis.Code.MUTEX_CYCLE)
                output.append("  Cycle closes back to first node.\n");
        }
        output.append("\nLIMITATIONS\n");
        for (String limitation : report.limitations()) output.append("- ").append(limitation).append('\n');
        text.setText(output.toString());
        return area;
    }
}
