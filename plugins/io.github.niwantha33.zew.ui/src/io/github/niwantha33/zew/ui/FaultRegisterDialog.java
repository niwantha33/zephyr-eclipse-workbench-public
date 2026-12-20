// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

/**
 * Collects fault register values typed or pasted by the user, for example
 * copied from a debugger at a halted fault. Values are checked by
 * {@code FaultRegisterInput} in core and decoded by the same offline
 * analysis as an imported fatal log. Nothing is read from hardware here.
 */
public final class FaultRegisterDialog extends Dialog {
    private Text input;
    private String entered = "";

    public FaultRegisterDialog(Shell parent) {
        super(parent);
    }

    @Override protected void configureShell(Shell shell) {
        super.configureShell(shell);
        shell.setText("Enter fault register values");
    }

    @Override protected Control createDialogArea(Composite parent) {
        var area = (Composite) super.createDialogArea(parent);
        area.setLayout(new GridLayout(1, false));
        var help = new Label(area, SWT.WRAP);
        help.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        help.setText("Type or paste one value per entry, for example:\n"
                + "PC=0x08000104  LR=0xFFFFFFF9  SP=0x20001000\n"
                + "CFSR=0x00008200  HFSR=0x40000000  BFAR=0x2000FFFF\n\n"
                + "Values are hexadecimal, with or without 0x. Supported names: R0-R12, SP, MSP, PSP, "
                + "LR, PC, XPSR, CFSR, HFSR, BFAR, MMFAR, EXC_RETURN. "
                + "Anything not understood is reported, not silently dropped. "
                + "Select the architecture in the view before or after entering values; "
                + "never choose Cortex-M for an ESP32 Xtensa/RISC-V dump.");
        input = new Text(area, SWT.MULTI | SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
        input.setFont(JFaceResources.getTextFont());
        var data = new GridData(SWT.FILL, SWT.FILL, true, true);
        data.widthHint = 560;
        data.heightHint = 180;
        input.setLayoutData(data);
        input.setFocus();
        return area;
    }

    @Override protected void okPressed() {
        entered = input.getText();
        super.okPressed();
    }

    public String enteredText() {
        return entered;
    }
}
