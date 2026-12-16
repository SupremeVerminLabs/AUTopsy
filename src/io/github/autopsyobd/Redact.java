package io.github.autopsyobd;

/** Removes things that identify a vehicle before text leaves the device. */
public final class Redact {
    private static final String VIN = "(?<![A-Za-z0-9])(?=[A-Za-z0-9]*[0-9])[A-HJ-NPR-Za-hj-npr-z0-9]{17}(?![A-Za-z0-9])";

    private Redact() {
    }

    public static String vin(String s) {
        return s.replaceAll(VIN, "[VIN removed]");
    }
}
