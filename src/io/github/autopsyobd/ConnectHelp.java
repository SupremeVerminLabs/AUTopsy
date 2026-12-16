package io.github.autopsyobd;

import java.util.Locale;

/** Pure helpers for choosing and checking connections. */
public final class ConnectHelp {
    public static final int DEFAULT_WIFI_PORT = 35000;

    private ConnectHelp() {
    }

    /** Warning for devices that look like a scan tool's own interface, else null. */
    public static String deviceHint(String name) {
        if (name == null) return null;
        String n = name.toUpperCase(Locale.US);
        if (n.contains("VCI") || n.contains("OTOFIX") || n.contains("AUTEL") || n.contains("MAXI")) {
            return "This looks like a scan tool's own vehicle interface (VCI). Those generally do not speak the ELM327 "
                + "language this app uses, and the scan tool's software may already be connected to it. "
                + "Use a separate ELM327-type adapter.";
        }
        return null;
    }

    /** True if an ATZ or ATI reply looks like an ELM327-compatible adapter. */
    public static boolean looksLikeElm(String reply) {
        String r = reply.toUpperCase(Locale.US);
        return r.contains("ELM") || r.contains("STN") || r.contains("OBD");
    }

    public static final class HostPort {
        public final String host;
        public final int port;

        HostPort(String host, int port) {
            this.host = host;
            this.port = port;
        }

        @Override
        public String toString() {
            return host + ":" + port;
        }
    }

    /** Parses "host" or "host:port"; null if invalid. */
    public static HostPort parse(String s) {
        if (s == null) return null;
        String t = s.trim();
        int port = DEFAULT_WIFI_PORT;
        int colon = t.lastIndexOf(':');
        if (colon >= 0) {
            try {
                port = Integer.parseInt(t.substring(colon + 1).trim());
            } catch (NumberFormatException e) {
                return null;
            }
            t = t.substring(0, colon).trim();
        }
        if (t.isEmpty() || !t.matches("[A-Za-z0-9.\\-]+") || port < 1 || port > 65535) return null;
        return new HostPort(t, port);
    }
}
