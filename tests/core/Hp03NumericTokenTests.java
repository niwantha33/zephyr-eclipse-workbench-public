// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.List;

public final class Hp03NumericTokenTests {
    private static int checks;
    private static List<CodeFinding> scan(String source) {
        return new Hp03MagicNumberRule().check("sensor.c", List.of(source.split("\\R", -1)));
    }
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }
    public static void main(String[] args) {
        for (String literal : List.of("1e-3", "2E+8", "3e4", "3.25f", ".75F", "8.",
                "0x1.fp-4", "0X2P+3L", "2.0e-5f", "0.125", "0e+9")) {
            check(scan("sample(" + literal + ");").isEmpty(), "floating token: " + literal);
        }
        for (String literal : List.of("2", "500", "42U", "0xFFu", "077", "18446744073709551615ULL")) {
            var result = scan("sample(" + literal + ");");
            check(result.size() == 1 && result.get(0).message().contains("'" + literal + "'"),
                    "integer token: " + literal);
        }
        for (String source : List.of("sample(0, 1U, 0x1UL);", "sample(channel2);", "sample(gain_5);",
                "#define SAMPLE_RATE 500", "case 9:", "SENSOR_MODE = 3,", "int buf[8];",
                "// sample(500);", "/* sample(500); */", "log(\"500\");", "sample('9');",
                "sample(0b1010);", "sample(2suffix);")) {
            check(scan(source).isEmpty(), "existing exemption or unsupported token: " + source);
        }
        var mixed = scan("// 100\nsample(1e-3, 42, 99);\nlog(\"400\");");
        check(mixed.size() == 1 && mixed.get(0).line() == 2
                && mixed.get(0).message().contains("'42'")
                && mixed.get(0).severity() == CodeSeverity.ADVISORY, "first real integer and original location");
        check(scan("sample(0x1e + 5);").get(0).message().contains("'0x1e'"), "hex integer before spaced operator");
        check(scan("sample(2+3);").get(0).message().contains("'2'"), "adjacent arithmetic");
        check(scan("sample(1e-3+7);").get(0).message().contains("'7'"), "integer after exponent");
        check(scan("sample(2." + "0".repeat(100000) + "f);").isEmpty(), "long float without stack overflow");
        System.out.println("Hp03NumericTokenTests PASS: " + checks + " checks");
    }
}
