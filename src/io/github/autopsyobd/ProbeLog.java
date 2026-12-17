package io.github.autopsyobd;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the Feasibility Lab has learned so far. "Facts" are one-line answers (yes / no / info); "routes" are facts whose key starts
 * with "route." and describe a way data could reach AUTopsy. "Sections" hold the details. Everything is kept in memory only.
 */
public final class ProbeLog {
    public static final class Fact {
        public final String label;
        public final String value;
        public final Boolean good; // true = yes, false = no, null = unknown or just information

        Fact(String label, String value, Boolean good) {
            this.label = label;
            this.value = value;
            this.good = good;
        }
    }

    static final int MAX_SECTIONS = 60;
    static final int MAX_BODY = 8000;
    private static final Map<String, Fact> FACTS = new LinkedHashMap<>();
    private static final Map<String, String[]> SECTIONS = new LinkedHashMap<>();

    private ProbeLog() {
    }

    /** Sets (or replaces) a fact. */
    public static synchronized void fact(String key, String label, String value, Boolean good) {
        FACTS.put(key, new Fact(label, value, good));
    }

    /** Sets (or replaces) a details section. */
    public static synchronized void section(String key, String title, String body) {
        String b = body.length() > MAX_BODY ? body.substring(0, MAX_BODY) + "\n[cut]" : body;
        SECTIONS.put(key, new String[] {title, b});
        while (SECTIONS.size() > MAX_SECTIONS) SECTIONS.remove(SECTIONS.keySet().iterator().next());
    }

    public static synchronized void clear() {
        FACTS.clear();
        SECTIONS.clear();
    }

    public static synchronized boolean isEmpty() {
        return FACTS.isEmpty() && SECTIONS.isEmpty();
    }

    private static String mark(Boolean good) {
        return good == null ? "[ ? ] " : good ? "[YES] " : "[NO]  ";
    }

    /** The short part meant for a screenshot. */
    public static synchronized String summary() {
        StringBuilder routes = new StringBuilder(), facts = new StringBuilder();
        for (Map.Entry<String, Fact> e : FACTS.entrySet()) {
            Fact f = e.getValue();
            StringBuilder to = e.getKey().startsWith("route.") ? routes : facts;
            to.append("  ").append(mark(f.good)).append(f.label).append(": ").append(f.value).append('\n');
        }
        StringBuilder b = new StringBuilder();
        b.append("ROUTES (ways data could reach AUTopsy)\n");
        b.append(routes.length() == 0 ? "  nothing tested yet\n" : routes.toString());
        b.append("\nWHAT WE FOUND\n");
        b.append(facts.length() == 0 ? "  nothing yet\n" : facts.toString());
        return b.toString();
    }

    public static synchronized String report(String version) {
        StringBuilder b = new StringBuilder("AUTopsy feasibility lab  -  ").append(version).append("\n\n");
        b.append(summary());
        b.append("\nDETAILS\n");
        if (SECTIONS.isEmpty()) b.append("  none yet\n");
        for (String[] s : SECTIONS.values()) b.append("\n=== ").append(s[0]).append(" ===\n").append(s[1]).append('\n');
        return b.toString();
    }
}
