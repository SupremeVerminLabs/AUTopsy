package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Decoding for ELM327 text replies (echo off, headers off). No Android code. */
public final class Obd {
    private static final Pattern HEX = Pattern.compile("[0-9A-F]+");
    private static final Pattern VOLTS = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*V");

    private static List<String> lines(String raw) {
        List<String> out = new ArrayList<>();
        for (String l : raw.toUpperCase(Locale.US).split("[\r\n>]+")) {
            String s = l.replace(" ", "").trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    /** One hex string per module reply; ISO-TP multi-frame replies are joined. */
    static List<String> messages(String raw) {
        List<String> out = new ArrayList<>();
        StringBuilder multi = null;
        int want = 0;
        for (String s : lines(raw)) {
            if (s.length() == 3 && HEX.matcher(s).matches()) { // multi-frame length
                multi = new StringBuilder();
                want = Integer.parseInt(s, 16) * 2;
            } else if (multi != null && s.length() > 2 && s.charAt(1) == ':') {
                multi.append(s.substring(2));
                if (multi.length() >= want) {
                    out.add(multi.substring(0, want));
                    multi = null;
                }
            } else if (HEX.matcher(s).matches()) {
                out.add(s);
            }
        }
        return out;
    }

    static String dtc(String pair) {
        int first = Character.digit(pair.charAt(0), 16);
        return "" + "PCBU".charAt(first >> 2) + (first & 3) + pair.substring(1);
    }

    /**
     * Codes from a mode 03 (reply "43"), 07 ("47") or 0A ("4A") request.
     * Returns null if no valid reply was received: that is NOT "no codes".
     */
    public static List<String> codes(String raw, String replyId, boolean can) {
        List<String> found = new ArrayList<>();
        boolean answered = false;
        for (String m : messages(raw)) {
            if (!m.startsWith(replyId)) continue;
            int start = 2, end = m.length();
            if (can) { // CAN replies carry a code count after the reply id
                if (m.length() < 4) continue;
                start = 4;
                end = start + Integer.parseInt(m.substring(2, 4), 16) * 4;
                if (end > m.length()) return null; // truncated
            }
            answered = true;
            for (int i = start; i + 4 <= end; i += 4) {
                String pair = m.substring(i, i + 4);
                if (pair.equals("0000")) continue;
                String code = dtc(pair);
                if (!found.contains(code)) found.add(code);
            }
        }
        return answered ? found : null;
    }

    /** Data bytes of the first mode 01 reply for a PID, or null. */
    public static int[] pid(String raw, String pid, int length) {
        return bytes(raw, "41" + pid, length);
    }

    /** Data bytes of a mode 02 (freeze frame) reply for a PID, or null. */
    public static int[] freeze(String raw, String pid, int length) {
        for (String m : messages(raw)) {
            if (m.startsWith("42" + pid) && m.length() >= 6 + length * 2) {
                return hexBytes(m, 6, length);
            }
        }
        return null;
    }

    /** The code that triggered the freeze frame, or null if no reply. "P0000" means none stored. */
    public static String freezeDtc(String raw) {
        for (String m : messages(raw)) {
            if (m.startsWith("4202") && m.length() >= 10) return dtc(m.substring(6, 10));
        }
        return null;
    }

    private static int[] bytes(String raw, String prefix, int length) {
        for (String m : messages(raw)) {
            if (m.startsWith(prefix) && m.length() >= 4 + length * 2) return hexBytes(m, 4, length);
        }
        return null;
    }

    private static int[] hexBytes(String m, int from, int length) {
        int[] b = new int[length];
        for (int i = 0; i < length; i++) {
            b[i] = Integer.parseInt(m.substring(from + i * 2, from + 2 + i * 2), 16);
        }
        return b;
    }

    /** PIDs reported as supported in the 32-PID block starting after {@code base}. Null if no reply. */
    public static Set<Integer> supported(String raw, int base) {
        Set<Integer> out = null;
        String prefix = String.format(Locale.US, "41%02X", base);
        for (String m : messages(raw)) {
            if (!m.startsWith(prefix) || m.length() < 12) continue;
            if (out == null) out = new TreeSet<>();
            for (int i = 0; i < 32; i++) {
                int by = Integer.parseInt(m.substring(4 + (i / 8) * 2, 6 + (i / 8) * 2), 16);
                if ((by & (0x80 >> (i % 8))) != 0) out.add(base + i + 1);
            }
        }
        return out;
    }

    /** ELM327 protocol number from ATDPN: 6 to C are CAN. Null if unknown. */
    public static Boolean isCan(String atdpn) {
        for (String s : lines(atdpn)) {
            if (s.matches("A?[1-9A-C]")) {
                char p = s.charAt(s.length() - 1);
                return p >= '6';
            }
        }
        return null;
    }

    /** Adapter voltage from an ATRV reply such as "14.1V", or null. */
    public static Double volts(String raw) {
        Matcher m = VOLTS.matcher(raw.toUpperCase(Locale.US));
        return m.find() ? Double.valueOf(m.group(1)) : null;
    }

    /** 17-character VIN from a mode 09 PID 02 reply, or null. */
    public static String vin(String raw) {
        StringBuilder data = new StringBuilder();
        for (String m : messages(raw)) {
            if (m.startsWith("4902") && m.length() > 6) data.append(m.substring(6));
        }
        StringBuilder vin = new StringBuilder();
        for (int i = 0; i + 2 <= data.length(); i += 2) {
            int c = Integer.parseInt(data.substring(i, i + 2), 16);
            if (c != 0) vin.append((char) c);
        }
        return vin.toString().matches("[A-Z0-9]{17}") ? vin.toString() : null;
    }

    public static boolean mil(int[] status) {
        return (status[0] & 0x80) != 0;
    }

    public static int reportedCodeCount(int[] status) {
        return status[0] & 0x7F;
    }

    public static final class Monitor {
        public final String name;
        public final boolean complete;

        Monitor(String name, boolean complete) {
            this.name = name;
            this.complete = complete;
        }
    }

    private static final String[] SPARK = {"Catalyst", "Heated catalyst", "Evap system", "Secondary air",
        "A/C refrigerant", "O2 sensor", "O2 sensor heater", "EGR/VVT"};
    private static final String[] DIESEL = {"NMHC catalyst", "NOx/SCR aftertreatment", "(reserved)",
        "Boost pressure", "(reserved)", "Exhaust gas sensor", "PM filter", "EGR/VVT"};

    /** Supported readiness monitors and whether each has completed, from the 4 status bytes of PID 01. */
    public static List<Monitor> monitors(int[] s) {
        List<Monitor> out = new ArrayList<>();
        String[] cont = {"Misfire", "Fuel system", "Components"};
        for (int i = 0; i < 3; i++) {
            if ((s[1] & (1 << i)) != 0) out.add(new Monitor(cont[i], (s[1] & (0x10 << i)) == 0));
        }
        String[] names = (s[1] & 0x08) != 0 ? DIESEL : SPARK;
        for (int i = 0; i < 8; i++) {
            if ((s[2] & (1 << i)) != 0 && !names[i].startsWith("(")) {
                out.add(new Monitor(names[i], (s[3] & (1 << i)) == 0));
            }
        }
        return out;
    }
}
