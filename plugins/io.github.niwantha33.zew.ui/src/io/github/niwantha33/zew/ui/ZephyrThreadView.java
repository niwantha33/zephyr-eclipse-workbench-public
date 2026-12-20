// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.part.ViewPart;
import io.github.niwantha33.zew.core.ThreadConsoleCapture;
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot;
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot.Report;
import io.github.niwantha33.zew.core.ZephyrThreadSnapshot.ThreadInfo;

/**
 * Native snapshot table of Zephyr threads: state, priority, stack used and
 * free, and entry point, from text Zephyr itself printed.
 *
 * <p>This is deliberately a snapshot view, not a live target read. The
 * Workbench has no safe vendor-neutral memory reader for a halted debug
 * session yet, and the {@code k_thread} layout changes with Zephyr
 * version and configuration, so the view never pretends to poll the
 * board: run {@code kernel thread list} (older Zephyr: {@code kernel
 * threads}) in the Zephyr shell, or capture Thread Analyzer output, then
 * paste it, open it, or lift it from the unified console with
 * <b>From console</b> when RTT or UART capture already received it. The
 * existing OpenOCD/CDT Debug view remains the live thread and call-stack
 * view while halted.
 */
public final class ZephyrThreadView extends ViewPart {
    public static final String ID = Activator.ID + ".zephyrThreads";
    private static final String UNKNOWN = "—";

    private final AtomicInteger generation = new AtomicInteger();
    private Display ui;
    private Label status;
    private Table threads;
    private Text details;
    private Report report;
    private Job job;

    @Override
    public void createPartControl(Composite parent) {
        ui = parent.getDisplay();
        parent.setLayout(new GridLayout(1, false));

        var controls = new Composite(parent, SWT.NONE);
        controls.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        controls.setLayout(new GridLayout(4, false));
        button(controls, "From console", this::consoleSnapshot);
        button(controls, "Open snapshot…", this::openSnapshot);
        button(controls, "Paste snapshot", this::pasteSnapshot);
        button(controls, "Clear", this::clear);

        status = new Label(parent, SWT.WRAP);
        status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        status.setText("Snapshot only — no board is read. Run 'kernel thread "
                + "list' (older Zephyr: 'kernel threads') in the Zephyr "
                + "shell, or capture Thread Analyzer output, then paste it, "
                + "open it, or choose From console when RTT or UART capture "
                + "already received it.");

        var split = new SashForm(parent, SWT.VERTICAL);
        split.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        threads = new Table(split, SWT.BORDER | SWT.SINGLE
                | SWT.FULL_SELECTION | SWT.H_SCROLL | SWT.V_SCROLL);
        threads.setHeaderVisible(true);
        threads.setLinesVisible(true);
        String[][] columns = {
                {"Thread", "190"}, {"State", "130"}, {"Priority", "70"},
                {"Stack used", "90"}, {"Stack free", "90"},
                {"Stack size", "90"}, {"Use", "55"}, {"Entry", "100"},
                {"Look at this", "420"}};
        for (String[] column : columns) {
            var tableColumn = new TableColumn(threads, SWT.NONE);
            tableColumn.setText(column[0]);
            tableColumn.setWidth(Integer.parseInt(column[1]));
        }
        threads.setToolTipText("Threads in capture order. A stack at 85% or "
                + "more is marked nearly full; waiting (blocked) and "
                + "suspended threads are called out in plain words.");
        threads.addListener(SWT.Selection, event -> showSelected());

        details = new Text(split, SWT.MULTI | SWT.READ_ONLY | SWT.BORDER
                | SWT.V_SCROLL | SWT.H_SCROLL);
        details.setFont(JFaceResources.getTextFont());
        details.setText("No snapshot loaded yet.\n\n"
                + "What to capture on the target:\n"
                + "  kernel thread list      (newer Zephyr shell)\n"
                + "  kernel threads          (older Zephyr shell)\n"
                + "Thread Analyzer output is also accepted, but it has no "
                + "state or entry point, so those columns stay blank.\n\n"
                + "For stack figures, the firmware needs "
                + "CONFIG_THREAD_STACK_INFO=y (and usually "
                + "CONFIG_THREAD_NAME=y for readable names).");
        split.setWeights(70, 30);
    }

    @Override
    public void setFocus() {
        if (threads != null && !threads.isDisposed()) {
            threads.setFocus();
        }
    }

    @Override
    public void dispose() {
        generation.incrementAndGet();
        if (job != null) {
            job.cancel();
        }
        super.dispose();
    }

    private void button(Composite parent, String title, Runnable action) {
        var button = new Button(parent, SWT.PUSH);
        button.setText(title);
        button.addListener(SWT.Selection, event -> action.run());
    }

