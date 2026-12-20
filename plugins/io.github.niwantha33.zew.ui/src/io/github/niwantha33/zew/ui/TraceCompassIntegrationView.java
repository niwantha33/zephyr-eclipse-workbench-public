// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.browser.BrowserFunction;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.program.Program;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.WorkbenchException;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.ui.part.ViewPart;
import io.github.niwantha33.zew.core.ProcessRunner;

/**
 * Discoverable, opt-in Trace Compass integration. There is intentionally no
 * compile-time dependency on optional Trace Compass bundles. Opening this
 * view never installs software, starts external processes, touches a probe or
 * reads target memory. Saved handoff uses the existing receipt-verifying bridge.
 */
public final class TraceCompassIntegrationView extends ViewPart {
    public static final String ID = Activator.ID + ".traceCompassIntegration";
    // Verified against Trace Compass's TracingPerspectiveFactory.ID.
    static final String TRACING_PERSPECTIVE = "org.eclipse.linuxtools.tmf.ui.perspective";
    static final String UPDATE_SITE = "https://download.eclipse.org/tracecompass/stable/repository/";
    static final String DOWNLOADS = "https://eclipse.dev/tracecompass/download.html";

    private IProject contextProject;
    private Path savedCapture;
    private Label installation, selection, status;
    private Text standaloneExecutable;
    private Button nativePerspective, installInEclipse, launchStandalone, inspectWorkbench;
    private static final Pattern BRIDGE_STATUS =
            Pattern.compile("\"status\"\\s*:\\s*\"([a-z-]+)\"");
    private volatile Job handoff;
    private boolean disposed;
    private Browser browser;
    private boolean browserReady, traceCompassInstalled;
    private String installationMessage = "Checking installation...";
    private String selectionMessage = "No saved capture selected. Select an imported Zephyr project to use latest capture.";
    private String operationMessage = "No Trace Compass operation started.";
    private String executablePath = "";

    // Same native, theme-aware card layout used by Developer Home.
    private ScrolledComposite scroll;
    private Composite body, columns;
    private GridLayout columnsLayout;

    @Override public void createPartControl(Composite parent) {
        parent.setLayout(new FillLayout());
        if (createVisualGuide(parent)) {
            refreshInstallation();
            return;
        }
        scroll = new ScrolledComposite(parent, SWT.V_SCROLL | SWT.H_SCROLL);
        scroll.setExpandHorizontal(true);
        scroll.setExpandVertical(true);
        body = new Composite(scroll, SWT.NONE);
        body.setLayout(layout(20, 14));

        Label heading = description(body, "TRACE COMPASS  /  SAVED CTF VIEWER");
        heading.setFont(JFaceResources.getFontRegistry().getBold(JFaceResources.DIALOG_FONT));
        description(body, "Offline Zephyr trace analysis. Opening this view never resets, flashes, "
                + "halts or scans the MCU.");

        columns = new Composite(body, SWT.NONE);
        columns.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        columnsLayout = new GridLayout(2, true);
        columnsLayout.marginWidth = 0;
        columnsLayout.marginHeight = 0;
        columnsLayout.horizontalSpacing = 18;
        columnsLayout.verticalSpacing = 14;
        columns.setLayout(columnsLayout);

        Group captures = group(columns, "1  /  Saved Zephyr CTF capture");
        description(captures, "Choose an existing project snapshot or browse to its capture.json receipt.");
        button(captures, "Use latest project capture", this::latest);
        button(captures, "Choose saved capture.json...", this::chooseCapture)
                .setToolTipText("Choose capture.json inside a saved trace-* folder.");
        selection = description(captures,
                "No saved capture selected. Select an imported Zephyr project to use latest capture.");
        inspectWorkbench = button(captures, "Inspect saved CTF events in Workbench", this::inspectSavedTrace);
        inspectWorkbench.setEnabled(false);
        description(captures, "The built-in event viewer does not require Trace Compass.");

        Composite viewers = new Composite(columns, SWT.NONE);
        viewers.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        viewers.setLayout(layout(0, 14));
        Group eclipse = group(viewers, "2  /  Eclipse Trace Compass");
        installation = description(eclipse, "");
        nativePerspective = button(eclipse, "Open CTF in installed Trace Compass", this::openPerspective);
        button(eclipse, "Check installation", this::refreshInstallation);
        installInEclipse = button(eclipse, "Install Trace Compass in Eclipse...", this::openInstallWizard);
        button(eclipse, "Official install / downloads...", () -> {
            if (!Program.launch(DOWNLOADS))
                showStatus("Could not open the browser. Use Help > Install New Software and enter: " + UPDATE_SITE);
        });
        description(eclipse, "For manual installation: Help > Install New Software. "
                + "Use the official update site below and restart Eclipse.");
        Text updateSite = new Text(eclipse, SWT.READ_ONLY | SWT.BORDER);
        updateSite.setText(UPDATE_SITE);
        updateSite.setToolTipText(UPDATE_SITE);
        GridData siteData = new GridData(SWT.FILL, SWT.CENTER, true, false);
        siteData.widthHint = 180;
        updateSite.setLayoutData(siteData);

        Group standalone = group(viewers, "3  /  Standalone Trace Compass (optional)");
        description(standalone, "Choose an existing executable, or leave blank to use PATH "
                + "or ZEW_TRACE_COMPASS.");
        standaloneExecutable = new Text(standalone, SWT.BORDER);
        GridData executableData = new GridData(SWT.FILL, SWT.CENTER, true, false);
        executableData.widthHint = 180;
        standaloneExecutable.setLayoutData(executableData);
        standaloneExecutable.setMessage("Trace Compass executable (optional)");
        button(standalone, "Browse executable...", this::chooseExecutable);
        launchStandalone = button(standalone, "Open verified CTF in standalone viewer...", this::openStandalone);
        launchStandalone.setToolTipText("Open verified CTF in standalone Trace Compass.");
        launchStandalone.setEnabled(false);

        Group result = group(body, "Operation status");
        status = description(result, "No Trace Compass operation started.");
        description(result, "Only saved CTF is handed to the optional viewer. The bridge checks "
                + "capture.json, byte lengths, hashes and read completeness first. "
                + "A launch request does not prove successful CTF decoding. "
                + "For the Zephyr timeline, import Zephyr_RTOS_Timeline.xml through "
                + "Window > Preferences > Tracing > XML Analyses.");

        scroll.setContent(body);
        scroll.addListener(SWT.Resize, event -> resize());
        refreshInstallation();
    }

