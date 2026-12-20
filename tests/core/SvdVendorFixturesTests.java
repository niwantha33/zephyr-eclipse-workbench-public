// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.SvdDevice;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.math.BigInteger;

/** Original fictional register layouts. No real device map or hardware evidence. */
public final class SvdVendorFixturesTests {
    private static void check(boolean yes, String message) {
        if (!yes) throw new AssertionError(message);
    }
    private static SvdDevice read(String name, String first, String second) throws Exception {
        String xml = """
                <device><name>%s</name><addressUnitBits>8</addressUnitBits>
                  <size>32</size><access>read-write</access>
                  <peripherals>
                    <peripheral><name>%s</name><baseAddress>0x1000</baseAddress>
                      <registers><register><name>FAKE_CTRL</name><addressOffset>0x20</addressOffset>
                        <resetValue>0x5</resetValue><fields>
                          <field><name>FAKE_MODE</name><bitRange>[3:1]</bitRange></field>
                        </fields>
                      </register></registers>
                    </peripheral>
                    <peripheral derivedFrom="%s"><name>%s</name><baseAddress>0x3000</baseAddress></peripheral>
                    <peripheral><name>FAKE_INFO</name><baseAddress>0x5000</baseAddress>
                      <registers><register><name>FAKE_ID</name><addressOffset>0x4</addressOffset>
                        <access>read-only</access><resetValue>0xB</resetValue>
                      </register></registers>
                    </peripheral>
                  </peripherals>
                </device>
                """.formatted(name, first, first, second);
        return SvdDevice.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }
    private static void verify(String name, String first, String second) throws Exception {
        var device = read(name, first, second);
        check(name.equals(device.name()), "fictional device identity");
        check(device.registers().size() == 3, "all original and inherited registers");
        var base = device.registers().stream().filter(r -> r.peripheral().equals(first)).findFirst().orElseThrow();
        var derived = device.registers().stream().filter(r -> r.peripheral().equals(second)).findFirst().orElseThrow();
        check(base.address().equals(new BigInteger("1020", 16)), "base register address");
        check(derived.address().equals(new BigInteger("3020", 16)), "inherited register relocated");
        check(derived.name().equals(base.name()) && derived.reset().equals(BigInteger.valueOf(5)),
                "derived name and reset retained");
        check(derived.fields().size() == 1 && derived.fields().get(0).offset() == 1
                && derived.fields().get(0).width() == 3, "inherited field layout");
        var info = device.registers().stream().filter(r -> r.peripheral().equals("FAKE_INFO")).findFirst().orElseThrow();
        check(info.address().equals(new BigInteger("5004", 16)) && info.readable()
                && !info.writable(), "independent read-only metadata register");
    }
    public static void main(String[] args) throws Exception {
        verify("zew_fictional_a", "FAKE_A", "FAKE_A_ALIAS");
        verify("zew_fictional_b", "FAKE_B", "FAKE_B_ALIAS");
        System.out.println("SvdVendorFixturesTests PASS (fictional XML only)");
    }
}
