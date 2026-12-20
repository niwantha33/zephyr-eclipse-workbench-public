// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class Rel01CallShapeTests {
    private static int checks;
    private static List<CodeFinding> scan(String source) {
        return new Rel01ReturnValueRule().check("sensor.c", List.of(source.split("\\R", -1)));
    }
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }
    public static void main(String[] args) {
        for (String source : List.of("spi_read(buf) + fallback();", "spi_read(buf) ? ok() : fail();",
                "spi_read(buf) == expected();", "spi_read(buf) && ready();",
                "spi_read(buf));", "spi_read((buf);", "spi_read(arr[0));", "spi_read((int[2]){1,2]); extra();",
                "spi_read(buf); process();", "int spi_read(uint8_t *buf, size_t len);",
                "int ret = spi_read(buf);", "if (spi_read(buf)) { handle(); }", "return spi_read(buf);",
                "#define FETCH spi_read(buf);", "// spi_read(buf);", "/* spi_read(buf); */",
                "log(\"spi_read(buf);\");", "process(buf);", "spi_read(\n buf);")) {
            check(scan(source).isEmpty(), "outside standalone call scope: " + source);
        }
        for (String source : List.of("spi_read(buf);", "spi_read(*ptr);", "spi_write(buf, count * size);",
                "spi_read(get_buffer(), len);", "spi_read(array[index()]);", "spi_read((int[]){1,2});",
                "spi_read(buf); // note", "spi_read(/* comment */ buf);", "open(\"a)b\");",
                "spi_read(" + "(".repeat(10000) + "buf" + ")".repeat(10000) + ");")) {
            check(scan(source).size() == 1, "discarded direct call");
        }
        var result = scan("// before\nspi_read(*ptr);\nreturn 0;").get(0);
        check(result.line() == 2 && result.ruleId().equals("REL-01")
                && result.severity() == CodeSeverity.REQUIRED, "location and severity preserved");
        var allocation = scan("malloc(size);").get(0);
        check(allocation.fix().contains("return value") && allocation.fix().contains("API contract")
                && !allocation.fix().contains("!= 0"), "no universal integer error convention");
        System.out.println("Rel01CallShapeTests PASS: " + checks + " checks");
    }
}