    /**
     * Lift thread text the unified console already received over RTT or
     * UART capture. Read-only: this starts no capture, sends nothing to
     * the target and never halts or resumes it. The result is labelled
     * with its stream and host receive time, because it is a snapshot of
     * what Zephyr printed, not a live board read.
     */
    private void consoleSnapshot() {
        var capture = ThreadConsoleCapture.fromEntries(
                ZephyrTraceConsoleView.entriesForThreadCapture());
        if (capture.isEmpty()) {
            status.setText("Nothing to capture yet: the unified console "
                    + "has received no RTT or UART lines. Connect RTT or "
                    + "UART capture in the Debug Trace Console, run "
                    + "'kernel thread list' on the target (or enable "
                    + "Thread Analyzer), then choose From console again.");
            return;
        }
        var found = capture.get();
        String time = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
                .format(found.lastReceivedAt().atZone(ZoneId.systemDefault()));
        String provenance = "Captured from unified console ("
                + found.sourceLabel() + "), last line received " + time
                + (found.truncated()
                        ? "; older console text was dropped to stay inside "
                                + "the snapshot limit"
                        : "");
        int token = begin("Reading console snapshot…");
        job = new Job("Parse console Zephyr thread snapshot") {
            @Override
            protected IStatus run(
                    org.eclipse.core.runtime.IProgressMonitor monitor) {
                try {
                    Report result = ZephyrThreadSnapshot.parse(found.text());
                    complete(token, () -> show(result, provenance));
                } catch (Exception error) {
                    fail(token, error);
                }
                return monitor.isCanceled()
                        ? Status.CANCEL_STATUS : Status.OK_STATUS;
            }
        };
        job.schedule();
    }

    private void openSnapshot() {
        var dialog = new FileDialog(getSite().getShell(), SWT.OPEN);
        dialog.setText("Open a Zephyr thread snapshot (UTF-8, up to 1 MiB)");
        dialog.setFilterExtensions(new String[] {"*.log;*.txt", "*"});
        String chosen = dialog.open();
        if (chosen == null) {
            return;
        }
        int token = begin("Reading snapshot…");
        job = new Job("Import Zephyr thread snapshot") {
            @Override
            protected IStatus run(
                    org.eclipse.core.runtime.IProgressMonitor monitor) {
                try {
                    byte[] bytes;
                    try (var in = Files.newInputStream(Path.of(chosen))) {
                        bytes = in.readNBytes(
                                ZephyrThreadSnapshot.MAX_INPUT_CHARS + 1);
                    }
                    if (bytes.length
                            > ZephyrThreadSnapshot.MAX_INPUT_CHARS) {
                        throw new java.io.IOException(
                                "Select a snapshot no larger than 1 MiB. "
                                        + "Paste only the thread list "
                                        + "output.");
                    }
                    String text = StandardCharsets.UTF_8.newDecoder()
                            .decode(ByteBuffer.wrap(bytes)).toString();
                    Report result = ZephyrThreadSnapshot.parse(text);
                    complete(token, () -> show(result,
                            "Opened " + Path.of(chosen).getFileName()));
                } catch (Exception error) {
                    fail(token, error);
                }
                return monitor.isCanceled()
                        ? Status.CANCEL_STATUS : Status.OK_STATUS;
            }
        };
        job.setUser(true);
        job.schedule();
    }

    private void pasteSnapshot() {
        Clipboard clipboard = new Clipboard(ui);
        try {
            Object contents = clipboard.getContents(
                    TextTransfer.getInstance());
            if (!(contents instanceof String text) || text.isBlank()) {
                status.setText("Clipboard has no text. Copy the 'kernel "
                        + "thread list' output first, then paste again.");
                return;
            }
            int token = begin("Reading pasted snapshot…");
            job = new Job("Parse pasted Zephyr thread snapshot") {
                @Override
                protected IStatus run(
                        org.eclipse.core.runtime.IProgressMonitor monitor) {
                    try {
                        Report result = ZephyrThreadSnapshot.parse(text);
                        complete(token, () -> show(result, "Pasted snapshot"));
                    } catch (Exception error) {
                        fail(token, error);
                    }
                    return monitor.isCanceled()
                            ? Status.CANCEL_STATUS : Status.OK_STATUS;
                }
            };
            job.schedule();
        } finally {
            clipboard.dispose();
        }
    }

    private void clear() {
        generation.incrementAndGet();
        report = null;
        threads.removeAll();
        details.setText("No snapshot loaded yet.");
        status.setText("Cleared. Paste, open, or capture from the console "
                + "a 'kernel thread list' snapshot to see every thread, "
                + "its state and its stack.");
    }

