import io.github.autopsyobd.*;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class ScanTest {
    static int n;

    static void eq(Object want, Object got) {
        n++;
        if (!Objects.equals(want, got)) throw new AssertionError("case " + n + ": want " + want + " got " + got);
    }

    static void yes(boolean cond, String what) {
        n++;
        if (!cond) throw new AssertionError("case " + n + ": " + what);
    }

    static boolean has(List<Rules.Finding> f, String severity, String titlePart) {
        for (Rules.Finding x : f) if (x.severity.equals(severity) && x.title.contains(titlePart)) return true;
        return false;
    }

    public static void main(String[] a) {
        Scan s = ScanRunner.run(new DemoLink(), "DEMO", new ScanRunner.Progress() {
            public void step(String t) { }
        });
        eq(true, s.connected);
        eq(Boolean.TRUE, s.can);
        eq(Arrays.asList("P0171"), s.stored);
        eq(Arrays.asList("P0300"), s.pending);
        eq(Collections.emptyList(), s.permanent);
        eq("DEMOVIN1234567890", s.vin);
        eq("P0171", s.freezeDtc);
        eq(1000.0, s.freeze.get(0x0C));
        yes(s.supported.contains(0x42) && s.supported.contains(0x31), "chained PID blocks");
        yes(Math.abs(s.live.get(0x07) - 14.84) < 0.01, "long-term trim");
        yes(s.live.get(0x0C) >= 775 && s.live.get(0x0C) < 830, "rpm");
        eq(14.1, s.adapterVolts);
        eq(19, s.live.size());
        yes(s.notes.isEmpty(), "no notes: " + s.notes);

        List<Rules.Finding> f = Rules.evaluate(s);
        yes(has(f, "ALERT", "Stored codes: P0171"), "stored");
        yes(has(f, "CHECK", "Pending codes: P0300"), "pending");
        yes(has(f, "CHECK", "cleared recently"), "recent clear");
        yes(has(f, "CHECK", "Long-term fuel trim +14.8%"), "trim");
        yes(has(f, "INFO", "Evap system"), "monitor");
        yes(has(f, "INFO", "Freeze frame saved for P0171"), "freeze");
        yes(!has(f, "CHECK", "Charging voltage"), "voltage is fine");
        eq("ALERT", f.get(0).severity);

        String text = Report.text(s, f, "stalls hot", "MAF replaced in March", true);
        yes(text.contains("DEMO DATA - NOT FROM A CAR") && text.contains("Stored: P0171") && text.contains("MAF replaced in March"), "text report");
        String json = Report.json(s, f, "stalls \"hot\"", "", false);
        yes(json.contains("\"vin\":null") && json.contains("\"source\":\"DEMO\"") && json.contains("stalls \\\"hot\\\""), "json");
        yes(Report.json(s, f, "", "", true).contains("DEMOVIN1234567890"), "vin included on request");
        yes(Prompt.withCase(json).contains("CASE FILE:"), "prompt");

        // A car that does not answer must never read as "no codes".
        Scan dead = ScanRunner.run(new Link() {
            public String send(String c) {
                return c.equals("ATZ") ? "ELM327 v1.5" : c.startsWith("AT") ? "OK" : "UNABLE TO CONNECT";
            }
        }, "CAR", new ScanRunner.Progress() {
            public void step(String t) { }
        });
        eq(false, dead.connected);
        eq(null, dead.stored);
        yes(!dead.notes.isEmpty(), "explains failure");

        // Adapter that goes silent partway: partial scan kept, reason recorded.
        Scan cut = ScanRunner.run(new Link() {
            final DemoLink d = new DemoLink();
            int k;
            public String send(String c) throws IOException {
                if (++k > 20) throw new IOException("No reply to " + c);
                return d.send(c);
            }
        }, "CAR", new ScanRunner.Progress() {
            public void step(String t) { }
        });
        yes(cut.connected && cut.stored != null && !cut.notes.isEmpty(), "partial scan kept");

        // Rules on hand-built scans.
        // Something that answers but is not an ELM327 adapter.
        Scan vci = ScanRunner.run(c -> "MaxiVCI V1.2", "CAR", t -> { });
        eq(false, vci.connected);
        yes(vci.notes.get(0).contains("not like an ELM327"), "names the problem");
        List<Rules.Finding> nf = Rules.evaluate(vci);
        eq(1, nf.size());
        yes(nf.get(0).title.startsWith("No car data"), "single no-data finding");
        String vt = Report.text(vci, nf, "", "", true);
        yes(vt.contains("NO CAR DATA READ") && !vt.contains("NOT AVAILABLE FROM THIS CAR"), "no misleading PID list");
        // Helpers
        yes(ConnectHelp.deviceHint("OTOFIX V1 VCI") != null && ConnectHelp.deviceHint("OBDII") == null, "vci hint");
        eq("192.168.0.10:35000", String.valueOf(ConnectHelp.parse(" 192.168.0.10 ")));
        eq("10.0.0.5:23", String.valueOf(ConnectHelp.parse("10.0.0.5:23")));
        eq(null, ConnectHelp.parse("bad host:x"));
        eq(null, ConnectHelp.parse("1.2.3.4:70000"));
        yes(ConnectHelp.looksLikeElm("ELM327 v2.1") && ConnectHelp.looksLikeElm("STN2120 v5") && !ConnectHelp.looksLikeElm("?"), "elm detect");

        Scan low = new Scan();
        low.connected = true;
        low.live.put(0x0C, 800.0);
        low.live.put(0x42, 12.6);
        yes(has(Rules.evaluate(low), "CHECK", "Charging voltage low"), "low charging");
        Scan cold = new Scan();
        cold.connected = true;
        cold.live.put(0x0C, 900.0);
        cold.live.put(0x1F, 900.0);
        cold.live.put(0x05, 55.0);
        yes(has(Rules.evaluate(cold), "CHECK", "slow to warm"), "thermostat");
        Scan unread = new Scan();
        unread.connected = true;
        yes(has(Rules.evaluate(unread), "CHECK", "Stored codes could not be read"), "unread codes flagged");
        System.out.println("all " + n + " scan checks passed");
    }
}