    private static GridLayout layout(int margin, int spacing) {
        GridLayout layout = new GridLayout(1, false);
        layout.marginWidth = margin;
        layout.marginHeight = margin;
        layout.verticalSpacing = spacing;
        return layout;
    }

    private static Group group(Composite parent, String title) {
        Group group = new Group(parent, SWT.NONE);
        group.setText(title);
        group.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        group.setLayout(layout(14, 10));
        return group;
    }

    private static Label description(Composite parent, String value) {
        Label label = new Label(parent, SWT.WRAP);
        label.setText(value);
        GridData data = new GridData(SWT.FILL, SWT.TOP, true, false);
        data.widthHint = 180;
        label.setLayoutData(data);
        return label;
    }

    private Button button(Composite parent, String text, Runnable action) {
        var control = new Button(parent, SWT.PUSH);
        control.setText(text);
        control.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        control.addListener(SWT.Selection, event -> action.run());
        return control;
    }

    private void resize() {
        if (scroll == null || scroll.isDisposed() || body == null || body.isDisposed()) return;
        int width = Math.max(360, scroll.getClientArea().width);
        columnsLayout.numColumns = width < 820 ? 1 : 2;
        scroll.setMinSize(body.computeSize(width, SWT.DEFAULT, true));
        body.layout(true, true);
    }

