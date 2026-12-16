package io.github.autopsyobd;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

/**
 * Bluetooth LE adapters. They have no standard service, so this picks the service that offers both a
 * notify and a write characteristic, preferring UUIDs common on ELM327-type BLE adapters.
 */
final class BleLink implements Link {
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final String[] PREFERRED = {"0000fff0", "0000ffe0", "000018f0", "e7810a71"};
    private static final String[] SKIP = {"00001800", "00001801", "0000180a", "0000180f"};
    private static final long REPLY_TIMEOUT_MS = 12000;

    private interface Cond {
        boolean ok();
    }

    private final Object lock = new Object();
    private final StringBuilder rx = new StringBuilder();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeCh;
    private boolean noResponse;
    private int state = -1;
    private boolean discovered;
    private boolean opDone;
    private int opStatus;

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            synchronized (lock) {
                state = newState;
                lock.notifyAll();
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            synchronized (lock) {
                discovered = true;
                opStatus = status;
                lock.notifyAll();
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (v == null) return;
            synchronized (lock) {
                for (byte b : v) rx.append((char) (b & 0xFF));
                lock.notifyAll();
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            done(status);
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            done(status);
        }
    };

    private void done(int status) {
        synchronized (lock) {
            opDone = true;
            opStatus = status;
            lock.notifyAll();
        }
    }

    private boolean await(Cond c, long ms) throws IOException {
        long end = System.currentTimeMillis() + ms;
        synchronized (lock) {
            while (!c.ok()) {
                if (state == BluetoothProfile.STATE_DISCONNECTED) throw new IOException("Bluetooth LE device disconnected");
                long left = end - System.currentTimeMillis();
                if (left <= 0) return false;
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted");
                }
            }
            return true;
        }
    }

    static Link open(Context ctx, BluetoothDevice device, StringBuilder log) throws IOException {
        BleLink l = new BleLink();
        try {
            l.connect(ctx, device, log);
            return l;
        } catch (IOException e) {
            log.append("failed: ").append(e.getMessage()).append('\n');
            l.close();
            throw e;
        }
    }

    private void connect(Context ctx, BluetoothDevice device, StringBuilder log) throws IOException {
        log.append("Bluetooth LE ").append(device.getAddress()).append(": ");
        gatt = device.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
        if (gatt == null) throw new IOException("Android refused the Bluetooth LE connection");
        if (!await(() -> state == BluetoothProfile.STATE_CONNECTED, 15000)) throw new IOException("no Bluetooth LE connection after 15 s");
        if (!gatt.discoverServices() || !await(() -> discovered, 10000)) throw new IOException("could not list the device's services");

        BluetoothGattCharacteristic bestN = null, bestW = null;
        int bestScore = Integer.MAX_VALUE;
        StringBuilder seen = new StringBuilder();
        for (BluetoothGattService s : gatt.getServices()) {
            String u = s.getUuid().toString().toLowerCase(Locale.US);
            seen.append(u, 0, 8).append(' ');
            if (startsWithAny(u, SKIP)) continue;
            BluetoothGattCharacteristic n = null, w = null;
            for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                int p = c.getProperties();
                if (n == null && (p & (BluetoothGattCharacteristic.PROPERTY_NOTIFY | BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0) n = c;
                if (w == null && (p & (BluetoothGattCharacteristic.PROPERTY_WRITE | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0) w = c;
            }
            if (n == null || w == null) continue;
            int score = startsWithAny(u, PREFERRED) ? 0 : 1;
            if (score < bestScore) {
                bestScore = score;
                bestN = n;
                bestW = w;
            }
        }
        if (bestN == null) throw new IOException("no serial-style service found (services: " + seen.toString().trim() + ")");
        writeCh = bestW;
        noResponse = (bestW.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) == 0;

        gatt.setCharacteristicNotification(bestN, true);
        BluetoothGattDescriptor d = bestN.getDescriptor(CCCD);
        if (d != null) {
            boolean indicate = (bestN.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0;
            d.setValue(indicate ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            synchronized (lock) {
                opDone = false;
            }
            if (!gatt.writeDescriptor(d) || !await(() -> opDone, 5000)) throw new IOException("could not turn on notifications");
        }
        log.append("connected (service ").append(bestW.getService().getUuid().toString(), 0, 8).append(")\n");
    }

    private static boolean startsWithAny(String u, String[] prefixes) {
        for (String p : prefixes) if (u.startsWith(p)) return true;
        return false;
    }

    @Override
    public String send(String command) throws IOException {
        synchronized (lock) {
            rx.setLength(0);
        }
        byte[] data = (command + "\r").getBytes("US-ASCII");
        for (int i = 0; i < data.length; i += 20) { // 20 bytes fits the smallest BLE packet
            byte[] chunk = new byte[Math.min(20, data.length - i)];
            System.arraycopy(data, i, chunk, 0, chunk.length);
            synchronized (lock) {
                opDone = false;
            }
            writeCh.setValue(chunk);
            writeCh.setWriteType(noResponse ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            if (!gatt.writeCharacteristic(writeCh) || !await(() -> opDone, 5000)) throw new IOException("Bluetooth LE write failed");
        }
        if (!await(() -> rx.indexOf(">") >= 0, REPLY_TIMEOUT_MS)) throw new IOException("No reply to " + command);
        synchronized (lock) {
            return rx.substring(0, rx.indexOf(">"));
        }
    }

    @Override
    public void close() {
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
            gatt = null;
        }
    }
}
