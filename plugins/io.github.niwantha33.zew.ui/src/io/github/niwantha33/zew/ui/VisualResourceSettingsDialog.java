// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualSystemModel.*;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;

final class VisualResourceSettingsDialog extends TitleAreaDialog {
    private final Kind kind;
    private final ResourceSettings initial;
    private ResourceSettings result;
    private Text first, second, third;

    VisualResourceSettingsDialog(Shell parent, Kind kind, ResourceSettings initial) {
        super(parent);
        this.kind = kind;
        this.initial = initial;
    }
    @Override protected Control createDialogArea(Composite parent) {
        setTitle(kind + " properties");
        setMessage("Design parameters only. Target allocation and API constraints require later verification.");
        Composite area = (Composite) super.createDialogArea(parent);
        Composite fields = new Composite(area, SWT.NONE);
        fields.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        fields.setLayout(new GridLayout(2, false));
        switch (kind) {
            case QUEUE -> {
                QueueSettings q = initial instanceof QueueSettings value ? value : null;
                first = field(fields, "Message bytes", q == null ? "" : Integer.toString(q.messageBytes()));
                second = field(fields, "Capacity (messages)", q == null ? "" : Integer.toString(q.capacity()));
                third = field(fields, "Buffer alignment (bytes)", q == null ? "" : Integer.toString(q.alignment()));
            }
            case MUTEX -> {
                Label note = new Label(fields, SWT.WRAP);
                note.setText("Initially unlocked. Zephyr provides recursive ownership and priority inheritance, subject to target configuration.");
                GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1);
                data.widthHint = 350;
                note.setLayoutData(data);
            }
            case SEMAPHORE -> {
                SemaphoreSettings s = initial instanceof SemaphoreSettings value ? value : null;
                first = field(fields, "Initial count", s == null ? "" : Long.toString(s.initialCount()));
                second = field(fields, "Maximum count", s == null ? "" : Long.toString(s.limit()));
            }
            case EVENT -> {
                EventSettings e = initial instanceof EventSettings value ? value : null;
                first = field(fields, "Startup mask (decimal or 0x hex)", e == null ? "" : "0x" + Long.toHexString(e.initialMask()));
            }
            case TIMER -> {
                TimerSettings t = initial instanceof TimerSettings value ? value : null;
                first = field(fields, "Initial delay (µs)", t == null ? "" : Long.toString(t.delayUs()));
                second = field(fields, "Period (µs; 0 = one-shot)", t == null ? "" : Long.toString(t.periodUs()));
            }
            default -> throw new IllegalArgumentException("Not a resource.");
        }
        return area;
    }
    private static Text field(Composite parent, String label, String value) {
        new Label(parent, SWT.NONE).setText(label);
        Text input = new Text(parent, SWT.BORDER);
        GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
        data.widthHint = 150;
        input.setLayoutData(data);
        input.setTextLimit(20);
        input.setText(value);
        return input;
    }
    static long mask(String text) {
        String value = text.strip();
        return value.startsWith("0x") || value.startsWith("0X")
                ? Long.parseLong(value.substring(2), 16) : Long.parseLong(value);
    }
    private static int intValue(Text t) { return Integer.parseInt(t.getText().strip()); }
    private static long longValue(Text t) { return Long.parseLong(t.getText().strip()); }

    @Override protected void okPressed() {
        try {
            result = switch (kind) {
                case QUEUE -> new QueueSettings(intValue(first), intValue(second), intValue(third));
                case MUTEX -> new MutexSettings();
                case SEMAPHORE -> new SemaphoreSettings(longValue(first), longValue(second));
                case EVENT -> new EventSettings(mask(first.getText()));
                case TIMER -> new TimerSettings(longValue(first), longValue(second));
                default -> throw new IllegalArgumentException("Not a resource.");
            };
        } catch (NumberFormatException ex) {
            setErrorMessage("Enter valid whole numbers in the indicated units.");
            return;
        } catch (IllegalArgumentException ex) {
            setErrorMessage(ex.getMessage());
            return;
        }
        super.okPressed();
    }
    ResourceSettings result() { return result; }
}