    /** Offline visual guide; all operations still use the native handlers below. */
    private boolean createVisualGuide(Composite parent) {
        try {
            var entry = Activator.getDefault().getBundle().getEntry("trace-compass/index.html");
            if (entry == null) throw new IOException("Packaged Trace Compass guide is missing");
            String html;
            try (var stream = entry.openStream()) {
                byte[] bytes = stream.readNBytes(40_001);
                if (bytes.length > 40_000) throw new IOException("Trace Compass guide is too large");
                html = new String(bytes, StandardCharsets.UTF_8);
            }
            browser = new Browser(parent, SWT.NONE);
            browser.addLocationListener(new org.eclipse.swt.browser.LocationAdapter() {
                @Override public void changing(org.eclipse.swt.browser.LocationEvent event) {
                    if (event.location != null && !event.location.isBlank()
                            && !"about:blank".equalsIgnoreCase(event.location)) event.doit = false;
                }
            });
            browser.addOpenWindowListener(event -> event.required = true);
            new BrowserFunction(browser, "zewTraceCompass") {
                @Override public Object function(Object[] arguments) {
                    if (arguments == null || arguments.length < 1 || arguments.length > 2
                            || !(arguments[0] instanceof String action)
                            || !java.util.Set.of("ready", "latest", "choose", "inspect", "native",
                                    "check", "install", "downloads", "browse", "launch").contains(action))
                        return "DENIED";
                    final String path;
                    if ("launch".equals(action)) {
                        if (arguments.length != 2 || !(arguments[1] instanceof String value)
                                || value.length() > 32768 || value.indexOf(0) >= 0) return "DENIED";
                        path = value;
                    } else {
                        if (arguments.length != 1) return "DENIED";
                        path = "";
                    }
                    browser.getDisplay().asyncExec(() -> {
                        if (disposed || browser == null || browser.isDisposed()) return;
                        if ("ready".equals(action)) {
                            browserReady = true;
                            updatePresentation();
                            return;
                        }
                        if (!browserReady) return;
                        switch (action) {
                            case "latest" -> latest();
                            case "choose" -> chooseCapture();
                            case "inspect" -> inspectSavedTrace();
                            case "native" -> openPerspective();
                            case "check" -> refreshInstallation();
                            case "install" -> openInstallWizard();
                            case "downloads" -> {
                                if (!Program.launch(DOWNLOADS))
                                    showStatus("Could not open the browser. Use Help > Install New Software and enter: "
                                            + UPDATE_SITE);
                            }
                            case "browse" -> chooseExecutable();
                            case "launch" -> {
                                if (handoff != null || savedCapture == null) return;
                                executablePath = path;
                                openStandalone();
                            }
                            default -> { }
                        }
                    });
                    return "QUEUED";
                }
            };
            if (!browser.setText(html)) throw new IOException("Could not load Trace Compass guide");
            return true;
        } catch (IOException | SWTError | RuntimeException unavailable) {
            if (browser != null && !browser.isDisposed()) browser.dispose();
            browser = null;
            browserReady = false;
            var plugin = Activator.getDefault();
            if (plugin != null) plugin.getLog().log(new Status(IStatus.WARNING, Activator.ID,
                    "Visual Trace Compass unavailable; using the native SWT guide", unavailable));
            return false;
        }
    }

