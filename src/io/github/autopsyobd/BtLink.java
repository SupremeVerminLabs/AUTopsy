package io.github.autopsyobd;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/** Bluetooth Classic (SPP) connection to an ELM327-style adapter. Every wait has a time limit. */
final class BtLink implements Link, Closeable {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final long REPLY_TIMEOUT_MS = 12000;

    private final BluetoothSocket socket;
    private final InputStream in;
    private final OutputStream out;

    private BtLink(BluetoothSocket socket) throws IOException {
        this.socket = socket;
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
    }

    static BtLink open(BluetoothDevice device) throws IOException {
        final BluetoothSocket s = device.createRfcommSocketToServiceRecord(SPP);
        // connect() can block for a long time; closing the socket frees it.
        Thread watchdog = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(20000);
                    s.close();
                } catch (Exception ignored) {
                }
            }
        });
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            s.connect();
            return new BtLink(s);
        } catch (IOException e) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
            throw e;
        } finally {
            watchdog.interrupt();
        }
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
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
