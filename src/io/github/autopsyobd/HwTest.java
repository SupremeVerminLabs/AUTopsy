package io.github.autopsyobd;

import java.util.List;
import java.util.Map;

/** Builds the one-screen readout for the hardware test. Pure text; the Android side gathers the facts. */
public final class HwTest {
    public static final class Attempt {
        public final String what;
        public final Scan scan; // null when the connection never opened
        public final String error;

        public Attempt(String what, Scan scan, String error) {
            this.what = what;
            this.scan = scan;
            this.error = error;
        }

        boolean ok() {
            return scan != null && scan.connected;
        }
    }

    private HwTest() {
    }

    static String shorten(String s, int max) {
        if (s == null) return "";
        String one = s.replaceAll("\\s+", " ").trim();
        return one.length() <= max ? one : one.substring(0, max - 1) + "…";
    }

    private static String list(List<String> l) {
        if (l == null) return "not read";
        if (l.isEmpty()) return "none";
        StringBuilder b = new StringBuilder(l.size() + " (");
        for (int i = 0; i < l.size(); i++) b.append(i == 0 ? "" : ", ").append(l.get(i));
        return b.append(')').toString();
    }

    /** The verdict line alone, for coloring. */
    public static String verdict(List<Attempt> attempts) {
        for (Attempt a : attempts) {
            if (a.ok()) return a.scan.stored == null ? "CONNECTED, but no code data came back" : "WORKED: read data from the car";
        }
        return "NO CAR DATA: nothing answered like an OBD2 adapter";
    }

    /** Short readout meant to fit one screenshot. The VIN is cut to its last 6 characters. */
    public static String readout(String version, List<String> deviceLines, List<Attempt> attempts, boolean stoppedEarly) {
        StringBuilder b = new StringBuilder();
        b.append("AUTopsy hardware test  -  ").append(version).append('\n');
        b.append("RESULT: ").append(verdict(attempts)).append("\n\n");
        b.append("TABLET\n");
        for (String l : deviceLines) b.append("  ").append(l).append('\n');
        b.append("\nCONNECTIONS TRIED\n");
        if (attempts.isEmpty()) b.append("  nothing was tried\n");
        Scan car = null;
        for (Attempt a : attempts) {
            if (a.ok()) {
                b.append("  OK    ").append(a.what).append('\n');
                if (car == null) car = a.scan;
            } else if (a.scan != null) {
                b.append("  FAIL  ").append(a.what).append(" - opened, but ")
                    .append(a.scan.notes.isEmpty() ? "no usable reply" : shorten(a.scan.notes.get(0), 80)).append('\n');
            } else {
                b.append("  FAIL  ").append(a.what).append(" - ").append(shorten(a.error, 80)).append('\n');
            }
        }
        if (stoppedEarly) b.append("  (stopped at the first one that worked)\n");
        if (car != null) {
            b.append("\nCAR\n");
            String vin = car.vin;
            b.append("  VIN: ").append(vin == null ? "not read" : vin.length() > 6 ? "..." + vin.substring(vin.length() - 6) : vin).append('\n');
            b.append("  Adapter voltage: ").append(car.adapterVolts == null ? "not read" : car.adapterVolts + " V").append('\n');
            b.append("  Protocol: ").append(car.can == null ? "unknown" : car.can ? "CAN" : "not CAN").append('\n');
            b.append("  Stored codes: ").append(list(car.stored)).append('\n');
            b.append("  Pending codes: ").append(list(car.pending)).append('\n');
            b.append("  Permanent codes: ").append(list(car.permanent)).append('\n');
            b.append("  Live PIDs supported: ").append(car.supported.size()).append('\n');
            if (!car.live.isEmpty()) {
                b.append("  Live now:");
                int n = 0;
                for (Map.Entry<Integer, Double> e : car.live.entrySet()) {
                    Pids.Def d = Pids.get(e.getKey());
                    if (d == null) continue;
                    if (n++ >= 6) break;
                    b.append("\n    ").append(d.name).append(": ").append(Pids.format(d, e.getValue()));
                }
                b.append('\n');
            }
        }
        return b.toString();
    }
}
