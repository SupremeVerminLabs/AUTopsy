package io.github.autopsyobd;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** ELM327 link over a byte stream (Bluetooth Classic or Wi-Fi). Every wait has a time limit. */
final class StreamLink implements Link {
    private static final long REPLY_TIMEOUT_MS = 12000;

    private final InputStream in;
    private final OutputStream out;
    private final Closeable owner;

    StreamLink(InputStream in, OutputStream out, Closeable owner) {
        this.in = in;
        this.out = out;
        this.owner = owner;
    }

    @Override
    public String send(String command) throws IOException {
        while (in.available() > 0) in.read(); // drop leftovers from an earlier timed-out command
        out.write((command + "\r").getBytes("US-ASCII"));
        out.flush();
        StringBuilder reply = new StringBuilder();
        long end = System.currentTimeMillis() + REPLY_TIMEOUT_MS;
        while (true) {
            if (in.available() > 0) {
                int c = in.read();
                if (c < 0) throw new IOException("Connection closed");
                if (c == '>') return reply.toString();
                reply.append((char) c);
                if (reply.length() > 4000) throw new IOException("Unexpected data from device");
            } else {
                if (System.currentTimeMillis() > end) throw new IOException("No reply to " + command);
                try {
                    Thread.sleep(15);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted");
                }
            }
        }
    }

    @Override
    public void close() {
        try {
            owner.close();
        } catch (IOException ignored) {
        }
    }
}
