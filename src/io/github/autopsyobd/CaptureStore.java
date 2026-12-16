package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.List;

/** Screen captures held in memory (shared by the capture service and the screens). */
public final class CaptureStore {
    public static final class Snapshot {
        public final long time;
        public final String source;
        public final String text;

        Snapshot(long time, String source, String text) {
            this.time = time;
            this.source = source;
            this.text = text;
        }
    }

    static final int MAX_SNAPSHOTS = 40;
    static final int MAX_CHARS = 20000;
    private static final List<Snapshot> ALL = new ArrayList<>();

    private CaptureStore() {
    }

    /** Adds a capture and returns how many are held now. */
    public static synchronized int add(String source, String text) {
        String t = text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) : text;
        ALL.add(new Snapshot(System.currentTimeMillis(), source, t));
        while (ALL.size() > MAX_SNAPSHOTS) ALL.remove(0);
        return ALL.size();
    }

    public static synchronized List<Snapshot> all() {
        return new ArrayList<>(ALL);
    }

    public static synchronized int count() {
        return ALL.size();
    }

    public static synchronized void removeLast() {
        if (!ALL.isEmpty()) ALL.remove(ALL.size() - 1);
    }

    public static synchronized void clear() {
        ALL.clear();
    }
}
