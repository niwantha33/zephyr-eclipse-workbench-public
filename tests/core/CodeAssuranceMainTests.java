// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

public final class CodeAssuranceMainTests {
    private static int checks;
    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static void frame(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String run(String profile, String config, String source, boolean trailing)
            throws IOException {
        var payload = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(payload)) {
            frame(data, config);
            data.writeInt(1);
            frame(data, "app.c");
            frame(data, source);
            if (trailing) data.writeByte(0);
        }
        var originalIn = System.in;
        var originalOut = System.out;
        var output = new ByteArrayOutputStream();
        try (var capture = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setIn(new ByteArrayInputStream(payload.toByteArray()));
            System.setOut(capture);
            CodeAssuranceMain.main(new String[] {profile});
        } finally {
            System.setIn(originalIn);
            System.setOut(originalOut);
        }
        return output.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws IOException {
        String source = "void process(void) { strcpy(dst, src); }\n";
        String strict = run("strict", "", source, false);
        check(strict.contains("P\tR-03\tREQUIRED\ton\n"), "strict unsafe API floor");
        check(strict.contains("P\tR-05\tREQUIRED\ton\n"), "signoff policy");
        check(strict.contains("F\t0\tR-03\tREQUIRED\t1\n"), "real source rule reused");
        check(strict.endsWith("S\t0\tlexical-observation\nEND\n"), "complete protocol");
        check(!strict.contains("strcpy") && !strict.contains("dst"), "source not exported");
        String weakened = "off:\n  - R-03\nseverity:\n  REL-01: advisory\n"
                + "hp01-max-code-lines: 80\nhp02-exclude:\n  - src\n";
        strict = run("strict", weakened, source, false);
        for (String id : new String[] {"rules-disabled", "required-severity-downgrade",
                "relaxed-readability-limits", "naming-exceptions"}) {
            check(strict.contains("D\t" + id + "\n"), "deviation " + id);
        }
        check(strict.contains("L\t40\t10\t3\n") && strict.contains("F\t0\tR-03\tREQUIRED\t1\n"),
                "weakened config cannot disable strict finding");
        String advisory = run("advisory", weakened, source, false);
        check(advisory.contains("P\tR-03\tADVISORY\toff\n")
                && !advisory.contains("F\t0\tR-03"), "advisory retains project behavior");
        check(run("strict", "version: 99\n", source, false)
                .contains("D\tconfig-invalid-or-unsupported\n"), "unsupported config visible");
        check(run("strict", "", "#if X\n" + source + "#endif\n", false)
                .contains("S\t0\tpartial-observation\n"), "conditional input reported partial");
        check(run("strict", "", "void f() { " + "strcpy(dst, src); ".repeat(600) + " }", false)
                .contains("S\t0\ttruncated\n"), "finding-cap boundary reported");
        try {
            run("strict", "", source, true);
            throw new AssertionError("trailing frame accepted");
        } catch (IOException expected) {
            checks++;
        }
        System.out.println("CodeAssuranceMainTests PASS: " + checks + " checks");
    }
}
