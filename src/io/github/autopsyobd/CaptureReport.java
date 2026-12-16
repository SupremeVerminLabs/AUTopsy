package io.github.autopsyobd;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Report and case file built from screen captures. Everything here is read from text, so it is labeled SCREEN_TEXT. */
public final class CaptureReport {
    public static final String SCOPE = "Scope: text read from a scan tool's screens or shared reports. It is unverified: rows may be "
        + "scrolled off, mislabeled or missing, and graphs and images are not included. A code names a fault condition, not "
        + "necessarily a failed part.";

    private CaptureReport() {
    }

    private static Map<String, ScreenParse.Code> allCodes(List<CaptureStore.Snapshot> snaps) {
        Map<String, ScreenParse.Code> m = new LinkedHashMap<>();
        for (CaptureStore.Snapshot s : snaps) {
            for (ScreenParse.Code c : ScreenParse.codes(s.text)) {
                ScreenParse.Code old = m.get(c.code);
                if (old == null) m.put(c.code, c);
                else if (old.status.isEmpty() && !c.status.isEmpty()) old.status = c.status;
            }
        }
        return m;
    }

    public static List<Rules.Finding> findings(List<CaptureStore.Snapshot> snaps) {
        List<Rules.Finding> f = new ArrayList<>();
        if (snaps.isEmpty()) return f;
        Map<String, ScreenParse.Code> codes = allCodes(snaps);
        for (ScreenParse.Code c : codes.values()) {
            String sev = c.status.equals("CURRENT") ? "ALERT" : c.status.equals("HISTORY") ? "INFO" : "CHECK";
            f.add(new Rules.Finding(sev, Rules.SCREEN_TEXT,
                "Code on screen: " + c.code + (c.status.isEmpty() ? "" : " (" + c.status.toLowerCase(Locale.US) + ")"),
                "Row read: \"" + c.context + "\". A history or pending code on a comeback car is part of the story even if no light is on."));
        }
        if (codes.isEmpty()) {
            f.add(new Rules.Finding("INFO", Rules.SCREEN_TEXT, "No trouble codes were recognized in the captured text",
                "That does not mean there are none: the right screen may not have been captured, rows may be scrolled off, "
                + "or the text may be drawn as an image."));
        }
        int n = 0;
        for (CaptureStore.Snapshot s : snaps) {
            n++;
            if (s.text.split("\n").length < 4) {
                f.add(new Rules.Finding("CHECK", Rules.SCREEN_TEXT, "Capture " + n + " has very little readable text",
                    "Graphs and custom-drawn screens cannot be read this way. Try a list view, or the shared or printed report instead."));
            }
        }
        Collections.sort(f, new Comparator<Rules.Finding>() {
            public int compare(Rules.Finding a, Rules.Finding b) {
                return a.rank() - b.rank();
            }
        });
        return f;
    }

