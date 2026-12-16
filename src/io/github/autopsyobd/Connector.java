package io.github.autopsyobd;

import java.io.IOException;

/** One way of reaching an adapter (Bluetooth Classic, Bluetooth LE, Wi-Fi). */
public interface Connector {
    String describe();

    /** Advice to show if this connection fails, or null. */
    String hint();

    /** Opens the link, writing each attempt to {@code log}. */
    Link open(StringBuilder log) throws IOException;
}
