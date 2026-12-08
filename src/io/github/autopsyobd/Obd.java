package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Decoding for ELM327 text replies (echo off, headers off). No Android code. */
public final class Obd {
    private static final Pattern HEX = Pattern.compile("[0-9A-F]+");

    private static List<String> lines(String raw) {
        List<String> out = new ArrayList<>();
        for (String l : raw.toUpperCase().split("[\r\n>]+")) {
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

    /**
     * Codes from a mode 03 (reply "43") or 07 (reply "47") request.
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
                int first = Character.digit(pair.charAt(0), 16);
                String code = "" + "PCBU".charAt(first >> 2) + (first & 3) + pair.substring(1);
                if (!found.contains(code)) found.add(code);
            }
        }
        return answered ? found : null;
    }

    /** Data bytes of the first mode 01 reply for a PID, or null. */
    public static int[] pid(String raw, String pid, int length) {
        for (String m : messages(raw)) {
            if (m.startsWith("41" + pid) && m.length() >= 4 + length * 2) {
                int[] b = new int[length];
                for (int i = 0; i < length; i++) {
                    b[i] = Integer.parseInt(m.substring(4 + i * 2, 6 + i * 2), 16);
                }
                return b;
            }
        }
        return null;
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
}
