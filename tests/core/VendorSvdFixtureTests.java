// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.SvdDevice;
import io.github.niwantha33.zew.core.SvdAutoDiscovery;
import java.nio.file.Files;
import java.nio.file.Path;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/** Independently authored synthetic XML. Never a hardware register definition. */
public final class VendorSvdFixtureTests {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    // Real part identifiers exercise matching only. Register contents are invented.
    // Generate only inside disposable test directories, never ship an SVD.
    private static String fixture(String part) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!-- SPDX-License-Identifier: Apache-2.0 -->
                <!-- ZEW SYNTHETIC TEST ONLY: NOT A REAL DEVICE MAP -->
                <device>
                  <name>%s</name><description>Fictional parser fixture</description>
                  <addressUnitBits>8</addressUnitBits><size>32</size>
                  <peripherals>
                    <peripheral><name>ZEW_FAKE_A</name><baseAddress>0x1000</baseAddress>
                      <registers><register><name>ZEW_FAKE_MODE</name>
                        <description>Invented test mode</description>
                        <addressOffset>0x14</addressOffset><access>read-write</access>
                        <resetValue>0x0</resetValue>
                        <fields><field><name>ZEW_FAKE_SELECT</name>
                          <bitOffset>2</bitOffset><bitWidth>2</bitWidth>
                          <enumeratedValues><enumeratedValue><name>TEST_ONE</name>
                            <value>1</value></enumeratedValue></enumeratedValues>
                        </field></fields>
                      </register></registers>
                    </peripheral>
                    <peripheral derivedFrom="ZEW_FAKE_A">
                      <name>ZEW_FAKE_B</name><baseAddress>0x2000</baseAddress>
                    </peripheral>
                  </peripherals>
                </device>
                """.formatted(part);
    }

    private static void verifyParser(Path path, String part) throws Exception {
        SvdDevice device;
        try (var input = Files.newInputStream(path)) { device = SvdDevice.read(input); }
        check(device.name().equals(part), "exact test device identity");
        check(device.registers().size() == 2, "both synthetic blocks parsed");
        var register = device.registers().stream()
                .filter(r -> r.peripheral().equals("ZEW_FAKE_A")).findFirst().orElseThrow();
        check(register.name().equals("ZEW_FAKE_MODE")
                && register.address().equals(new BigInteger("1014", 16))
                && register.fields().size() == 1, "synthetic address and field");
        var field = register.fields().get(0);
        check(field.offset() == 2 && field.width() == 2
                && field.enumeratedValues().size() == 1
                && field.enumeratedValues().get(0).value().equals(BigInteger.ONE),
                "field bit layout and enumeration preserved");
        check(device.registers().stream().anyMatch(r -> r.peripheral().equals("ZEW_FAKE_B")
                && r.name().equals("ZEW_FAKE_MODE")
                && r.address().equals(new BigInteger("2014", 16))),
                "derivedFrom keeps offset at independent base");
    }

    public static void main(String[] args) throws Exception {
        var targets = Map.of(
                "nrf52840", "nrf52840dk/nrf52840",
                "rp2040", "rpi_pico/rp2040",
                "stm32f103", "nucleo_f103rb/stm32f103",
                "atsamd21g18a", "samd21_board/atsamd21g18a");
        Path root = Files.createTempDirectory("zew-synthetic-svd-matrix-");
        try {
            for (var entry : targets.entrySet()) {
                String part = entry.getKey(), target = entry.getValue();
                Path vendor = Files.createDirectories(root.resolve(part));
                Path candidate = vendor.resolve(part + ".svd");
                Files.writeString(candidate, fixture(part));
                verifyParser(candidate, part);
                var result = SvdAutoDiscovery.resolve(target, List.of(vendor), null);
                check(result.state() == SvdAutoDiscovery.State.MATCHED
                        && result.path() != null && Files.isSameFile(result.path(), candidate)
                        && result.registers() == 2 && !result.mappedByPack(),
                        "exact synthetic identity discovered for " + part);
                String foreignPart = part.equals("nrf52840") ? "rp2040" : "nrf52840";
                Files.writeString(candidate, fixture(foreignPart));
                var wrong = SvdAutoDiscovery.resolve(target, List.of(vendor), null);
                check(wrong.state() == SvdAutoDiscovery.State.MISSING
                        && wrong.path() == null && wrong.registers() == 0,
                        "wrong device content rejected despite exact filename: " + part);
                System.out.println("PASS synthetic exact-device discovery and wrong-model rejection: " + part);
            }
            Path pack = Files.createDirectories(root.resolve("pack"));
            Path svd = Files.createDirectories(pack.resolve("SVD")).resolve("STM32F103.svd");
            Files.writeString(svd, fixture("STM32F103"));
            Files.writeString(pack.resolve("ST.DFP.pdsc"),
                    "<package><devices><family Dfamily='STM32F1'>"
                    + "<device Dname='STM32F103'><debug svd='SVD/STM32F103.svd'/>"
                    + "</device></family></devices></package>");
            var mapped = SvdAutoDiscovery.resolve("nucleo_f103rb/stm32f103",
                    List.of(pack), pack.resolve("cache"));
            check(mapped.state() == SvdAutoDiscovery.State.MATCHED
                    && mapped.mappedByPack() && mapped.registers() == 2,
                    "synthetic exact-device PDSC selects synthetic register XML");
        } finally {
            try (var walk = Files.walk(root)) {
                for (var file : walk.sorted(java.util.Comparator.reverseOrder()).toList())
                    Files.deleteIfExists(file);
            }
        }
        System.out.println("VendorSvdFixtureTests PASS (synthetic only; no hardware qualification)");
    }
}
