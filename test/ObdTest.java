import io.github.autopsyobd.Obd;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
import io.github.autopsyobd.DemoLink;
import io.github.autopsyobd.Pids;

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
        // supported PID blocks
        eq(true, Obd.supported("41 00 BE 3F A8 13\r", 0).containsAll(Arrays.asList(1, 3, 4, 5, 6, 7, 11, 12, 13, 14, 15, 16, 17, 19, 21, 28, 31, 32)));
        eq(false, Obd.supported("41 00 BE 3F A8 13\r", 0).contains(2));
        eq(null, Obd.supported("NO DATA\r", 0));
        eq(true, Obd.supported("41 20 00 00 00 01\r", 0x20).contains(0x40));
        // voltage
        eq(14.1, Obd.volts("14.1V\r"));
        eq(null, Obd.volts("?\r"));
        // VIN, CAN multi-frame and old-style single frames
        eq("DEMOVIN1234567890", Obd.vin(new DemoLink().sendQuiet("0902")));
        eq("1HGCM82633A004352", Obd.vin("49 02 01 00 00 00 31\r49 02 02 48 47 43 4D\r49 02 03 38 32 36 33\r49 02 04 33 41 30 30\r49 02 05 34 33 35 32\r"));
        eq(null, Obd.vin("NO DATA\r"));
        // mode 02
        eq("P0171", Obd.freezeDtc("42 02 00 01 71\r"));
        eq("P0000", Obd.freezeDtc("42 02 00 00 00\r"));
        eq(null, Obd.freezeDtc("NO DATA\r"));
        eq(1000, (Obd.freeze("42 0C 00 0F A0\r", "0C", 2)[0] * 256 + Obd.freeze("42 0C 00 0F A0\r", "0C", 2)[1]) / 4);
        // readiness: light on, 1 code, evap incomplete
        int[] st = {0x81, 0x07, 0x65, 0x04};
        eq(true, Obd.mil(st));
        eq(1, Obd.reportedCodeCount(st));
        StringBuilder ms = new StringBuilder();
        for (Obd.Monitor m : Obd.monitors(st)) ms.append(m.name).append(m.complete ? "+" : "-").append(';');
        eq("Misfire+;Fuel system+;Components+;Catalyst+;Evap system-;O2 sensor+;O2 sensor heater+;", ms.toString());
        // decoding
        eq(-40.0, Pids.decode(0x05, new int[] {0}));
        eq(0.0, Pids.decode(0x07, new int[] {128}));
        eq(14.172, Pids.decode(0x42, new int[] {0x37, 0x5C}));
        eq("92 C (198 F)", Pids.format(Pids.get(0x05), 92));
        System.out.println("all " + n + " checks passed");
    }
}