    /** Encode every UTF-16 unit as a JS escape; dynamic data cannot become code. */
    private static String jsString(String value) {
        StringBuilder result = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++)
            result.append("\\u").append(Integer.toHexString(value.charAt(i) | 0x10000).substring(1));
        return result.append('"').toString();
    }

    private void updatePresentation() {
        if (disposed) return;
        boolean selected = savedCapture != null;
        boolean busy = handoff != null;
        if (browser != null && !browser.isDisposed()) {
            if (browserReady)
                browser.execute("window.zewTraceState(" + traceCompassInstalled + "," + selected + ","
                        + busy + "," + jsString(installationMessage) + "," + jsString(selectionMessage)
                        + "," + jsString(operationMessage) + "," + jsString(executablePath) + ");");
            return;
        }
        if (status == null || status.isDisposed()) return;
        installation.setText(installationMessage);
        selection.setText(selectionMessage);
        status.setText(operationMessage);
        nativePerspective.setEnabled(traceCompassInstalled);
        installInEclipse.setEnabled(!traceCompassInstalled);
        inspectWorkbench.setEnabled(selected);
        launchStandalone.setEnabled(selected && !busy);
        resize();
    }

    private void showStatus(String message) {
        operationMessage = message;
        updatePresentation();
    }

    public void displayProject(IProject project) {
        if (project != null && project.isAccessible()) contextProject = project;
    }

    private IProject project() {
        var resolved = TraceCaptureWorkflow.resolve(getSite().getWorkbenchWindow());
        if (resolved != null) contextProject = resolved;
        return contextProject != null && contextProject.isAccessible() ? contextProject : null;
    }

    private boolean installed() {
        return TraceCompassNativeBridge.installed();
    }

    private void refreshInstallation() {
        boolean present = installed();
        traceCompassInstalled = present;
        installationMessage = present
                ? "Trace Compass CTF reader and Tracing perspective: INSTALLED in this Eclipse."
                : "Trace Compass CTF support: NOT INSTALLED or not resolved. "
                        + TraceCompassNativeBridge.availability()
                        + ". The native Workbench CTF event viewer remains available.";
        updatePresentation();
    }

    /**
     * Open Eclipse's supported p2 installer. The user explicitly chooses the
     * Trace Compass feature, approves its licences and authorises changes.
     * Nothing is installed, downloaded or added to p2 on view creation.
     * No compile-time dependency on optional Trace Compass bundles.
     */
    private void openInstallWizard() {
        if (installed()) {
            refreshInstallation();
            showStatus("Trace Compass Tracing perspective is already installed in this Eclipse.");
            return;
        }
        showStatus("Install New Software: click Add..., set Name = Trace Compass stable "
                + "and Location = " + UPDATE_SITE + ". Select the Trace Compass feature, "
                + "review dependencies/licences and restart this Eclipse. "
                + "Installation is not automatic.");
        try {
            IHandlerService service = getSite().getService(IHandlerService.class);
            if (service == null)
                throw new IllegalStateException("Eclipse p2 Install New Software command is unavailable");
            service.executeCommand("org.eclipse.equinox.p2.ui.sdk.install", null);
            refreshInstallation();
        } catch (Exception error) {
            showStatus("Could not open native Eclipse software installer: "
                    + error.getMessage() + ". Use Help > Install New Software > Add... "
                    + UPDATE_SITE + ". Never run an unknown external installer.");
        }
    }

    private void openPerspective() {
        if (!installed()) {
            refreshInstallation();
            showStatus(TraceCompassNativeBridge.availability()
                    + ". Restart Eclipse or install the missing Trace Compass CTF feature.");
            return;
        }
        // The standard one-click workflow opens the latest *saved* project
        // snapshot. It does not capture, halt, or reset the target.
        if (savedCapture == null) latest();
        final Path ctf = savedCapture == null ? null : savedCapture.resolve("ctf");
        if (ctf == null) {
            showStatus("No saved project CTF selected. Select an imported Zephyr "
                    + "project and use latest capture, or choose capture.json.");
            return;
        }
        try {
            // Import before changing perspective: failures must remain visible
            // in this view instead of disappearing behind the Tracing layout.
            org.eclipse.core.runtime.IStatus result =
                    TraceCompassNativeBridge.open(ctf, getSite().getShell());
            if (result == null || !result.isOK()) {
                String message = "Trace Compass could not import this saved CTF: "
                        + (result == null ? "no result from Trace Compass"
                                : result.getMessage())
                        + ". Zephyr packed RAM streams may not be supported "
                        + "as ordinary CTF packet streams. Use Inspect saved CTF "
                        + "events in Workbench; the original capture was preserved.";
                showStatus(message);
                org.eclipse.jface.dialogs.MessageDialog.openWarning(
                        getSite().getShell(), "Trace Compass CTF import unavailable", message);
                return;
            }
            showStatus("Trace Compass imported saved CTF directory: " + ctf);
            PlatformUI.getWorkbench().showPerspective(
                    TRACING_PERSPECTIVE, getSite().getWorkbenchWindow());
        } catch (Exception error) {
            String message = "Trace Compass import failed: "
                    + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage())
                    + ". Use Inspect saved CTF events in Workbench. No new capture is needed.";
            showStatus(message);
            org.eclipse.jface.dialogs.MessageDialog.openError(
                    getSite().getShell(), "Trace Compass import failed", message);
        }
    }

    private void chooseCapture() {
        var dialog = new FileDialog(getSite().getShell(), SWT.OPEN);
        dialog.setText("Select capture.json from a saved Zephyr CTF snapshot");
        dialog.setFilterNames(new String[] { "Zephyr capture.json", "All files" });
        dialog.setFilterExtensions(new String[] { "capture.json", "*" });
        String chosen = dialog.open();
        if (chosen == null) return;
        Path file = Path.of(chosen).toAbsolutePath().normalize();
        if (file.getFileName() == null || !"capture.json".equals(file.getFileName().toString())
                || !Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            showStatus("Select capture.json inside a saved trace-* directory.");
            return;
        }
        selectCapture(file.getParent());
    }

    private void latest() {
        IProject selected = project();
        if (selected == null) {
            showStatus("Select an imported Zephyr project or its active Debug frame, "
                    + "then choose latest saved capture.");
            return;
        }
        try {
            var found = TraceCaptureWorkflow.latest(selected);
            if (found.isEmpty()) {
                showStatus("No saved CTF under " + selected.getName()
                        + "/.zew-traces; capture RAM CTF explicitly first.");
                return;
            }
            selectCapture(found.get().getParent());
        } catch (IOException error) {
            showStatus("Cannot find saved capture: " + error.getMessage());
        }
    }

    private void selectCapture(Path path) {
        if (path == null || !TraceCaptureWorkflow.isSavedCtf(path.resolve("ctf"))
                || !Files.isRegularFile(path.resolve("capture.json"))) {
            savedCapture = null;
            selectionMessage = "No verified capture selected.";
            showStatus("Select a saved trace-* directory containing capture.json and "
                    + "ctf/metadata + ctf/channel0_0. Hashes are verified before handoff.");
            return;
        }
        savedCapture = path;
        selectionMessage = "Selected capture (not yet verified): " + path;
        showStatus("Capture selected. Inspect events in Workbench without Trace Compass, "
                + "or explicitly open the optional standalone viewer.");
    }

    /** Built-in read-only viewing remains usable even when Trace Compass is absent. */
    private void inspectSavedTrace() {
        IProject selected = project();
        if (savedCapture == null || selected == null) {
            showStatus("Select a saved capture and its imported Zephyr application project.");
            return;
        }
        try {
            var view = (ThreadTimelineView) getSite().getPage().showView(ThreadTimelineView.ID);
            view.displayProject(selected);
            view.loadSavedCapture(savedCapture.resolve("ctf"));
            showStatus("Opening saved CTF in Workbench Thread Timeline > Observed CTF Events. "
                    + "RAM-buffer-full traces can show events but not qualified CPU percentages.");
        } catch (org.eclipse.ui.PartInitException error) {
            showStatus("Could not open native CTF event viewer: " + error.getMessage());
        }
    }

    /**
     * Exit 2 is an expected optional-viewer absence, not corrupt CTF.
     * Require one unambiguous bridge status and its matching exit code.
     * Other codes or truncated output remain failures, never success.
     */
    static String classifyHandoff(String output, int exitCode, boolean truncated) throws IOException {
        if (truncated || output == null || output.length() > 16_384)
            throw new IOException("Trace Compass bridge returned incomplete or oversized output.");
        Matcher status = BRIDGE_STATUS.matcher(output);
        if (!status.find()) throw new IOException("Trace Compass bridge omitted its status.");
        String value = status.group(1);
        if (status.find()) throw new IOException("Trace Compass bridge reported multiple statuses.");
        if (exitCode == 0 && "launch-requested".equals(value)) return value;
        if (exitCode == 2 && "viewer-unavailable".equals(value)) return value;
        throw new IOException("Trace Compass bridge returned unexpected status " + value
                + " (exit " + exitCode + ").");
    }

    private void chooseExecutable() {
        var dialog = new FileDialog(getSite().getShell(), SWT.OPEN);
        dialog.setText("Choose existing Trace Compass standalone executable");
        dialog.setFilterNames(new String[] { "Applications (*.exe)", "All files" });
        dialog.setFilterExtensions(new String[] { "*.exe", "*" });
        String chosen = dialog.open();
        if (chosen != null) {
            executablePath = chosen;
            if (standaloneExecutable != null && !standaloneExecutable.isDisposed())
                standaloneExecutable.setText(chosen);
            updatePresentation();
        }
    }

    /** Prevent a directory/typo being sent to the Python bridge as an executable. */
    static String standaloneExecutableIssue(String configured) {
        if (configured == null || configured.isBlank()) return null; // PATH / environment
        final Path candidate;
        try {
            candidate = Path.of(configured.strip());
        } catch (java.nio.file.InvalidPathException invalid) {
            return "Invalid standalone executable path. Browse to tracecompass.exe.";
        }
        if (Files.isDirectory(candidate))
            return "Selected path is a FOLDER, not an executable. "
                    + "Use 'Open CTF in installed Trace Compass' above; "
                    + "standalone mode requires an actual tracecompass.exe file.";
        if (!Files.isRegularFile(candidate, java.nio.file.LinkOption.NOFOLLOW_LINKS))
            return "Standalone executable does not exist: " + candidate
                    + ". Use the installed Trace Compass button above, "
                    + "or Browse to the actual tracecompass.exe.";
        return null;
    }

    private void openStandalone() {
        if (handoff != null) {
            showStatus("Trace Compass handoff already in progress.");
            return;
        }
        final Path capture = savedCapture;
        final IProject selected = project();
        if (capture == null || selected == null) {
            showStatus("Select a saved CTF capture and an imported Zephyr project "
                    + "to use its managed Python interpreter.");
            return;
        }
        final String executable = (standaloneExecutable == null
                ? executablePath : standaloneExecutable.getText()).strip();
        String executableIssue = standaloneExecutableIssue(executable);
        if (executableIssue != null) {
            showStatus(executableIssue);
            return; // no Python job, no misleading tool exit code 3
        }
        final java.util.Properties settings;
        try {
            settings = ProjectContext.settings(selected);
        } catch (Exception error) {
            showStatus("Managed Python setup unavailable: " + error.getMessage());
            return;
        }
        operationMessage = "Validating saved CTF and requesting standalone Trace Compass launch...";
        final var uiDisplay = getSite().getShell().getDisplay();
        Job job = new Job("Open verified saved Zephyr CTF in Trace Compass") {
            @Override protected IStatus run(IProgressMonitor monitor) {
                Path temporary = null;
                String outcome;
                IStatus result = Status.OK_STATUS;
                try {
                    temporary = Files.createTempDirectory("zew-trace-compass-");
                    var entry = Activator.getDefault().getBundle()
                            .getEntry("tools/rtos_analysis/trace_compass_bridge.py");
                    if (entry == null) throw new IOException(
                            "Installed Workbench is missing trace_compass_bridge.py.");
                    Path bridge = temporary.resolve("trace_compass_bridge.py");
                    try (var input = entry.openStream()) { Files.copy(input, bridge); }
                    var command = new ArrayList<String>();
                    command.add(settings.getProperty("python"));
                    command.add(bridge.toString());
                    command.add("--capture");
                    command.add(capture.toString());
                    command.add("--open");
                    if (!executable.isBlank()) {
                        command.add("--launcher");
                        command.add(executable);
                    }
                    var process = new ProcessRunner().run(command, temporary, Duration.ofSeconds(20),
                            monitor::isCanceled, ignored -> {},
                            ProjectContext.environment(settings));
                    String bridgeState;
                    try {
                        bridgeState = classifyHandoff(
                                process.output(), process.exitCode(), process.truncated());
                    } catch (IOException invalid) {
                        // Preserve the actual tool's diagnostic for malformed capture,
                        // corrupt receipt, invalid launcher or a Python failure.
                        process.requireCompleteOutput();
                        throw invalid;
                    }
                    if ("viewer-unavailable".equals(bridgeState)) {
                        outcome = "Saved CTF verified. No standalone tracecompass.exe found. "
                                + "This is NOT a CTF decode failure. Select an existing "
                                + "Trace Compass executable, or use Install Trace Compass "
                                + "in Eclipse / Open installed Tracing perspective. "
                                + "The native Workbench event viewer also works without it.";
                    } else {
                        outcome = "Standalone Trace Compass launch requested for "
                                + capture.resolve("ctf")
                                + ". Verify that the viewer imported the trace; "
                                + "the launch alone does not prove successful decoding.";
                    }
                    if (process.output().contains("\"capture_full\": true"))
                        outcome += " RAM tracing buffer is FULL: CPU/timing completeness is unavailable.";
                } catch (java.io.InterruptedIOException cancelled) {
                    result = Status.CANCEL_STATUS;
                    outcome = "Trace Compass handoff cancelled.";
                } catch (Exception error) {
                    outcome = "Trace Compass handoff unavailable: " + error.getMessage()
                            + ". For standalone use, choose an executable or configure ZEW_TRACE_COMPASS. "
                            + "For Eclipse use, install the official Trace Compass plug-ins.";
                    result = new Status(IStatus.ERROR, Activator.ID, outcome, error);
                } finally {
                    if (temporary != null) {
                        try (var files = Files.walk(temporary)) {
                            for (var path : files.sorted(Comparator.reverseOrder()).toList())
                                Files.deleteIfExists(path);
                        } catch (IOException ignored) { /* temp helper cleanup only */ }
                    }
                }
                String message = outcome;
                if (!uiDisplay.isDisposed()) uiDisplay.asyncExec(() -> {
                    if (disposed) return;
                    handoff = null;
                    showStatus(message);
                });
                return result;
            }
        };
        handoff = job;
        updatePresentation();
        job.setUser(true);
        job.schedule();
    }

    @Override public void setFocus() {
        if (browser != null && !browser.isDisposed()) browser.setFocus();
        else if (nativePerspective != null && !nativePerspective.isDisposed()) nativePerspective.setFocus();
    }

    @Override public void dispose() {
        disposed = true;
        if (handoff != null) handoff.cancel();
        super.dispose();
    }
}
