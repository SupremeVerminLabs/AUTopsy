package io.github.autopsyobd;

import java.io.Closeable;
import java.io.IOException;

/** A connection that sends one ELM327 command and returns the reply text (without the '>' prompt). */
public interface Link extends Closeable {
    String send(String command) throws IOException;

    @Override
    default void close() {
    }
}
