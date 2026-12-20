// SPDX-License-Identifier: Apache-2.0
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import io.github.niwantha33.zew.ui.DtsGraphModel;

/** Evidence safety and focused layout without an Eclipse installation. */
public final class DtsGraphModelTests {
    private static final String SHA = "a".repeat(64);
    private static void check(boolean truth, String message) {
        if (!truth) throw new AssertionError("DTS GRAPH: " + message);
        System.out.println("PASS DTS GRAPH: " + message);
    }
    private static String line(String kind, String... fields) {
        StringBuilder result = new StringBuilder(kind);
        for (String field : fields) {
            result.append("\t").append(Base64.getEncoder()
                    .encodeToString(field.getBytes(StandardCharsets.UTF_8)));
        }
        return result.append("\n").toString();
    }
    private static String fixture() {
        return "ZEW-DTSGRAPH-1\n"
                + line("S", "built", SHA, "real dtlib/edtlib")
                + line("N", "/", "/", "okay (default)", "", "", "1")
                + line("N", "/soc", "soc", "okay (default)", "", "", "4")
                + line("N", "/soc/gpio@4000", "gpio@4000", "okay", "ti,mspm0-gpio",
                        "gpioa", "19")
                + line("N", "/leds", "leds", "okay", "gpio-leds", "", "44")
                + line("N", "/leds/my_red_led", "my_red_led", "okay", "",
                        "red_led", "51")
                + line("E", "/leds/my_red_led", "/soc/gpio@4000", "gpio", "gpios",
                        "[0] pin=22");
    }
    @FunctionalInterface private interface Navigation { void run() throws Exception; }

    private static void rejectsNavigation(Navigation navigation, String message) throws Exception {
        try {
            navigation.run();
            throw new AssertionError(message);
        } catch (java.io.IOException expected) {
            check(true, message);
        }
    }