    private void show(Report result, String provenance) {
        report = result;
        threads.removeAll();
        for (ThreadInfo thread : result.threads()) {
            var item = new TableItem(threads, SWT.NONE);
            item.setText(new String[] {
                    thread.current()
                            ? thread.name() + " (current)" : thread.name(),
                    thread.state().label(),
                    thread.priority() == null
                            ? UNKNOWN : thread.priority().toString(),
                    bytes(thread.stackUsed()),
                    bytes(thread.stackUnused()),
                    bytes(thread.stackSize()),
                    thread.stackPercent() == null
                            ? UNKNOWN : thread.stackPercent() + "%",
                    thread.entry() == null ? UNKNOWN : thread.entry(),
                    thread.attentionNote()});
            if (thread.stackCritical()) {
                item.setForeground(
                        ui.getSystemColor(SWT.COLOR_DARK_RED));
            } else if (thread.stackNearlyFull()) {
                item.setForeground(
                        ui.getSystemColor(SWT.COLOR_DARK_YELLOW));
            }
        }
        StringBuilder text = new StringBuilder();
        text.append(provenance).append('\n');
        text.append(result.summary()).append('\n');
        text.append("Snapshot only: this is the moment Zephyr printed it, "
                + "not a live read from the board.\n");
        for (String warning : result.warnings()) {
            text.append("Warning: ").append(warning).append('\n');
        }
        text.append("\nSelect a thread row for its plain explanation.");
        details.setText(text.toString());
        status.setText(result.summary()
                + " Select a row for details.");
        if (threads.getItemCount() > 0) {
            threads.select(0);
            showSelected();
        }
    }

    private void showSelected() {
        if (report == null) {
            return;
        }
        int index = threads.getSelectionIndex();
        if (index < 0 || index >= report.threads().size()) {
            return;
        }
        ThreadInfo thread = report.threads().get(index);
        StringBuilder text = new StringBuilder();
        text.append(thread.name());
        if (thread.current()) {
            text.append(" (current thread when captured)");
        }
        text.append('\n');
        text.append("State: ").append(thread.state().label());
        if (!thread.rawState().isEmpty()) {
            text.append(" (Zephyr printed: ").append(thread.rawState())
                    .append(')');
        }
        text.append('\n');
        text.append("Priority: ")
                .append(thread.priority() == null
                        ? "not in capture" : thread.priority())
                .append("  (lower number runs first; negative means "
                        + "cooperative)\n");
        if (thread.stackSize() != null) {
            text.append("Stack: ").append(thread.stackUsed())
                    .append(" bytes used, ").append(thread.stackUnused())
                    .append(" bytes free, of ").append(thread.stackSize())
                    .append(" bytes (").append(thread.stackPercent())
                    .append("% used)\n");
        } else {
            text.append("Stack: not in capture. Build with "
                    + "CONFIG_THREAD_STACK_INFO=y to see stack figures.\n");
        }
        text.append("Entry point: ")
                .append(thread.entry() == null
                        ? "not in capture" : thread.entry())
                .append('\n');
        if (thread.address() != null) {
            text.append("Thread address: ").append(thread.address())
                    .append('\n');
        }
        if (thread.cpuPercent() != null || thread.cpuCycles() != null) {
            text.append("CPU: ");
            if (thread.cpuPercent() != null) {
                text.append(thread.cpuPercent()).append("%");
            }
            if (thread.cpuCycles() != null) {
                text.append(thread.cpuPercent() == null ? "" : ", ")
                        .append(thread.cpuCycles()).append(" cycles");
            }
            text.append('\n');
        }
        String note = thread.attentionNote();
        if (!note.isEmpty()) {
            text.append("\nLook at this: ").append(note).append('\n');
        }
        details.setText(text.toString());
    }

    private static String bytes(Long value) {
        return value == null ? UNKNOWN : value + " B";
    }

    private int begin(String message) {
        status.setText(message);
        return generation.incrementAndGet();
    }

    private void complete(int token, Runnable action) {
        ui.asyncExec(() -> {
            if (!threads.isDisposed() && generation.get() == token) {
                action.run();
            }
        });
    }

    private void fail(int token, Exception error) {
        complete(token, () -> {
            String message = error.getMessage();
            status.setText("Could not read that snapshot: "
                    + (message == null || message.isBlank()
                            ? error.getClass().getSimpleName() : message));
            details.setText("Nothing was loaded, so no half table is "
                    + "shown as if it were complete.\n\n"
                    + "Capture the full 'kernel thread list' output "
                    + "(older Zephyr: 'kernel threads') or Thread "
                    + "Analyzer output and try again.");
        });
    }
}
