// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualSchedulingAnalysis.Report;
import java.util.Locale;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

/** Read-only conditional scheduling analysis. No target changes. */
final class VisualSchedulingDialog extends TitleAreaDialog {
    private final Report report;
    private final boolean extended;
    VisualSchedulingDialog(Shell shell, Report report) {
        this(shell, report, false);
    }
    VisualSchedulingDialog(Shell shell, Report report, boolean extended) {
        super(shell);
        this.report = report;
        this.extended = extended;
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }
    @Override protected Control createDialogArea(Composite parent) {
        setTitle("CPU utilization and fixed-priority response time");
        setMessage(extended ? "Conditional single-core interference bounds. Not a runtime guarantee." : "Ideal single-core baseline only. Review assumptions before interpreting results.");
        Composite area = (Composite) super.createDialogArea(parent);
        Text text = new Text(area, SWT.BORDER | SWT.READ_ONLY | SWT.MULTI | SWT.V_SCROLL | SWT.H_SCROLL);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = 750;
        data.heightHint = 440;
        text.setLayoutData(data);
        StringBuilder output = new StringBuilder(extended ? "CPU DEMAND (threads and configured ISR)\n" : "CPU DEMAND (WCET / release interval)\n")
                .append(report.completeUtilization() ? "Modeled total: " : "Incomplete subtotal: ")
                .append(percent(report.knownUtilization())).append('\n');
        if (report.overload()) output.append("Known modeled demand exceeds 100% on one CPU.\n");
        output.append("\nRATE MONOTONIC SUFFICIENT TEST\n")
                .append(switch (report.rms()) {
                    case PASS -> "Passes ideal RMS bound.";
                    case ABOVE_BOUND -> "Above sufficient bound; not by itself a deadline failure.";
                    case NOT_APPLICABLE -> "Not applicable to this task set.";
                    case NUMERIC_BOUNDARY -> "Near numerical boundary; inconclusive.";
                }).append('\n');
        if (report.rmsBound() != null) output.append("Bound: ").append(percent(report.rmsBound())).append('\n');
        output.append("\nRESPONSE-TIME ANALYSIS (µs)\n");
        for (var task : report.tasks()) {
            output.append("\n").append(task.name()).append(" [").append(task.id()).append("]\n");
            var t = task.settings();
            if (t != null) output.append("Priority ").append(t.priority()).append(" | C=").append(t.wcetUs())
                    .append(" | T=").append(t.intervalUs()).append(" | D=").append(t.deadlineUs())
                    .append(" (0 = unspecified/not applicable)\n");
            output.append("Demand: ").append(task.utilization() == null ? "unknown" : percent(task.utilization()))
                    .append(" | ").append(switch (task.verdict()) {
                        case MEETS_BASELINE -> (extended ? "Modeled bound meets deadline; R=" : "Baseline meets deadline; R=") + task.responseUs() + " µs";
                        case EXCEEDS_DEADLINE -> extended ? "Modeled bound exceeds deadline; not guaranteed" : "Baseline exceeds deadline; R > D";
                        case NOT_ANALYZED -> "Not analyzed (unsupported or incomplete task set)";
                        case WORK_LIMIT -> "Inconclusive (work limit)";
                    }).append('\n');
        }
        output.append("\nLIMITATIONS\n");
        for (String limit : report.limitations()) output.append("- ").append(limit).append('\n');
        text.setText(output.toString());
        return area;
    }
    private static String percent(double ratio) { return String.format(Locale.ROOT, "%.4f%%", ratio * 100); }
}
