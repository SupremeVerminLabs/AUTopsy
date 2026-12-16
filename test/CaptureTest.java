import io.github.autopsyobd.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class CaptureTest {
    static int n;

    static void eq(Object want, Object got) {
        n++;
        if (!Objects.equals(want, got)) throw new AssertionError("case " + n + ": want " + want + " got " + got);
    }

    static void yes(boolean cond, String what) {
        n++;
        if (!cond) throw new AssertionError("case " + n + ": " + what);
    }

    static boolean has(List<Rules.Finding> f, String severity, String part) {
        for (Rules.Finding x : f) if (x.severity.equals(severity) && x.title.contains(part)) return true;
        return false;
    }

    public static void main(String[] a) {
        // Row grouping: items arrive in tree order, not reading order.
        List<ScreenText.Item> items = new ArrayList<>();
        items.add(new ScreenText.Item("92", 102, 138, 500));
        items.add(new ScreenText.Item("Coolant Temp", 100, 140, 0));
        items.add(new ScreenText.Item("C", 101, 139, 700));
        items.add(new ScreenText.Item("Engine Speed", 150, 190, 0));
        items.add(new ScreenText.Item("775", 152, 188, 500));
        items.add(new ScreenText.Item("rpm", 151, 189, 700));
        items.add(new ScreenText.Item("  ", 200, 220, 0));
        items.add(new ScreenText.Item("rpm", 151, 189, 700));
        List<String> lines = ScreenText.lines(items);
        eq(2, lines.size());
        eq("Coolant Temp | 92 | C", lines.get(0));
        eq("Engine Speed | 775 | rpm", lines.get(1));

        String screen = "Trouble Codes\nP0171 | System Too Lean (Bank 1) | Current\nP0300-00 | Random Misfire | Pending\n"
            + "U0100 | Lost Communication With ECM | History\nP0000\nVIN | 1HGCM82633A004352\nSPEED0123\n"
            + "Coolant Temp | 92 | C\nBattery Voltage | 14.1V\nLong Term Fuel Trim B1 | -3.1 | %\nName | Value | Unit | Range\n"
            + "Engine Speed | 775 | rpm | 0 | 8000";
        List<ScreenParse.Code> codes = ScreenParse.codes(screen);
        eq(3, codes.size());
        eq("P0171", codes.get(0).code);
        eq("CURRENT", codes.get(0).status);
        eq("PENDING", codes.get(1).status);
        eq("U0100", codes.get(2).code);
        eq("HISTORY", codes.get(2).status);
        eq("HISTORY", ScreenParse.codes("P0420 | Inactive").get(0).status);
        eq("", ScreenParse.codes("B1234").get(0).status);

        List<ScreenParse.Reading> rd = ScreenParse.readings(screen);
        StringBuilder sb = new StringBuilder();
        for (ScreenParse.Reading r : rd) sb.append(r.name).append('=').append(r.value).append(r.unit).append(';');
        eq("Coolant Temp=92.0C;Battery Voltage=14.1V;Long Term Fuel Trim B1=-3.1%;Engine Speed=775.0rpm;", sb.toString());

        // Store
        CaptureStore.clear();
        for (int i = 0; i < 45; i++) CaptureStore.add("t", "x");
        eq(40, CaptureStore.count());
        CaptureStore.removeLast();
        eq(39, CaptureStore.count());
        CaptureStore.clear();
        char[] big = new char[30000];
        java.util.Arrays.fill(big, 'a');
        CaptureStore.add("t", new String(big));
        eq(20000, CaptureStore.all().get(0).text.length());
        CaptureStore.clear();
        eq(0, CaptureStore.count());

        // Findings and reports
        CaptureStore.add("com.example.scan", screen);
        List<CaptureStore.Snapshot> snaps = CaptureStore.all();
        List<Rules.Finding> f = CaptureReport.findings(snaps);
        yes(has(f, "ALERT", "P0171 (current)"), "current code is an alert");
        yes(has(f, "CHECK", "P0300 (pending)"), "pending is a check");
        yes(has(f, "INFO", "U0100 (history)"), "history is info");
        eq("ALERT", f.get(0).severity);
        CaptureStore.add("shared", "Nothing\nuseful\nhere");
        List<Rules.Finding> g = CaptureReport.findings(CaptureStore.all());
        yes(has(g, "CHECK", "Capture 2 has very little"), "thin capture flagged");
        List<CaptureStore.Snapshot> none = new ArrayList<>();
        none.add(CaptureStore.all().get(1));
        yes(has(CaptureReport.findings(none), "INFO", "No trouble codes were recognized"), "absence is not 'no codes'");
        eq(0, CaptureReport.findings(new ArrayList<CaptureStore.Snapshot>()).size());

        String withVin = CaptureReport.text(snaps, "stalls hot", "MAF replaced", true);
        String noVin = CaptureReport.text(snaps, "stalls hot", "MAF replaced", false);
        yes(withVin.contains("1HGCM82633A004352") && !noVin.contains("1HGCM82633A004352") && noVin.contains("[VIN removed]"), "vin redaction");
        yes(noVin.contains("MAF replaced") && noVin.contains("P0171") && noVin.contains("Coolant Temp: 92"), "report content");
        yes(!CaptureReport.json(snaps, "", "", false).contains("1HGCM82633A004352"), "json redaction");
        yes(CaptureReport.json(snaps, "", "", true).contains("\"source\":\"SCREEN_CAPTURE\""), "json source");
        eq("a [VIN removed] b", Redact.vin("a 1HGCM82633A004352 b"));
        eq("abcdefghijklmnopq", Redact.vin("abcdefghijklmnopq")); // 17 letters, no digit: not a VIN

        // PDF names
        String name = PdfFiles.nameFor(1765900000000L);
        yes(PdfFiles.validName(name), "generated name valid: " + name);
        yes(!PdfFiles.validName("../print-20261216-120000-000.pdf") && !PdfFiles.validName("a/b.pdf") && !PdfFiles.validName("x.txt")
            && !PdfFiles.validName(null), "bad names rejected");
        String p = Prompt.forPdf("stalls hot", "");
        yes(p.contains("PDF_REPORT") && p.contains("stalls hot") && !p.contains("Already replaced"), "pdf prompt");
        System.out.println("all " + n + " capture checks passed");
    }
}
