package io.github.autopsyobd;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/** Runs the read-only scan sequence over any Link. Sends no clear-code, write or control commands. */
public final class ScanRunner {
    public interface Progress {
        void step(String text);
    }

    static final int[] FREEZE_PIDS = {0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D};

    private ScanRunner() {
    }

    private static String cmd(Link link, Scan s, String c) throws IOException {
        String r = link.send(c);
        s.log.append("> ").append(c).append('\n').append(r.replace('\r', '\n').trim()).append('\n');
        return r;
    }

    /** Starts the adapter and finds the car's protocol and supported PIDs. Returns false if the car did not answer. */
    public static boolean prepare(Link link, Scan s, Progress p) throws IOException {
        p.step("Starting adapter");
        String id = cmd(link, s, "ATZ");
        if (!ConnectHelp.looksLikeElm(id)) {
            String ati = cmd(link, s, "ATI");
            if (!ConnectHelp.looksLikeElm(ati)) {
                String said = (id + " " + ati).replaceAll("\\s+", " ").trim();
                if (said.length() > 60) said = said.substring(0, 60) + "...";
                s.notes.add("The device answered, but not like an ELM327-type adapter (it said: \"" + said
                    + "\"). It may be a scan tool's own interface, which this app cannot use.");
                return false;
            }
        }
        for (String c : new String[] {"ATE0", "ATL0", "ATH0", "ATSP0"}) cmd(link, s, c);
        s.adapterVolts = Obd.volts(cmd(link, s, "ATRV"));
        p.step("Finding the car's protocol (ignition must be on)");
        Set<Integer> sup = Obd.supported(cmd(link, s, "0100"), 0x00);
        if (sup == null) {
            s.notes.add("The car did not answer. Check ignition on, adapter seated in the port, and try again.");
            return false;
        }
        s.connected = true;
        s.can = Obd.isCan(cmd(link, s, "ATDPN"));
        if (s.can == null) s.notes.add("Protocol type unknown, so trouble codes were not read.");
        int base = 0x20;
        while (sup.contains(base) && base <= 0x80) {
            Set<Integer> more = Obd.supported(cmd(link, s, String.format(Locale.US, "01%02X", base)), base);
            if (more == null) break;
            sup.addAll(more);
            base += 0x20;
        }
        s.supported = sup;
        return true;
    }

    public static Scan run(Link link, String source, Progress p) {
        Scan s = new Scan();
        s.source = source;
        s.time = System.currentTimeMillis();
        try {
            if (!prepare(link, s, p)) return s;
            if (s.supported.contains(0x01)) {
                p.step("Reading monitor status");
                s.status = Obd.pid(cmd(link, s, "0101"), "01", 4);
            }
            if (s.can != null) {
                p.step("Reading trouble codes");
                s.stored = Obd.codes(cmd(link, s, "03"), "43", s.can);
                s.pending = Obd.codes(cmd(link, s, "07"), "47", s.can);
                s.permanent = Obd.codes(cmd(link, s, "0A"), "4A", s.can);
            }
            p.step("Reading VIN");
            s.vin = Obd.vin(cmd(link, s, "0902"));
            p.step("Reading freeze frame");
            String code = Obd.freezeDtc(cmd(link, s, "020200"));
            if (code != null && !code.equals("P0000")) {
                s.freezeDtc = code;
                for (int id : FREEZE_PIDS) {
                    Pids.Def d = Pids.get(id);
                    int[] b = Obd.freeze(cmd(link, s, "02" + d.hex() + "00"), d.hex(), d.len);
                    if (b != null) s.freeze.put(id, Pids.decode(id, b));
                }
            }
            int n = 0;
            for (Pids.Def d : Pids.ALL) {
                if (!s.supported.contains(d.id)) continue;
                p.step("Reading live data " + (++n));
                int[] b = Obd.pid(cmd(link, s, "01" + d.hex()), d.hex(), d.len);
                if (b != null) s.live.put(d.id, Pids.decode(d.id, b));
                else s.notes.add("No reply for " + d.name + " even though the car lists it as supported.");
            }
        } catch (IOException e) {
            s.notes.add("Scan stopped early: " + e.getMessage());
        }
        return s;
    }
}
