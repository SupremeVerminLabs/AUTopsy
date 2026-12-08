import io.github.autopsyobd.Obd;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;

public class ObdTest {
    static int n;
    static void eq(Object want, Object got) {
        n++;
        if (!Objects.equals(want, got)) throw new AssertionError("case " + n + ": want " + want + " got " + got);
    }
    public static void main(String[] a) {
        eq(Collections.emptyList(), Obd.codes("43 00\r\r", "43", true));
        eq(Arrays.asList("P0133"), Obd.codes("43 01 01 33\r", "43", true));
        eq(Arrays.asList("P0133"), Obd.codes("43 01 33 00 00 00 00\r", "43", false));
        eq(Arrays.asList("P0420", "C0035", "B1000", "U0100"),
           Obd.codes("00A\r0: 43 04 04 20 40 35\r1: 90 00 C1 00 00 00 00\r", "43", true));
        eq(Arrays.asList("P0171"), Obd.codes("43 00\r43 01 01 71\r", "43", true));
        eq(null, Obd.codes("NO DATA\r", "43", true));
        eq(null, Obd.codes("SEARCHING...\rUNABLE TO CONNECT\r", "47", false));
        eq(null, Obd.codes("43 03 01 33\r", "43", true));
        eq(3000, (Obd.pid("41 0C 2E E0\r", "0C", 2)[0] * 256 + Obd.pid("41 0C 2E E0\r", "0C", 2)[1]) / 4);
        eq(null, Obd.pid("NO DATA\r", "05", 1));
        eq(true, Obd.isCan("A6\r"));
        eq(false, Obd.isCan("A3\r"));
        eq(null, Obd.isCan("0\r"));
        System.out.println("all " + n + " checks passed");
    }
}
