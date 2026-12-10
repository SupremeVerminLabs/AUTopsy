package io.github.autopsyobd;

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Simulated ELM327 plus a fake car with a few deliberate problems. For demos and tests only. */
public final class DemoLink implements Link {
    private static final Map<Integer, String> LIVE = new HashMap<>();
    private static final Map<Integer, String> FREEZE = new HashMap<>();
    private static final Set<Integer> SUPPORTED = new TreeSet<>();

    static {
        LIVE.put(0x04, "4D");
        LIVE.put(0x05, "84");
        LIVE.put(0x06, "82");
        LIVE.put(0x07, "93");   // long-term trim about +14.8%
        LIVE.put(0x0B, "1F");
        LIVE.put(0x0C, "0C 1C"); // 775 rpm
        LIVE.put(0x0D, "00");
        LIVE.put(0x0E, "8E");
        LIVE.put(0x0F, "3A");
        LIVE.put(0x10, "01 E0");
        LIVE.put(0x11, "23");
        LIVE.put(0x1F, "02 58"); // 600 s
        LIVE.put(0x21, "00 0C");
        LIVE.put(0x2F, "66");
        LIVE.put(0x30, "03");    // 3 warm-ups since clear
        LIVE.put(0x31, "00 2A"); // 42 km since clear
        LIVE.put(0x33, "65");
        LIVE.put(0x42, "37 5C");
        LIVE.put(0x46, "39");
        FREEZE.put(0x04, "40");
        FREEZE.put(0x05, "7D");
        FREEZE.put(0x06, "7A");
        FREEZE.put(0x07, "92");
        FREEZE.put(0x0B, "28");
        FREEZE.put(0x0C, "0F A0");
        FREEZE.put(0x0D, "00");
        SUPPORTED.add(0x01);
        SUPPORTED.addAll(LIVE.keySet());
        SUPPORTED.add(0x20);
        SUPPORTED.add(0x40);
    }

    private int count;

    /** For tests: same as send() without the checked exception. */
    public String sendQuiet(String command) {
        try {
            return send(command);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String mask(int base) {
        int[] bytes = new int[4];
        for (int p : SUPPORTED) {
            if (p > base && p <= base + 32) {
                int i = p - base - 1;
                bytes[i / 8] |= 0x80 >> (i % 8);
            }
        }
        return String.format(Locale.US, "41 %02X %02X %02X %02X %02X", base, bytes[0], bytes[1], bytes[2], bytes[3]);
    }

    private static String isoTp(String payload) {
        StringBuilder sb = new StringBuilder(String.format(Locale.US, "%03X\r", payload.length() / 2));
        int i = 0, frame = 0, take = 6;
        while (i < payload.length()) {
            int end = Math.min(payload.length(), i + take * 2);
            sb.append(frame).append(": ").append(payload, i, end).append('\r');
            i = end;
            frame = (frame + 1) & 0xF;
            take = 7;
        }
        return sb.toString();
    }

    @Override
    public String send(String command) throws IOException {
        count++;
        String c = command.trim().toUpperCase(Locale.US);
        if (c.equals("ATZ")) return "\rELM327 v1.5 (DEMO)\r";
        if (c.equals("ATRV")) return "14.1V\r";
        if (c.equals("ATDPN")) return "A6\r";
        if (c.startsWith("AT")) return "OK\r";
        if (c.equals("0101")) return "41 01 81 07 65 04\r";
        if (c.equals("03")) return "43 01 01 71\r";
        if (c.equals("07")) return "47 01 03 00\r";
        if (c.equals("0A")) return "4A 00\r";
        if (c.equals("0902")) {
            StringBuilder hex = new StringBuilder("490201");
            for (char ch : "DEMOVIN1234567890".toCharArray()) hex.append(String.format(Locale.US, "%02X", (int) ch));
            return isoTp(hex.toString());
        }
        if (c.equals("020200")) return "42 02 00 01 71\r";
        if (c.length() == 4 && c.startsWith("01")) {
            int pid = Integer.parseInt(c.substring(2), 16);
            if (pid % 0x20 == 0) return pid <= 0x40 ? mask(pid) + "\r" : "NO DATA\r";
            String d = LIVE.get(pid);
            if (d == null) return "NO DATA\r";
            if (pid == 0x0C) { // let engine speed wander a little so live data moves
                int rpm4 = 3100 + (count % 7) * 6;
                d = String.format(Locale.US, "%02X %02X", rpm4 / 256, rpm4 % 256);
            }
            return "41 " + c.substring(2) + " " + d + "\r";
        }
        if (c.length() == 6 && c.startsWith("02") && c.endsWith("00")) {
            String d = FREEZE.get(Integer.parseInt(c.substring(2, 4), 16));
            return d == null ? "NO DATA\r" : "42 " + c.substring(2, 4) + " 00 " + d + "\r";
        }
        return "NO DATA\r";
    }
}
