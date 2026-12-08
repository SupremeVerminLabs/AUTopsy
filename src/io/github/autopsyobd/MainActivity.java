package io.github.autopsyobd;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Read-only proof of concept. Sends no clear-code or control commands. */
public class MainActivity extends Activity {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private TextView summary;
    private TextView log;
    private Button scan;
    private Button demo;
    private final StringBuilder report = new StringBuilder();
    private volatile BluetoothSocket socket;
    private volatile boolean busy;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        scan = button(root, "Scan with Bluetooth adapter", new View.OnClickListener() {
            public void onClick(View v) { pickDevice(); }
        });
        demo = button(root, "Demo (fake data)", new View.OnClickListener() {
            public void onClick(View v) {
                summary.setText("DEMO - NOT FROM A CAR\nNo codes\n14.4 V at OBD2 port");
                log.setText("");
            }
        });
        button(root, "Share report", new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, summary.getText() + "\n\n" + log.getText());
                startActivity(Intent.createChooser(i, "Share report"));
            }
        });

        summary = new TextView(this);
        summary.setTextSize(22);
        summary.setText("Pair an ELM327 adapter in Android settings, then press Scan.");
        root.addView(summary);
        log = new TextView(this);
        log.setTextIsSelectable(true);
        root.addView(log);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private Button button(LinearLayout root, String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(click);
        root.addView(b);
        return b;
    }

    private void pickDevice() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null || !bt.isEnabled()) {
            summary.setText("Turn Bluetooth on first.");
            return;
        }
        final List<BluetoothDevice> devices = new ArrayList<>(bt.getBondedDevices());
        if (devices.isEmpty()) {
            summary.setText("No paired devices.");
            return;
        }
        String[] names = new String[devices.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = devices.get(i).getName() + "\n" + devices.get(i).getAddress();
        }
        new AlertDialog.Builder(this).setTitle("Choose your OBD2 adapter")
                .setItems(names, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { start(devices.get(which)); }
                }).show();
    }

    private void start(final BluetoothDevice device) {
        if (busy) return;
        busy = true;
        scan.setEnabled(false);
        demo.setEnabled(false);
        report.setLength(0);
        log.setText("");
        summary.setText("Connecting...");
        new Thread(new Runnable() {
            public void run() {
                String result;
                try {
                    result = readCar(device);
                } catch (Exception e) {
                    result = "Scan failed: " + e.getMessage();
                } finally {
                    close();
                }
                final String text = result;
                runOnUiThread(new Runnable() {
                    public void run() {
                        summary.setText(text);
                        log.setText(report.toString());
                        scan.setEnabled(true);
                        demo.setEnabled(true);
                        busy = false;
                    }
                });
            }
        }).start();
    }

    private String readCar(BluetoothDevice device) throws Exception {
        socket = device.createRfcommSocketToServiceRecord(SPP);
        // connect() and read() can block forever; closing the socket frees them.
        Thread watchdog = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(60000);
                    close();
                } catch (InterruptedException ignored) {
                }
            }
        });
        watchdog.start();
        try {
            socket.connect();
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            String id = send(in, out, "ATZ");
            if (!id.toUpperCase().contains("ELM")) {
                return "This device did not answer like an ELM327 adapter.";
            }
            send(in, out, "ATE0");
            send(in, out, "ATL0");
            send(in, out, "ATH0");
            send(in, out, "ATSP0");
            String volts = send(in, out, "ATRV").trim();
            send(in, out, "0100"); // makes the adapter find the car's protocol
            Boolean can = Obd.isCan(send(in, out, "ATDPN"));
            StringBuilder s = new StringBuilder("Voltage (adapter reading): " + volts + "\n");
            if (can == null) {
                return s + "No vehicle protocol found. Is the ignition on?";
            }
            s.append("Stored codes: ").append(describe(Obd.codes(send(in, out, "03"), "43", can))).append('\n');
            s.append("Pending codes: ").append(describe(Obd.codes(send(in, out, "07"), "47", can))).append('\n');
            int[] rpm = Obd.pid(send(in, out, "010C"), "0C", 2);
            s.append("RPM: ").append(rpm == null ? "no reply" : String.valueOf((rpm[0] * 256 + rpm[1]) / 4)).append('\n');
            int[] temp = Obd.pid(send(in, out, "0105"), "05", 1);
            s.append("Coolant: ").append(temp == null ? "no reply" : (temp[0] - 40) + " C");
            return s.toString();
        } finally {
            watchdog.interrupt();
        }
    }

    private static String describe(List<String> codes) {
        if (codes == null) return "could not read";
        if (codes.isEmpty()) return "none reported";
        return codes.toString();
    }

    private String send(InputStream in, OutputStream out, String command) throws IOException {
        out.write((command + "\r").getBytes("US-ASCII"));
        out.flush();
        StringBuilder reply = new StringBuilder();
        int c;
        while ((c = in.read()) != -1 && c != '>') {
            reply.append((char) c);
            if (reply.length() > 4000) throw new IOException("Unexpected data from device");
        }
        if (c == -1) throw new IOException("Connection closed");
        report.append("> ").append(command).append('\n')
              .append(reply.toString().replace('\r', '\n').trim()).append('\n');
        return reply.toString();
    }

    private void close() {
        BluetoothSocket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        close();
        super.onDestroy();
    }
}