    private static String stamp(long t) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(t));
    }

    public static String text(List<CaptureStore.Snapshot> snaps, String complaint, String repairs, boolean vin) {
        List<Rules.Finding> findings = findings(snaps);
        StringBuilder b = new StringBuilder("AUTopsy screen capture report\n");
        if (!snaps.isEmpty()) {
            b.append("Captured: ").append(stamp(snaps.get(0).time)).append(" to ").append(stamp(snaps.get(snaps.size() - 1).time))
                .append(" (").append(snaps.size()).append(" screens)\n");
        }
        if (!complaint.trim().isEmpty()) b.append("Complaint: ").append(complaint.trim()).append('\n');
        if (!repairs.trim().isEmpty()) b.append("Already replaced/repaired: ").append(repairs.trim()).append('\n');
        b.append("\nFINDINGS (").append(findings.size()).append(")\n");
        for (Rules.Finding f : findings) {
            b.append('[').append(f.severity).append("] ").append(f.title).append("\n    ").append(f.detail)
                .append(" (").append(f.label).append(")\n");
        }
        List<ScreenParse.Code> codes = new ArrayList<>(allCodes(snaps).values());
        b.append("\nCODES\n");
        if (codes.isEmpty()) b.append("  none recognized\n");
        for (ScreenParse.Code c : codes) {
            b.append("  ").append(c.code).append(c.status.isEmpty() ? "" : "  " + c.status).append("  -  ").append(c.context).append('\n');
        }
        b.append("\nREADINGS\n");
        int n = 0, count = 0;
        for (CaptureStore.Snapshot s : snaps) {
            n++;
            for (ScreenParse.Reading r : ScreenParse.readings(s.text)) {
                count++;
                b.append("  #").append(n).append(' ').append(r.name).append(": ").append(Report.num(r.value))
                    .append(r.unit.isEmpty() ? "" : " " + r.unit).append('\n');
            }
        }
        if (count == 0) b.append("  none recognized\n");
        b.append("\nRAW TEXT\n");
        n = 0;
        for (CaptureStore.Snapshot s : snaps) {
            n++;
            b.append("--- Capture ").append(n).append(" (").append(s.source).append(", ").append(stamp(s.time)).append(") ---\n")
                .append(s.text).append('\n');
        }
        b.append('\n').append(SCOPE).append('\n');
        return vin ? b.toString() : Redact.vin(b.toString());
    }

    public static String json(List<CaptureStore.Snapshot> snaps, String complaint, String repairs, boolean vin) {
        StringBuilder b = new StringBuilder("{\n");
        b.append("\"app\":").append(Report.q(Report.VERSION)).append(",\n");
        b.append("\"source\":\"SCREEN_CAPTURE\",\n");
        b.append("\"complaint\":").append(Report.q(complaint.trim())).append(",\n");
        b.append("\"repair_history\":").append(Report.q(repairs.trim())).append(",\n");
        b.append("\"captures\":[");
        int n = 0;
        for (CaptureStore.Snapshot s : snaps) {
            n++;
            b.append(n == 1 ? "" : ",").append("{\"n\":").append(n).append(",\"origin\":").append(Report.q(s.source))
                .append(",\"time\":").append(Report.q(stamp(s.time))).append('}');
        }
        b.append("],\n\"codes\":[");
        boolean first = true;
        for (ScreenParse.Code c : allCodes(snaps).values()) {
            b.append(first ? "" : ",").append("{\"code\":").append(Report.q(c.code)).append(",\"status\":").append(Report.q(c.status))
                .append(",\"row\":").append(Report.q(c.context)).append('}');
            first = false;
        }
        b.append("],\n\"readings\":[");
        first = true;
        n = 0;
        for (CaptureStore.Snapshot s : snaps) {
            n++;
            for (ScreenParse.Reading r : ScreenParse.readings(s.text)) {
                b.append(first ? "" : ",").append("{\"capture\":").append(n).append(",\"name\":").append(Report.q(r.name))
                    .append(",\"value\":").append(Report.num(r.value)).append(",\"unit\":").append(Report.q(r.unit)).append('}');
                first = false;
            }
        }
        b.append("],\n\"findings\":[");
        first = true;
        for (Rules.Finding f : findings(snaps)) {
            b.append(first ? "" : ",").append("{\"severity\":").append(Report.q(f.severity)).append(",\"label\":").append(Report.q(f.label))
                .append(",\"title\":").append(Report.q(f.title)).append(",\"detail\":").append(Report.q(f.detail)).append('}');
            first = false;
        }
        b.append("],\n\"raw_text\":[");
        first = true;
        for (CaptureStore.Snapshot s : snaps) {
            b.append(first ? "" : ",").append(Report.q(s.text));
            first = false;
        }
        b.append("],\n\"scope\":").append(Report.q(SCOPE)).append("\n}");
        return vin ? b.toString() : Redact.vin(b.toString());
    }
}
