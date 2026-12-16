package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative reading of captured screen text. Anything it cannot read stays in the raw text. */
public final class ScreenParse {
    private static final Pattern CODE = Pattern.compile("(?<![A-Za-z0-9])([PCBU][0-9A-F]{4})(?:-[0-9A-F]{2})?(?![A-Za-z0-9])");
    private static final Pattern NUM = Pattern.compile("^(-?[0-9]+(?:\\.[0-9]+)?)\\s*(.*)$");

    public static final class Code {
        public final String code;
        public String status;
        public final String context;

        Code(String code, String status, String context) {
            this.code = code;
            this.status = status;
            this.context = context;
        }
    }

    public static final class Reading {
        public final String name;
        public final double value;
        public final String unit;

        Reading(String name, double value, String unit) {
            this.name = name;
            this.value = value;
            this.unit = unit;
        }
    }

    private ScreenParse() {
    }

    static String status(String line) {
        String l = line.toLowerCase(Locale.US);
        if (l.contains("pending")) return "PENDING";
        if (l.contains("permanent")) return "PERMANENT";
        if (l.contains("inactive") || l.contains("history") || l.contains("historic")) return "HISTORY";
        if (l.contains("current") || l.contains("active")) return "CURRENT";
        return "";
    }

    /** Trouble codes in the text, one entry per code, with the row they appeared on. Status is only what the row says. */
    public static List<Code> codes(String text) {
        Map<String, Code> found = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            Matcher m = CODE.matcher(line);
            while (m.find()) {
                String code = m.group(1);
                if (code.equals("P0000")) continue;
                String st = status(line);
                Code old = found.get(code);
                if (old == null) found.put(code, new Code(code, st, line.trim()));
                else if (old.status.isEmpty() && !st.isEmpty()) old.status = st;
            }
        }
        return new ArrayList<>(found.values());
    }

    /** Rows shaped like "Name | 92 | C": first text cell is the name, first numeric cell the value. */
    public static List<Reading> readings(String text) {
        List<Reading> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] p = line.split(" \\| ");
            if (p.length < 2) continue;
            String name = p[0].trim();
            if (!name.matches(".*[A-Za-z]{3}.*") || NUM.matcher(name).matches()) continue;
            for (int k = 1; k < p.length; k++) {
                Matcher m = NUM.matcher(p[k].trim());
                if (!m.matches()) continue;
                double v;
                try {
                    v = Double.parseDouble(m.group(1));
                } catch (NumberFormatException e) {
                    continue;
                }
                String unit = m.group(2).trim();
                if (unit.length() > 8) continue; // "1HGCM82633A004352" is an id, not a number with a unit
                if (unit.isEmpty() && k + 1 < p.length) {
                    String next = p[k + 1].trim();
                    if (next.length() <= 8 && !NUM.matcher(next).matches()) unit = next;
                }
                out.add(new Reading(name, v, unit));
                break;
            }
        }
        return out;
    }
}
