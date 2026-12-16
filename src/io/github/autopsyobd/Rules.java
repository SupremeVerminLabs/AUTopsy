package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Fixed checks run on a scan. Thresholds are general rules of thumb, not factory specifications. */
public final class Rules {
    public static final String MEASURED = "MEASURED";
    public static final String RULE_OF_THUMB = "RULE_OF_THUMB";
    public static final String SCREEN_TEXT = "SCREEN_TEXT";

    public static final class Finding {
        public final String severity; // ALERT, CHECK, INFO
        public final String label;
        public final String title;
        public final String detail;

        Finding(String severity, String label, String title, String detail) {
            this.severity = severity;
            this.label = label;
            this.title = title;
            this.detail = detail;
        }

        int rank() {
            return severity.equals("ALERT") ? 0 : severity.equals("CHECK") ? 1 : 2;
        }
    }

    private static String fmt(int pid, double v) {
        return Pids.format(Pids.get(pid), v);
    }

    public static List<Finding> evaluate(Scan s) {
        List<Finding> f = new ArrayList<>();
        if (!s.connected) {
            f.add(new Finding("CHECK", MEASURED, "No car data: the scan did not connect",
                "Nothing was read from the car, so this is not a clean bill of health. The notes say why."));
            return f;
        }
        Double rpm = s.live.get(0x0C);
        boolean running = rpm != null && rpm > 400;
        boolean off = rpm != null && rpm < 50;

        codeFinding(f, "Stored", s.stored, "ALERT",
            "A fault was confirmed and saved. A code names a fault condition, not necessarily a failed part.");
        codeFinding(f, "Pending", s.pending, "CHECK",
            "Seen once but not yet confirmed, so usually no warning light yet. Worth chasing on a repeat-visit car.");
        codeFinding(f, "Permanent", s.permanent, "CHECK",
            "These only clear after the car re-tests the system itself and passes; clearing with a scan tool does not remove them.");
        if (s.status != null && Obd.mil(s.status) && s.stored != null && s.stored.isEmpty()) {
            f.add(new Finding("CHECK", MEASURED, "Warning light is on but no stored code was read",
                "The engine computer reports the light on with " + Obd.reportedCodeCount(s.status)
                + " code(s), yet none came back. Check other modules with the factory-level scanner."));
        }

        Double warm = s.live.get(0x30), dist = s.live.get(0x31);
        boolean cleared = (warm != null && warm <= 10) || (dist != null && dist <= 100);
        if (cleared) {
            f.add(new Finding("CHECK", RULE_OF_THUMB, "Memory may have been cleared recently",
                (warm != null ? fmt(0x30, warm) + " warm-ups" : "") + (warm != null && dist != null ? ", " : "")
                + (dist != null ? fmt(0x31, dist) + " since codes were cleared. " : ". ")
                + "A fault that was cleared can take several drive cycles to come back, so a clean scan does not mean it is fixed."));
        }

        if (s.status != null) {
            List<String> incomplete = new ArrayList<>();
            for (Obd.Monitor m : Obd.monitors(s.status)) if (!m.complete) incomplete.add(m.name);
            if (!incomplete.isEmpty()) {
                f.add(new Finding("INFO", MEASURED, "Readiness monitors not complete: " + join(incomplete),
                    "Those self-tests have not run yet, so faults in those systems cannot show yet."
                    + (cleared ? " This fits the recent clear above." : "")));
            }
        }

        Double ecuV = s.live.get(0x42);
        Double v = ecuV != null ? ecuV : s.adapterVolts;
        if (v != null) {
            String src = ecuV != null ? "engine computer" : "adapter";
            if (running && v < 13.2) {
                f.add(new Finding("CHECK", RULE_OF_THUMB, String.format(Locale.US, "Charging voltage low: %.1f V with engine running", v),
                    "Read by the " + src + ". Typical output is about 13.5 to 14.8 V. Test the battery, belt, alternator and cable connections."));
            } else if (running && v > 15.0) {
                f.add(new Finding("ALERT", RULE_OF_THUMB, String.format(Locale.US, "Charging voltage high: %.1f V with engine running", v),
                    "Read by the " + src + ". Over about 15 V can damage the battery and electronics. Test the alternator regulator."));
            } else if (off && v < 12.4) {
                f.add(new Finding("CHECK", RULE_OF_THUMB, String.format(Locale.US, "Battery voltage low: %.1f V with engine off", v),
                    "Read by the " + src + ". Low voltage can cause odd module faults; charge and load-test before chasing other codes."));
            }
        }
        if (ecuV != null && s.adapterVolts != null && Math.abs(ecuV - s.adapterVolts) > 0.5) {
            f.add(new Finding("CHECK", RULE_OF_THUMB, "Adapter and engine computer voltages disagree",
                String.format(Locale.US, "%.1f V at the adapter vs %.2f V at the computer. Possible voltage drop at the port or ground, or an inaccurate adapter.", s.adapterVolts, ecuV)));
        }

        trim(f, s, 0x06, 0x07, "bank 1");
        trim(f, s, 0x08, 0x09, "bank 2");

        Double cool = s.live.get(0x05), runtime = s.live.get(0x1F);
        if (cool != null && cool >= 112) {
            f.add(new Finding("ALERT", RULE_OF_THUMB, "Coolant very hot: " + fmt(0x05, cool), "Shut down and check cooling before continuing."));
        } else if (cool != null && cool >= 105) {
            f.add(new Finding("CHECK", RULE_OF_THUMB, "Coolant running hot: " + fmt(0x05, cool), "Higher than a normal operating range; check fans, level and thermostat."));
        }
        if (running && runtime != null && runtime >= 600 && cool != null && cool < 70) {
            f.add(new Finding("CHECK", RULE_OF_THUMB, "Engine slow to warm: " + fmt(0x05, cool) + " after " + String.format(Locale.US, "%.0f", runtime / 60) + " min running",
                "Possible thermostat stuck open or a coolant sensor reading low. Compare with a scan tool thermometer or infrared reading."));
        }

        Double map = s.live.get(0x0B), baro = s.live.get(0x33);
        if (off && map != null && baro != null && Math.abs(map - baro) > 8) {
            f.add(new Finding("CHECK", RULE_OF_THUMB, "MAP and barometric pressure disagree with engine off",
                String.format(Locale.US, "MAP %.0f kPa vs barometric %.0f kPa. With the engine off they should be close; suspect the MAP sensor, its wiring or reference voltage.", map, baro)));
        }

        if (s.freezeDtc != null) {
            StringBuilder d = new StringBuilder("Conditions when the fault was recorded: ");
            boolean first = true;
            for (int id : ScanRunner.FREEZE_PIDS) {
                Double val = s.freeze.get(id);
                if (val == null) continue;
                d.append(first ? "" : "; ").append(Pids.get(id).name).append(' ').append(fmt(id, val));
                first = false;
            }
            f.add(new Finding("INFO", MEASURED, "Freeze frame saved for " + s.freezeDtc, d.toString()));
        }

        Collections.sort(f, new Comparator<Finding>() {
            public int compare(Finding a, Finding b) {
                return a.rank() - b.rank();
            }
        });
        return f;
    }

