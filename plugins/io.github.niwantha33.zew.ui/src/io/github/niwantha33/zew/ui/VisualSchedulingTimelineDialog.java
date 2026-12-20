// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.VisualSchedulingTimeline.Result;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

final class VisualSchedulingTimelineDialog extends TitleAreaDialog {
    private static final int LEFT = 240, ROW = 40, TOP = 35, WIDTH = 1000;
    private final Result result;
    VisualSchedulingTimelineDialog(Shell parent, Result result) {
        super(parent);
        this.result = result;
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }
    @Override protected Control createDialogArea(Composite parent) {
        setTitle("Simulated RTOS scheduling timeline");
        setMessage("Illustrative single-core, synchronous releases, WCET execution. No jitter, blocking, ISR or overhead. Not measured behavior or a schedulability proof.");
        Composite area = (Composite) super.createDialogArea(parent);
        Label legend = new Label(area, SWT.WRAP);
        legend.setText("Filled bars: execution | blue ticks: releases | vertical ticks: deadlines (red = missed) | gaps: waiting. Idle has its own lane.");
        legend.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        Label summary = new Label(area, SWT.NONE);
        summary.setText("Horizon: " + result.horizonUs() + " µs | jobs: " + result.jobs().size()
                + " | missed deadlines: " + result.jobs().stream().filter(j -> j.missed()).count());
        ScrolledComposite scroll = new ScrolledComposite(area, SWT.H_SCROLL | SWT.V_SCROLL | SWT.BORDER);
        GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = 820; data.heightHint = 400;
        scroll.setLayoutData(data);
        Canvas canvas = new Canvas(scroll, SWT.DOUBLE_BUFFERED);
        scroll.setContent(canvas);
        canvas.setSize(LEFT + WIDTH + 35, TOP + ROW * (result.lanes().size() + 1) + 35);
        canvas.addPaintListener(e -> paint(canvas, e.gc));
        return area;
    }
    private int x(long us) { return LEFT + (int)Math.round(WIDTH * (double)us / result.horizonUs()); }
    private int y(int lane) { return TOP + ROW * (lane < 0 ? result.lanes().size() : lane); }
    private void paint(Canvas canvas, GC gc) {
        var display = canvas.getDisplay();
        gc.setForeground(canvas.getForeground());
        for (int i = 0; i <= 5; i++) {
            long t = result.horizonUs() * i / 5;
            gc.drawText(t + " µs", x(t), 5, true);
            gc.drawLine(x(t), TOP - 5, x(t), y(-1) + ROW);
        }
        for (int i = 0; i <= result.lanes().size(); i++) {
            int lane = i == result.lanes().size() ? -1 : i;
            String name = lane < 0 ? "CPU idle" : result.lanes().get(lane).name()
                    + " (P=" + result.lanes().get(lane).priority() + ")";
            while (name.length() > 1 && gc.textExtent(name).x > LEFT - 12)
                name = name.substring(0, name.offsetByCodePoints(name.length(), -1));
            gc.drawText(name, 5, y(lane) + 8, true);
            gc.drawLine(0, y(lane) + ROW - 1, LEFT + WIDTH, y(lane) + ROW - 1);
        }
        for (var slice : result.slices()) {
            gc.setBackground(display.getSystemColor(slice.lane() < 0 ? SWT.COLOR_GRAY : SWT.COLOR_DARK_CYAN));
            gc.fillRectangle(x(slice.startUs()), y(slice.lane()) + 12,
                    Math.max(1, x(slice.endUs()) - x(slice.startUs())), 16);
        }
        for (var job : result.jobs()) {
            int row = y(job.lane());
            gc.setForeground(display.getSystemColor(SWT.COLOR_DARK_BLUE));
            gc.drawLine(x(job.releaseUs()), row + 2, x(job.releaseUs()), row + 10);
            if (job.deadlineUs() <= result.horizonUs()) {
                gc.setForeground(job.missed() ? display.getSystemColor(SWT.COLOR_RED) : canvas.getForeground());
                gc.drawLine(x(job.deadlineUs()), row + 9, x(job.deadlineUs()), row + 35);
            }
        }
    }
}
