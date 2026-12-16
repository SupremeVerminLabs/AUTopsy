import io.github.autopsyobd.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class HwTestTest {
    static int n;

    static void yes(boolean c, String what) {
        n++;
        if (!c) throw new AssertionError("case " + n + ": " + what);
    }

    public static void main(String[] a) {
        List<String> dev = Arrays.asList("Tablet: Autel OTOFIX D1 Lite, Android 9", "Paired Bluetooth: Maxi-CVJ2S4CA1898 (scan tool interface)");
        Scan s = new Scan();
        s.connected = true;
        s.vin = "1HGCM82633A004352";
        s.adapterVolts = 14.1;
        s.can = true;
        s.stored = new ArrayList<>(Arrays.asList("P0171"));
        s.pending = new ArrayList<>();
        s.permanent = new ArrayList<>();
        s.supported.add(0x0C);
        s.live.put(0x0C, 775.0);
        Scan bad = new Scan();
        bad.notes.add("Adapter answered, but not like an ELM327-type adapter.");
        List<HwTest.Attempt> at = new ArrayList<>();
        at.add(new HwTest.Attempt("Bluetooth Classic: Maxi-CVJ2S4CA1898", null, "read failed, socket might closed or timeout, read ret: -1"));
        at.add(new HwTest.Attempt("Bluetooth LE: thing", bad, null));
        at.add(new HwTest.Attempt("Bluetooth Classic: OBDII", s, null));
        String r = HwTest.readout("AUTopsy 0.5", dev, at, true);
        yes(r.contains("RESULT: WORKED"), "worked verdict");
        yes(r.contains("OK    Bluetooth Classic: OBDII") && r.contains("FAIL  Bluetooth Classic: Maxi") && r.contains("opened, but Adapter answered"), "attempt lines");
        yes(r.contains("...004352") && !r.contains("1HGCM82633A004352"), "vin cut to last 6");
        yes(r.contains("14.1 V") && r.contains("1 (P0171)") && r.contains("Pending codes: none") && r.contains("775"), "car block");
        yes(r.contains("stopped at the first"), "early stop note");
        List<HwTest.Attempt> none = new ArrayList<>(at.subList(0, 2));
        String r2 = HwTest.readout("v", dev, none, false);
        yes(r2.contains("RESULT: NO CAR DATA") && !r2.contains("\nCAR\n"), "failure verdict, no car block");
        yes(HwTest.readout("v", dev, new ArrayList<HwTest.Attempt>(), false).contains("nothing was tried"), "empty");
        Scan half = new Scan();
        half.connected = true;
        List<HwTest.Attempt> h = new ArrayList<>();
        h.add(new HwTest.Attempt("x", half, null));
        yes(HwTest.verdict(h).startsWith("CONNECTED, but"), "connected without codes");
        System.out.println("all " + n + " hardware-test checks passed");
    }
}
