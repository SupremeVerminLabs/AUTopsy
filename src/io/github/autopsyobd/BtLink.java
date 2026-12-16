package io.github.autopsyobd;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.UUID;

/** Bluetooth Classic (SPP). Tries three connection methods, since many cheap adapters only accept one. */
final class BtLink {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private interface Opener {
        BluetoothSocket make() throws Exception;
    }

    private BtLink() {
    }

    static Link open(final BluetoothDevice device, StringBuilder log) throws IOException {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a != null) a.cancelDiscovery(); // an active search slows or breaks connects
        String[] names = {"standard (secure SPP)", "insecure SPP", "direct channel 1"};
        Opener[] ways = {
            () -> device.createRfcommSocketToServiceRecord(SPP),
            () -> device.createInsecureRfcommSocketToServiceRecord(SPP),
            () -> (BluetoothSocket) device.getClass().getMethod("createRfcommSocket", int.class).invoke(device, 1),
        };
        StringBuilder why = new StringBuilder();
        for (int i = 0; i < ways.length; i++) {
            log.append("Bluetooth Classic, ").append(names[i]).append(": ");
            BluetoothSocket s = null;
            try {
                s = ways[i].make();
                connect(s);
                log.append("connected\n");
                return new StreamLink(s.getInputStream(), s.getOutputStream(), s);
            } catch (Exception e) {
                Throwable t = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
                String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                log.append("failed: ").append(m).append('\n');
                why.append(why.length() == 0 ? "" : "; ").append(names[i]).append(": ").append(m);
                if (s != null) {
                    try {
                        s.close();
                    } catch (IOException ignored) {
                    }
                }
                try {
                    Thread.sleep(600);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw new IOException("all Bluetooth Classic methods failed (" + why + ")");
    }

    private static void connect(final BluetoothSocket s) throws IOException {
        Thread watchdog = new Thread(() -> { // connect() can block a long time; closing frees it
            try {
                Thread.sleep(15000);
                s.close();
            } catch (Exception ignored) {
            }
        });
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            s.connect();
        } finally {
            watchdog.interrupt();
        }
    }
}
