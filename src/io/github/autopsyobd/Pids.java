package io.github.autopsyobd;

import java.util.Locale;

/** Standard mode 01 PIDs this app knows how to decode (SAE J1979 formulas). */
public final class Pids {
    public static final class Def {
        public final int id;
        public final String name;
        public final String unit;
        public final int len;

        Def(int id, String name, String unit, int len) {
            this.id = id;
            this.name = name;
            this.unit = unit;
            this.len = len;
        }

        public String hex() {
            return String.format(Locale.US, "%02X", id);
        }
    }

    public static final Def[] ALL = {
        new Def(0x04, "Engine load", "%", 1),
        new Def(0x05, "Coolant temp", "C", 1),
        new Def(0x06, "Short fuel trim B1", "%", 1),
        new Def(0x07, "Long fuel trim B1", "%", 1),
        new Def(0x08, "Short fuel trim B2", "%", 1),
        new Def(0x09, "Long fuel trim B2", "%", 1),
        new Def(0x0B, "Intake MAP", "kPa", 1),
        new Def(0x0C, "Engine speed", "rpm", 2),
        new Def(0x0D, "Vehicle speed", "km/h", 1),
        new Def(0x0E, "Timing advance", "deg", 1),
        new Def(0x0F, "Intake air temp", "C", 1),
        new Def(0x10, "MAF", "g/s", 2),
        new Def(0x11, "Throttle position", "%", 1),
        new Def(0x1F, "Run time since start", "s", 2),
        new Def(0x21, "Distance with light on", "km", 2),
        new Def(0x2F, "Fuel level", "%", 1),
        new Def(0x30, "Warm-ups since clear", "", 1),
        new Def(0x31, "Distance since clear", "km", 2),
        new Def(0x33, "Barometric pressure", "kPa", 1),
        new Def(0x42, "Control module voltage", "V", 2),
        new Def(0x46, "Ambient air temp", "C", 1),
        new Def(0x5C, "Oil temp", "C", 1),
    };

    public static Def get(int id) {
        for (Def d : ALL) if (d.id == id) return d;
        return null;
    }

    public static double decode(int id, int[] b) {
        switch (id) {
            case 0x04: case 0x11: case 0x2F: return b[0] * 100.0 / 255.0;
            case 0x05: case 0x0F: case 0x46: case 0x5C: return b[0] - 40;
            case 0x06: case 0x07: case 0x08: case 0x09: return (b[0] - 128) * 100.0 / 128.0;
            case 0x0B: case 0x0D: case 0x30: case 0x33: return b[0];
            case 0x0C: return (b[0] * 256 + b[1]) / 4.0;
            case 0x0E: return b[0] / 2.0 - 64;
            case 0x10: return (b[0] * 256 + b[1]) / 100.0;
            case 0x1F: case 0x21: case 0x31: return b[0] * 256 + b[1];
            case 0x42: return (b[0] * 256 + b[1]) / 1000.0;
            default: throw new IllegalArgumentException("PID " + id);
        }
    }

    /** Value with unit; temperatures, speed and distance also show US units. */
    public static String format(Def d, double v) {
        switch (d.unit) {
            case "C": return String.format(Locale.US, "%.0f C (%.0f F)", v, v * 9 / 5 + 32);
            case "km/h": return String.format(Locale.US, "%.0f km/h (%.0f mph)", v, v * 0.621371);
            case "km": return String.format(Locale.US, "%.0f km (%.0f mi)", v, v * 0.621371);
            case "V": return String.format(Locale.US, "%.2f V", v);
            case "": return String.format(Locale.US, "%.0f", v);
            default: return String.format(Locale.US, "%.1f %s", v, d.unit);
        }
    }
}
