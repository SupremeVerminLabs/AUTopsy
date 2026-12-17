package io.github.autopsyobd;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Listen-only Bluetooth probes. They send nothing: they only note what a device offers and what it says unprompted. */
final class BtProbe {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private BtProbe() {
    }

    static String hex(byte[] b, int max) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < Math.min(b.length, max); i++) s.append(String.format("%02X ", b[i] & 0xFF));
        if (b.length > max) s.append("...");
        return s.toString().trim();
    }

    /** Opens a Bluetooth Classic serial connection, sends nothing, and records anything the device sends for 4 seconds. */
    static String classicListen(BluetoothDevice d) {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a != null) a.cancelDiscovery();
        final BluetoothSocket[] holder = new BluetoothSocket[1];
        final boolean[] connected = new boolean[1];
        try {
            holder[0] = d.createRfcommSocketToServiceRecord(SPP);
            Thread watchdog = new Thread(new Runnable() {
                public void run() {
                    try {
                        Thread.sleep(12000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    if (!connected[0]) {
                        try {
                            holder[0].close();
                        } catch (IOException ignored) {
                        }
                    }
                }
            });
            watchdog.start();
            try {
                holder[0].connect();
            } finally {
                connected[0] = true;
                watchdog.interrupt();
            }
            final InputStream in = holder[0].getInputStream();
            final ByteArrayOutputStream got = new ByteArrayOutputStream();
            Thread reader = new Thread(new Runnable() {
                public void run() {
                    byte[] buf = new byte[256];
                    try {
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            synchronized (got) {
                                got.write(buf, 0, n);
                            }
                        }
                    } catch (IOException ignored) {
                        // closed
                    }
                }
            });
            reader.start();
            Thread.sleep(4000);
            holder[0].close();
            reader.join(1000);
            byte[] bytes;
            synchronized (got) {
                bytes = got.toByteArray();
            }
            return bytes.length == 0 ? "connected, then silent for 4 s (it waits to be spoken to)"
                : "connected, and it sent " + bytes.length + " bytes unprompted: " + hex(bytes, 48);
        } catch (Exception e) {
            return "could not connect: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            if (holder[0] != null) {
                try {
                    holder[0].close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /** Connects over Bluetooth LE and lists the services and characteristics. Reads and writes nothing. */
    static String bleDump(Context ctx, BluetoothDevice d) {
        final StringBuilder out = new StringBuilder();
        final CountDownLatch done = new CountDownLatch(1);
        BluetoothGattCallback cb = new BluetoothGattCallback() {
            @Override
            public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    if (!g.discoverServices()) {
                        out.append("connected, but could not list services\n");
                        done.countDown();
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (out.length() == 0) out.append("LE connection failed (status ").append(status).append(")\n");
                    done.countDown();
                }
            }

            @Override
            public void onServicesDiscovered(BluetoothGatt g, int status) {
                for (BluetoothGattService s : g.getServices()) {
                    out.append("service ").append(s.getUuid()).append('\n');
                    for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                        int p = c.getProperties();
                        out.append("   ").append(c.getUuid()).append(' ')
                            .append((p & BluetoothGattCharacteristic.PROPERTY_READ) != 0 ? "read " : "")
                            .append((p & (BluetoothGattCharacteristic.PROPERTY_WRITE | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0 ? "write " : "")
                            .append((p & (BluetoothGattCharacteristic.PROPERTY_NOTIFY | BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0 ? "notify" : "")
                            .append('\n');
                    }
                }
                if (out.length() == 0) out.append("connected, no services\n");
                done.countDown();
            }
        };
        BluetoothGatt g = null;
        try {
            g = d.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
            if (g == null) return "Android refused the LE connection";
            if (!done.await(15, TimeUnit.SECONDS)) out.append("no answer within 15 s\n");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            out.append("failed: ").append(e).append('\n');
        } finally {
            if (g != null) {
                try {
                    g.disconnect();
                    g.close();
                } catch (RuntimeException ignored) {
                }
            }
        }
        return out.toString().trim();
    }
}