    private static void verifyNavigation() throws Exception {
        Path root = java.nio.file.Files.createTempDirectory("zew-register-navigation-");
        try {
            Path application = java.nio.file.Files.createDirectories(root.resolve("app"));
            Path build = java.nio.file.Files.createDirectories(application.resolve("build"));
            Path generated = java.nio.file.Files.createDirectories(build.resolve("zephyr")).resolve("zephyr.dts");
            byte[] content = "/dts-v1/;\n/ {};\n".getBytes(StandardCharsets.UTF_8);
            java.nio.file.Files.write(generated, content);
            String hash = java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(content));
            var snapshot = DtsGraphModel.parse(fixture().replace(
                    line("S", "built", SHA, "real dtlib/edtlib"),
                    line("S", "built", hash, "synthetic navigation fixture")), generated);
            var node = snapshot.nodes().get(0);
            DtsGraphModel.verifyRegisterNavigation(snapshot, node, application, build, build);
            check(true, "unchanged exact-build graph permits navigation");
            var unknown = new DtsGraphModel.Node("/unknown", "unknown", "okay", "", "", 1);
            rejectsNavigation(() -> DtsGraphModel.verifyRegisterNavigation(
                    snapshot, unknown, application, build, build), "unobserved node cannot navigate");
            Path other = java.nio.file.Files.createDirectories(application.resolve("other-build"));
            rejectsNavigation(() -> DtsGraphModel.verifyRegisterNavigation(
                    snapshot, node, application, build, other), "changed active profile blocks navigation");
            Path external = java.nio.file.Files.createDirectories(root.resolve("foreign"));
            rejectsNavigation(() -> DtsGraphModel.verifyRegisterNavigation(
                    snapshot, node, application, external, external), "foreign build blocks navigation");
            Path wrong = java.nio.file.Files.write(build.resolve("other.dts"), content);
            var wrongSnapshot = new DtsGraphModel.Snapshot(snapshot.state(), snapshot.explanation(),
                    hash, wrong, snapshot.nodes(), snapshot.edges());
            rejectsNavigation(() -> DtsGraphModel.verifyRegisterNavigation(
                    wrongSnapshot, node, application, build, build), "identical bytes at a different DTS path rejected");
            var stamp = java.nio.file.Files.getLastModifiedTime(generated);
            byte[] changed = content.clone();
            changed[0] ^= 1;
            java.nio.file.Files.write(generated, changed);
            java.nio.file.Files.setLastModifiedTime(generated, stamp);
            rejectsNavigation(() -> DtsGraphModel.verifyRegisterNavigation(
                    snapshot, node, application, build, build), "same-size same-time DTS edit blocks navigation");
            java.nio.file.Files.write(generated, content);
            Path overlay = java.nio.file.Files.writeString(application.resolve("app.overlay"), "/* test */");
            java.nio.file.Files.setLastModifiedTime(overlay, java.nio.file.attribute.FileTime.fromMillis(
                    java.nio.file.Files.getLastModifiedTime(generated).toMillis() + 60_000));
            rejectsNavigation(() -> DtsGraphModel.verifyRegisterNavigation(
                    snapshot, node, application, build, build), "newer application overlay blocks navigation");
            java.nio.file.Files.delete(overlay);
            DtsGraphModel.verifyRegisterNavigation(snapshot, node, application, build, build);
            check(true, "restoring exact evidence permits navigation again");
        } finally {
            try (var walk = java.nio.file.Files.walk(root)) {
                for (var path : walk.sorted(java.util.Comparator.reverseOrder()).toList())
                    java.nio.file.Files.deleteIfExists(path);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        verifyNavigation();
        var source = Path.of("/fake/zephyr/zephyr.dts");
        var snapshot = DtsGraphModel.parse(fixture(), source);
        check(snapshot.observed() && snapshot.nodes().size() == 5
                && snapshot.edges().size() == 1, "verified observation is accepted");
        check(snapshot.generated().equals(source) && SHA.equals(snapshot.sha256()),
                "observed graph retains exact generated source and SHA identity");
        var layout = DtsGraphModel.focus(snapshot, "/leds/my_red_led");
        check("/leds/my_red_led".equals(layout.focus())
                && layout.cards().stream().anyMatch(c -> c.node().path().equals("/soc/gpio@4000")),
                "focused red LED includes its real GPIO controller");
        check(layout.edges().stream().anyMatch(e -> e.kind().equals("gpio")
                && e.source().equals("/leds/my_red_led")
                && e.target().equals("/soc/gpio@4000")),
                "dashed GPIO reference uses exactly resolved target, not arbitrary numeric cells");
        check(layout.edges().stream().anyMatch(e -> e.kind().equals("hierarchy")
                && e.source().equals("/leds") && e.target().equals("/leds/my_red_led")),
                "solid hierarchy edge is independently derived from observed paths");
        check(DtsGraphModel.focus(snapshot, "/unknown").cards().size() > 0,
                "missing focus is safe and uses actual existing root/SoC node");
        try {
            snapshot.nodes().clear();
            throw new AssertionError("mutable DTS evidence");
        } catch (UnsupportedOperationException expected) {
            check(true, "observations are immutable");
        }
        String unknown = fixture().replace(line("E", "/leds/my_red_led",
                "/soc/gpio@4000", "gpio", "gpios", "[0] pin=22"),
                line("E", "/leds/my_red_led", "/soc/gpio@ffff", "gpio", "gpios", "[0] pin=22"));
        check(!DtsGraphModel.parse(unknown, source).observed(),
                "unresolved phandle destinations fail closed");
        check(!DtsGraphModel.parse(fixture().replace(line("S", "built", SHA, "real dtlib/edtlib"),
                line("S", "unavailable", "", "not built")), source).observed(),
                "no-build result cannot contain claimed nodes");
        check(!DtsGraphModel.parse(fixture().replace(
                line("E", "/leds/my_red_led", "/soc/gpio@4000", "gpio", "gpios",
                        "[0] pin=22"),
                line("E", "/leds/my_red_led", "/soc/gpio@4000", "fiction", "gpios",
                        "[0] pin=22")), source).observed(),
                "unrecognized relationship types cannot enter hardware graph");
        check(!DtsGraphModel.parse(fixture() + line("N", "/soc", "soc", "okay",
                "", "", "4"), source).observed(),
                "duplicate node paths reject inconsistent snapshots");
        // The observer's wire protocol promises UTF-8, not a best-effort
        // replacement decode. Corrupt bytes must not form a valid node identity.
        String invalidUtf8 = Base64.getEncoder().encodeToString(new byte[] {(byte) 0xc3, 0x28});
        String validName = Base64.getEncoder().encodeToString("invalid-name".getBytes(StandardCharsets.UTF_8));
        String malformedName = line("N", "/invalid-name", "invalid-name", "okay", "", "", "90")
                .replace("\t" + validName + "\t", "\t" + invalidUtf8 + "\t");
        check(!DtsGraphModel.parse(fixture() + malformedName, source).observed(),
                "malformed UTF-8 cannot enter graph fields");
        String corruptReason = line("S", "built", SHA, "invalid-name")
                .replace("\t" + validName + "\n", "\t" + invalidUtf8 + "\n");
        check(!DtsGraphModel.parse(fixture().replace(
                line("S", "built", SHA, "real dtlib/edtlib"), corruptReason), source).observed(),
                "malformed UTF-8 in status explanation fails closed");
        for (String path : java.util.List.of("/soc/.", "/soc/..", "/soc/", "/soc//extra",
                "/soc/../extra", "/soc/./extra", "/soc/bad\u0000name", "/soc/bad\nname")) {
            var invalid = DtsGraphModel.parse(fixture()
                    + line("N", path, "invalid", "okay", "", "", "90"), source);
            check(!invalid.observed() && invalid.nodes().isEmpty() && invalid.edges().isEmpty(),
                    "ambiguous or control-character path fails closed");
        }
        var dotted = DtsGraphModel.parse(fixture()
                + line("N", "/soc/device.name@1234", "device.name@1234", "okay",
                        "", "", "90"), source);
        check(dotted.observed(), "ordinary dotted node names remain valid");
        var unicode = DtsGraphModel.parse(fixture().replace(
                line("S", "built", SHA, "real dtlib/edtlib"),
                line("S", "built", SHA, "Valid UTF-8: Ω")), source);
        check(unicode.observed() && unicode.explanation().equals("Valid UTF-8: Ω"),
                "valid non-ASCII evidence text is preserved");
        var channelSnapshot = DtsGraphModel.parse(fixture()
                + line("E", "/leds/my_red_led", "/soc/gpio@4000", "io-channel", "io-channels", "[0] input=7")
                + line("E", "/leds/my_red_led", "/soc/gpio@4000", "pwm", "pwms", "[0] channel=2 period=1000 flags=0"), source);
        check(channelSnapshot.observed() && channelSnapshot.edges().size() == 3
                && channelSnapshot.edges().stream().anyMatch(e -> e.kind().equals("io-channel"))
                && channelSnapshot.edges().stream().anyMatch(e -> e.kind().equals("pwm")),
                "typed logical controller references survive the graph protocol");
        var noBuild = DtsGraphModel.parse("ZEW-DTSGRAPH-1\n"
                + line("S", "no-build", "", "Build required"), source);
        check(!noBuild.observed() && DtsGraphModel.focus(noBuild, "/").cards().isEmpty(),
                "no-build always renders a truthful empty graph");
    }
}
