package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.List;

/** Reads Linux /proc/net/tcp and tcp6 text to find programs that are listening for connections on this device. */
public final class ProcNet {
    public static final class Listener {
        public final int port;
        public final int uid;
        public final boolean localOnly;

        Listener(int port, int uid, boolean localOnly) {
            this.port = port;
            this.uid = uid;
            this.localOnly = localOnly;
        }
    }

    private ProcNet() {
    }

    private static boolean loopback(String hex) {
        if (hex.length() == 8) return hex.endsWith("7F");
        if (hex.length() == 32) return hex.equals("00000000000000000000000001000000") || hex.endsWith("FFFF00000100007F");
        return false;
    }

    /** Listening sockets (state 0A) from the text of one /proc/net file. Bad lines are skipped. */
    public static List<Listener> listening(String content) {
        List<Listener> out = new ArrayList<>();
        for (String line : content.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 8 || !f[3].equals("0A")) continue;
            int c = f[1].lastIndexOf(':');
            if (c < 0) continue;
            try {
                int port = Integer.parseInt(f[1].substring(c + 1), 16);
                int uid = Integer.parseInt(f[7]);
                out.add(new Listener(port, uid, loopback(f[1].substring(0, c).toUpperCase())));
            } catch (NumberFormatException e) {
                // header or damaged line
            }
        }
        return out;
    }
}
