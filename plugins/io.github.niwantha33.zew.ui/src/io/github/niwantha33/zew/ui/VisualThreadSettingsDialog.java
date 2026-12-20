// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualSystemModel.Activation;
import io.github.niwantha33.zew.core.VisualSystemModel.ThreadSettings;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

/** Edits design assumptions only; it does not inspect or change target Kconfig. */
final class VisualThreadSettingsDialog extends TitleAreaDialog {
    private final ThreadSettings initial;
    private final String taskName;
    private Label timingPreview;
    private org.eclipse.swt.widgets.Button deadlineFromInterval;
    private ThreadSettings result;
    private Text priority, interval, deadline, wcet, stack;
    private Combo activation;
    private Label intervalLabel;

    VisualThreadSettingsDialog(Shell parent, String taskName, ThreadSettings initial) {
        super(parent);
        this.initial = initial;
        this.taskName = taskName;
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }
    @Override protected Control createDialogArea(Composite parent) {
        setTitle("Thread configuration: " + taskName);
        setMessage("Enter design values in microseconds and bytes. Lower numbers mean higher scheduling priority; negative priorities are cooperative. Target bounds are not yet verified.");
        Composite area = (Composite) super.createDialogArea(parent);
        Composite fields = new Composite(area, SWT.NONE);
        fields.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        fields.setLayout(new GridLayout(2, false));
        priority = field(fields, "Zephyr priority", initial == null ? "" : Integer.toString(initial.priority()));
        new Label(fields, SWT.NONE).setText("Activation");
        activation = new Combo(fields, SWT.READ_ONLY);
        activation.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        activation.setItems("Periodic", "Sporadic", "Aperiodic");
        activation.select(initial == null ? 0 : initial.activation().ordinal());
        intervalLabel = new Label(fields, SWT.NONE);
        interval = text(fields, initial == null ? "" : timing(initial.intervalUs()));
        deadline = field(fields, "Relative deadline (µs; optional)", initial == null ? "" : timing(initial.deadlineUs()));
        wcet = field(fields, "Worst-case execution time (µs; optional)", initial == null ? "" : timing(initial.wcetUs()));
        stack = field(fields, "Requested stack (bytes)", initial == null ? "" : Integer.toString(initial.stackBytes()));
        new Label(fields, SWT.NONE);
        deadlineFromInterval = new org.eclipse.swt.widgets.Button(fields, SWT.PUSH);
        deadlineFromInterval.setText("Copy interval to deadline");
        deadlineFromInterval.addListener(SWT.Selection, e -> deadline.setText(interval.getText()));
        timingPreview = new Label(fields, SWT.WRAP);
        GridData previewData = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1);
        previewData.widthHint = 420;
        timingPreview.setLayoutData(previewData);
        for (Text field : new Text[] {priority, interval, deadline, wcet, stack})
            field.addModifyListener(e -> refreshPreview());
        activation.addListener(SWT.Selection, e -> refreshActivation());
        refreshActivation();
        return area;
    }
    private void refreshActivation() {
        Activation mode = Activation.values()[activation.getSelectionIndex()];
        intervalLabel.setText(switch (mode) {
            case PERIODIC -> "Period (µs)";
            case SPORADIC -> "Minimum inter-arrival (µs)";
            case APERIODIC -> "No release interval";
        });
        interval.setEnabled(mode != Activation.APERIODIC);
        deadlineFromInterval.setEnabled(mode != Activation.APERIODIC);
        intervalLabel.getParent().layout();
        refreshPreview();
    }
    private static Text field(Composite parent, String label, String value) {
        new Label(parent, SWT.NONE).setText(label);
        return text(parent, value);
    }
    private static Text text(Composite parent, String value) {
        Text t = new Text(parent, SWT.BORDER);
        GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
        data.widthHint = 150;
        t.setLayoutData(data);
        t.setTextLimit(20);
        t.setText(value);
        return t;
    }
    private static String timing(long value) { return value == 0 ? "" : Long.toString(value); }
    private static long optional(Text field) {
        String value = field.getText().strip();
        if (value.isEmpty()) return 0;
        long n = Long.parseLong(value);
        if (n <= 0) throw new IllegalArgumentException("Enter a positive timing value or leave optional fields blank.");
        return n;
    }
    private void refreshPreview() {
        try {
            ThreadSettings t = readSettings();
            String demand = t.intervalUs() == 0 || t.wcetUs() == 0 ? "unknown"
                    : String.format(java.util.Locale.ROOT, "%.4f%%", 100.0 * t.wcetUs() / t.intervalUs());
            String slack = t.deadlineUs() == 0 || t.wcetUs() == 0 ? "unknown"
                    : (t.deadlineUs() - t.wcetUs()) + " µs";
            String summary = "Single-task CPU demand: " + demand
                    + "\nDeadline minus WCET (before interference): " + slack;
            if (!t.warnings().isEmpty()) summary += "\n" + String.join("\n", t.warnings());
            timingPreview.setText(summary);
            setErrorMessage(null);
        } catch (NumberFormatException ex) {
            timingPreview.setText("Complete the numeric fields to preview timing.");
        } catch (IllegalArgumentException ex) {
            timingPreview.setText(ex.getMessage());
        }
        timingPreview.getParent().layout(true, true);
    }
    private ThreadSettings readSettings() {
        Activation mode = Activation.values()[activation.getSelectionIndex()];
        return new ThreadSettings(Integer.parseInt(priority.getText().strip()), mode,
                mode == Activation.APERIODIC ? 0 : optional(interval), optional(deadline),
                optional(wcet), Integer.parseInt(stack.getText().strip()));
    }
    @Override protected void okPressed() {
        try {
            result = readSettings();
        } catch (NumberFormatException ex) {
            setErrorMessage("Enter whole numbers within the supported integer ranges.");
            return;
        } catch (IllegalArgumentException ex) {
            setErrorMessage(ex.getMessage());
            return;
        }
        super.okPressed();
    }
    ThreadSettings result() { return result; }
}
