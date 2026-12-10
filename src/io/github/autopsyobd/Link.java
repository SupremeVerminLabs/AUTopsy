package io.github.autopsyobd;

import java.io.IOException;

/** A connection that sends one ELM327 command and returns the reply text (without the '>' prompt). */
public interface Link {
    String send(String command) throws IOException;
}
