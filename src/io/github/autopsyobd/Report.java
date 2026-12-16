package io.github.autopsyobd;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/** Builds the readable report and the JSON case file from a scan. */
public final class Report {
    public static final String VERSION = "AUTopsy 0.3 proof of concept";
    static final String SCOPE = "Scope: generic OBD2 only (engine and emissions). \"No codes\" here does not cover ABS, airbag, "
        + "body, transmission or manufacturer-specific modules. Thresholds are general rules of thumb, not factory specifications.";

    private Report() {
    }

    private static String list(List<String> codes) {
        if (codes == null) return "COULD NOT READ";
        if (codes.isEmpty()) return "none reported";
        StringBuilder b = new StringBuilder();
        for (String c : codes) b.append(b.length() == 0 ? "" : ", ").append(c);
        return b.toString();
    }

    private static String when(Scan s) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(s.time));
    }

    public static String text(Scan s, List<Rules.Finding> findings, String complaint, String repairs, boolean vin) {
        StringBuilder b = new StringBuilder();
        b.append("AUTopsy scan report");
        if (s.source.equals("DEMO")) b.append("  [DEMO DATA - NOT FROM A CAR]");
        b.append('\n').append("Scanned: ").append(when(s)).append('\n');
        if (vin) b.append("VIN: ").append(s.vin == null ? "not read" : s.vin).append('\n');
        if (!complaint.trim().isEmpty()) b.append("Complaint: ").append(complaint.trim()).append('\n');
        if (!repairs.trim().isEmpty()) b.append("Already replaced/repaired: ").append(repairs.trim()).append('\n');
        for (String n : s.notes) b.append("NOTE: ").append(n).append('\n');

        b.append("\nFINDINGS (").append(findings.size()).append(")\n");
        if (findings.isEmpty()) b.append("  Nothing flagged by the built-in checks.\n");
        for (Rules.Finding f : findings) {
            b.append("[").append(f.severity).append("] ").append(f.title).append('\n')
                .append("    ").append(f.detail).append(" (").append(f.label).append(")\n");
        }
        if (!s.connected) {
            b.append("\nNO CAR DATA READ\n  The scan did not connect, so codes, monitors and live data were not read.\n");
            if (s.log.length() > 0) b.append("\nCONNECTION LOG\n").append(s.log);
            return b.append('\n').append(SCOPE).append('\n').toString();
        }
        b.append("\nCODES\n  Stored: ").append(list(s.stored)).append("\n  Pending: ").append(list(s.pending))
            .append("\n  Permanent: ").append(list(s.permanent)).append('\n');
        if (s.status != null) {
            b.append("  Warning light: ").append(Obd.mil(s.status) ? "ON" : "off").append('\n');
            b.append("\nREADINESS MONITORS\n");
            for (Obd.Monitor m : Obd.monitors(s.status)) {
                b.append("  ").append(m.name).append(": ").append(m.complete ? "complete" : "NOT complete").append('\n');
            }
        }
        if (s.freezeDtc != null) {
            b.append("\nFREEZE FRAME (").append(s.freezeDtc).append(")\n");
            for (Map.Entry<Integer, Double> e : s.freeze.entrySet()) {
                Pids.Def d = Pids.get(e.getKey());
                b.append("  ").append(d.name).append(": ").append(Pids.format(d, e.getValue())).append('\n');
            }
        }
        b.append("\nLIVE DATA SNAPSHOT\n");
        if (s.adapterVolts != null) b.append("  Adapter voltage: ").append(String.format(Locale.US, "%.1f V", s.adapterVolts)).append('\n');
        for (Map.Entry<Integer, Double> e : s.live.entrySet()) {
            Pids.Def d = Pids.get(e.getKey());
            b.append("  ").append(d.name).append(": ").append(Pids.format(d, e.getValue())).append('\n');
        }
        StringBuilder missing = new StringBuilder();
        for (Pids.Def d : Pids.ALL) if (!s.live.containsKey(d.id)) missing.append(missing.length() == 0 ? "" : ", ").append(d.name);
        if (missing.length() > 0) b.append("\nNOT AVAILABLE FROM THIS CAR\n  ").append(missing).append('\n');
        return b.append('\n').append(SCOPE).append('\n').toString();
    }

    private static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.append('"').toString();
    }

    private static String num(double v) {
        return String.format(Locale.US, "%.2f", v);
    }

    private static String arr(List<String> l) {
        if (l == null) return "null";
        StringBuilder b = new StringBuilder("[");
        for (String c : l) b.append(b.length() == 1 ? "" : ",").append(q(c));
        return b.append(']').toString();
    }

    private static String values(Map<Integer, Double> m) {
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<Integer, Double> e : m.entrySet()) {
            Pids.Def d = Pids.get(e.getKey());
            b.append(b.length() == 1 ? "" : ",").append(q(d.name + (d.unit.isEmpty() ? "" : " (" + d.unit + ")"))).append(':').append(num(e.getValue()));
        }
        return b.append('}').toString();
    }

    public static String json(Scan s, List<Rules.Finding> findings, String complaint, String repairs, boolean vin) {
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder b = new StringBuilder("{\n");
        b.append("\"app\":").append(q(VERSION)).append(",\n");
        b.append("\"source\":").append(q(s.source)).append(",\n");
        b.append("\"connected\":").append(s.connected).append(",\n");
        b.append("\"scanned_at\":").append(q(iso.format(new Date(s.time)))).append(",\n");
        b.append("\"vin\":").append(vin && s.vin != null ? q(s.vin) : "null").append(",\n");
        b.append("\"complaint\":").append(q(complaint.trim())).append(",\n");
        b.append("\"repair_history\":").append(q(repairs.trim())).append(",\n");
        b.append("\"adapter_voltage_v\":").append(s.adapterVolts == null ? "null" : num(s.adapterVolts)).append(",\n");
        b.append("\"codes\":{\"stored\":").append(arr(s.stored)).append(",\"pending\":").append(arr(s.pending))
            .append(",\"permanent\":").append(arr(s.permanent)).append("},\n");
        b.append("\"warning_light_on\":").append(s.status == null ? "null" : String.valueOf(Obd.mil(s.status))).append(",\n");
        b.append("\"readiness_monitors\":[");
        if (s.status != null) {
            boolean first = true;
            for (Obd.Monitor m : Obd.monitors(s.status)) {
                b.append(first ? "" : ",").append("{\"monitor\":").append(q(m.name)).append(",\"complete\":").append(m.complete).append('}');
                first = false;
            }
        }
        b.append("],\n");
        b.append("\"freeze_frame\":{\"dtc\":").append(s.freezeDtc == null ? "null" : q(s.freezeDtc))
            .append(",\"values\":").append(values(s.freeze)).append("},\n");
        b.append("\"live_data\":").append(values(s.live)).append(",\n");
        b.append("\"findings\":[");
        boolean first = true;
        for (Rules.Finding f : findings) {
            b.append(first ? "" : ",").append("{\"severity\":").append(q(f.severity)).append(",\"label\":").append(q(f.label))
                .append(",\"title\":").append(q(f.title)).append(",\"detail\":").append(q(f.detail)).append('}');
            first = false;
        }
        b.append("],\n\"scan_notes\":").append(arr(s.notes)).append(",\n");
        b.append("\"scope\":").append(q(SCOPE)).append("\n}");
        return b.toString();
    }
}
