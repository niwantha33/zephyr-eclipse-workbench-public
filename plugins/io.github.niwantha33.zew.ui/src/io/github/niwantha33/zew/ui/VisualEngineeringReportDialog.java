// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualEngineeringReport;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;

final class VisualEngineeringReportDialog extends TitleAreaDialog {
    private final VisualEngineeringReport.Result report;

    VisualEngineeringReportDialog(Shell shell, VisualEngineeringReport.Result report) {
        super(shell);
        this.report = report;
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }

    @Override protected Control createDialogArea(Composite parent) {
        setTitle("Engineering report preview");
        setMessage("Design review only — OK exports the report and exact architecture snapshot.");
        Composite area = (Composite) super.createDialogArea(parent);
        Text text = new Text(area, SWT.BORDER | SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.H_SCROLL);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = 820;
        data.heightHint = 520;
        text.setLayoutData(data);
        text.setText(report.report());
        return area;
    }
}