    private static void codeFinding(List<Finding> f, String kind, List<String> codes, String sev, String why) {
        if (codes == null) {
            f.add(new Finding("CHECK", MEASURED, kind + " codes could not be read",
                "The car did not answer this request. That is not the same as no codes."));
        } else if (!codes.isEmpty()) {
            f.add(new Finding(sev, MEASURED, kind + " codes: " + join(codes), why));
        }
    }

    private static void trim(List<Finding> f, Scan s, int stId, int ltId, String bank) {
        Double lt = s.live.get(ltId), st = s.live.get(stId);
        if (lt == null || Math.abs(lt) < 10) return;
        boolean add = lt > 0;
        String sev = Math.abs(lt) >= 20 ? "ALERT" : "CHECK";
        f.add(new Finding(sev, RULE_OF_THUMB,
            String.format(Locale.US, "Long-term fuel trim %+.1f%% (%s)%s", lt, bank,
                st != null ? String.format(Locale.US, ", short-term %+.1f%%", st) : ""),
            add ? "The computer has learned to add fuel. Common causes to test: unmetered air (vacuum or intake leak), low fuel delivery, MAF under-reading, exhaust leak ahead of the O2 sensor. Compare idle and cruise."
                : "The computer has learned to remove fuel. Common causes to test: leaking injector, high fuel pressure, MAF over-reading, purge valve stuck open. Compare idle and cruise."));
    }

    private static String join(List<String> items) {
        StringBuilder b = new StringBuilder();
        for (String i : items) b.append(b.length() == 0 ? "" : ", ").append(i);
        return b.toString();
    }
}
