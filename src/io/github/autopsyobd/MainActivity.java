package io.github.autopsyobd;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Read-only proof of concept. Sends no clear-code, write or control commands. */
public class MainActivity extends Activity {
    private interface Action {
        void go(Connector c);
    }

    private static final int LOCATION_REQUEST = 7;
    private Action pendingLe;
    private String lastWifi = "192.168.0.10:35000";

    private LinearLayout body;
    private ScrollView scroll;
    private EditText complaint, repairs;
    private CheckBox includeVin;
    private TextView status;

    private Scan scan;
    private List<Rules.Finding> findings;
    private volatile boolean busy;
    private volatile boolean liveRunning;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(24, 24, 24, 24);
        scroll = new ScrollView(this);
        scroll.addView(body);
        setContentView(scroll);

        complaint = new EditText(this);
        complaint.setHint("Complaint and conditions (e.g. stalls when hot, intermittent)");
        complaint.setMinLines(2);
        repairs = new EditText(this);
        repairs.setHint("Already replaced or repaired (parts, dates)");
        repairs.setMinLines(2);
        includeVin = new CheckBox(this);
        includeVin.setText("Include VIN when sharing or copying");
        showHome();
    }

    @Override
    public void onBackPressed() {
        if (liveRunning) {
            liveRunning = false;
        } else if (body.getTag() != null) {
            showHome();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        liveRunning = false;
        super.onDestroy();
    }

    // ---- small view helpers ----

    private TextView text(String s, float size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, 8, 0, 8);
        return t;
    }

    private TextView mono(String s) {
        TextView t = text(s, 13);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        return t;
    }

    private Button button(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(click);
        body.addView(b);
        return b;
    }

    private void screen(String tag) {
        body.removeAllViews();
        body.setTag(tag);
        scroll.scrollTo(0, 0);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---- home ----

    private void showHome() {
        screen(null);
        body.addView(text("AUTopsy", 28));
        body.addView(text("Proof of concept. Read-only: never clears codes or runs tests. Generic OBD2 only (engine and emissions); "
            + "not tested on a car yet.", 14));
        body.addView(complaint);
        body.addView(repairs);
        body.addView(includeVin);
        button("Full scan", new View.OnClickListener() {
            public void onClick(View v) {
                choose(c -> runScan(c));
            }
        });
        button("Live data (min / max)", new View.OnClickListener() {
            public void onClick(View v) {
                choose(c -> runLive(c));
            }
        });
        button("Demo scan (fake data, no adapter)", new View.OnClickListener() {
            public void onClick(View v) {
                runScan(null);
            }
        });
        button("Demo live data (fake)", new View.OnClickListener() {
            public void onClick(View v) {
                runLive(null);
            }
        });
        button("Saved scans", new View.OnClickListener() {
            public void onClick(View v) {
                showHistory();
            }
        });
        body.addView(text("Needs an ELM327-type adapter: Bluetooth Classic (pair it in Android settings first), "
            + "Bluetooth LE (found by searching), or Wi-Fi (join its network first). Turn the ignition on, then scan. "
            + "A scan tool's own interface (VCI) will not work.", 13));
    }

    private void choose(final Action then) {
        if (busy) return;
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt != null && bt.isEnabled()) {
            Set<BluetoothDevice> bonded = bt.getBondedDevices();
            if (bonded != null) {
                for (final BluetoothDevice d : bonded) {
                    final String name = d.getName() == null ? "(no name)" : d.getName();
                    final String hint = ConnectHelp.deviceHint(name);
                    labels.add("Bluetooth: " + name + "  " + d.getAddress() + (hint == null ? "" : "\n   (looks like a scan tool interface)"));
                    actions.add(() -> then.go(new Connector() {
                        public String describe() {
                            return "Bluetooth Classic: " + name;
                        }

                        public String hint() {
                            return hint;
                        }

                        public Link open(StringBuilder log) throws IOException {
                            return BtLink.open(d, log);
                        }
                    }));
                }
            }
            labels.add("Bluetooth LE adapter: search nearby");
            actions.add(() -> searchLe(then));
        } else {
            labels.add("Bluetooth is off (turn it on for Bluetooth adapters)");
            actions.add(() -> toast("Turn Bluetooth on in Android settings."));
        }
        labels.add("Wi-Fi adapter (join its Wi-Fi network first)");
        actions.add(() -> askWifi(then));
        new AlertDialog.Builder(this).setTitle("How is the adapter connected?")
            .setItems(labels.toArray(new String[0]), (dlg, which) -> actions.get(which).run()).show();
    }

    private void askWifi(final Action then) {
        final EditText e = new EditText(this);
        e.setText(lastWifi);
        new AlertDialog.Builder(this).setTitle("Wi-Fi adapter address")
            .setMessage("Most Wi-Fi adapters use 192.168.0.10:35000. Check the adapter's label or manual.")
            .setView(e)
            .setPositiveButton("Connect", (dlg, w) -> {
                final ConnectHelp.HostPort hp = ConnectHelp.parse(e.getText().toString());
                if (hp == null) {
                    toast("Enter an address like 192.168.0.10:35000");
                    return;
                }
                lastWifi = hp.toString();
                then.go(new Connector() {
                    public String describe() {
                        return "Wi-Fi: " + hp;
                    }

                    public String hint() {
                        return "Check the tablet is joined to the adapter's own Wi-Fi network, and the address and port.";
                    }

                    public Link open(StringBuilder log) throws IOException {
                        return TcpLink.open(hp, log);
                    }
                });
            })
            .setNegativeButton("Cancel", null).show();
    }

    private void searchLe(final Action then) {
        if (Build.VERSION.SDK_INT >= 23
            && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            pendingLe = then;
            requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION}, LOCATION_REQUEST);
            return;
        }
        final BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) return;
        final LinkedHashMap<String, BluetoothDevice> found = new LinkedHashMap<>();
        final BluetoothAdapter.LeScanCallback cb = (device, rssi, record) -> {
            synchronized (found) {
                if (!found.containsKey(device.getAddress())) found.put(device.getAddress(), device);
            }
        };
        if (!bt.startLeScan(cb)) {
            toast("Could not start a Bluetooth LE search.");
            return;
        }
        toast("Searching for 6 seconds...");
        body.postDelayed(() -> {
            bt.stopLeScan(cb);
            final List<BluetoothDevice> list;
            synchronized (found) {
                list = new ArrayList<>(found.values());
            }
            if (list.isEmpty()) {
                toast("Nothing found. Check the adapter has power, and that Location is on (Android needs it for this search).");
                return;
            }
            String[] names = new String[list.size()];
            for (int i = 0; i < names.length; i++) {
                String n = list.get(i).getName();
                names[i] = (n == null ? "(no name)" : n) + "  " + list.get(i).getAddress();
            }
            new AlertDialog.Builder(this).setTitle("Choose the Bluetooth LE adapter")
                .setItems(names, (dlg, which) -> {
                    final BluetoothDevice d = list.get(which);
                    final String name = d.getName() == null ? d.getAddress() : d.getName();
                    then.go(new Connector() {
                        public String describe() {
                            return "Bluetooth LE: " + name;
                        }

                        public String hint() {
                            String h = ConnectHelp.deviceHint(name);
                            return h != null ? h : "Bluetooth LE adapters differ; share the connection log so support can be added.";
                        }

                        public Link open(StringBuilder log) throws IOException {
                            return BleLink.open(MainActivity.this, d, log);
                        }
                    });
                }).show();
        }, 6000);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (code != LOCATION_REQUEST) return;
        Action then = pendingLe;
        pendingLe = null;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && then != null) searchLe(then);
        else toast("Location permission is needed to search for Bluetooth LE adapters.");
    }

    // ---- full scan ----

    private void runScan(final Connector device) {
        if (busy) return;
        busy = true;
        screen("busy");
        body.addView(text(device == null ? "Demo scan (fake data)" : "Scanning via " + device.describe(), 22));
        status = text("Connecting...", 16);
        body.addView(status);
        new Thread(new Runnable() {
            public void run() {
                Link link = null;
                StringBuilder attempts = new StringBuilder();
                Scan result;
                try {
                    link = device == null ? new DemoLink() : device.open(attempts);
                    result = ScanRunner.run(link, device == null ? "DEMO" : "CAR", new ScanRunner.Progress() {
                        public void step(final String t) {
                            runOnUiThread(new Runnable() {
                                public void run() {
                                    status.setText(t);
                                }
                            });
                        }
                    });
                    if (!result.connected && device != null && device.hint() != null) result.notes.add(device.hint());
                } catch (IOException e) {
                    result = new Scan();
                    result.time = System.currentTimeMillis();
                    result.notes.add("Could not connect (" + device.describe() + "): " + e.getMessage());
                    if (device.hint() != null) result.notes.add(device.hint());
                } finally {
                    if (link != null) link.close();
                }
                result.log.insert(0, attempts);
                final Scan done = result;
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        scan = done;
                        findings = Rules.evaluate(done);
                        showReport(false);
                    }
                });
            }
        }).start();
    }

    private String reportText(boolean forSharing) {
        return Report.text(scan, findings, complaint.getText().toString(), repairs.getText().toString(),
            !forSharing || includeVin.isChecked());
    }

    private String caseJson() {
        return Report.json(scan, findings, complaint.getText().toString(), repairs.getText().toString(), includeVin.isChecked());
    }

    private void showReport(boolean fromHistory) {
        screen("report");
        body.addView(text(scan.source.equals("DEMO") ? "Report (DEMO DATA)" : "Report", 24));
        for (String n : scan.notes) body.addView(text("Note: " + n, 14));
        for (Rules.Finding f : findings) body.addView(card(f));
        if (findings.isEmpty()) body.addView(text("Nothing flagged by the built-in checks.", 16));
        body.addView(mono(reportText(false)));
        button("Share report (text)", new View.OnClickListener() {
            public void onClick(View v) {
                share("AUTopsy report", reportText(true));
            }
        });
        button("Share case file (JSON)", new View.OnClickListener() {
            public void onClick(View v) {
                share("AUTopsy case file", caseJson());
            }
        });
        button("Copy AI prompt + case file", new View.OnClickListener() {
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("AUTopsy", Prompt.withCase(caseJson())));
                toast("Copied. Paste it into your AI chat.");
            }
        });
        button("Share raw adapter log", new View.OnClickListener() {
            public void onClick(View v) {
                share("AUTopsy raw log", scan.log.toString());
            }
        });
        button("Save", new View.OnClickListener() {
            public void onClick(View v) {
                save();
            }
        });
        button("Back", new View.OnClickListener() {
            public void onClick(View v) {
                showHome();
            }
        });
    }

    private View card(Rules.Finding f) {
        TextView t = text("[" + f.severity + "] " + f.title + "\n" + f.detail, 15);
        t.setTextColor(Color.BLACK);
        t.setPadding(16, 12, 16, 12);
        t.setBackgroundColor(f.severity.equals("ALERT") ? 0xFFFFCDD2 : f.severity.equals("CHECK") ? 0xFFFFF3C4 : 0xFFE3F2FD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 6, 0, 6);
        t.setLayoutParams(lp);
        return t;
    }

    private void share(String subject, String content) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, subject);
        i.putExtra(Intent.EXTRA_TEXT, content);
        startActivity(Intent.createChooser(i, subject));
    }

    // ---- saved scans ----

    private File dir() {
        File d = new File(getFilesDir(), "scans");
        d.mkdirs();
        return d;
    }

    private void write(File f, String content) throws IOException {
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(content.getBytes("UTF-8"));
        } finally {
            o.close();
        }
    }

    private void save() {
        String name = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(scan.time))
            + (scan.source.equals("DEMO") ? "-demo" : "");
        try {
            write(new File(dir(), name + ".txt"), reportText(true));
            write(new File(dir(), name + ".json"), caseJson());
            toast("Saved " + name);
        } catch (IOException e) {
            toast("Could not save: " + e.getMessage());
        }
    }

    private void showHistory() {
        screen("history");
        body.addView(text("Saved scans", 24));
        File[] files = dir().listFiles();
        List<File> txt = new ArrayList<>();
        if (files != null) for (File f : files) if (f.getName().endsWith(".txt")) txt.add(f);
        Collections.sort(txt, Collections.reverseOrder());
        if (txt.isEmpty()) body.addView(text("Nothing saved yet.", 16));
        for (final File f : txt) {
            button(f.getName().replace(".txt", ""), new View.OnClickListener() {
                public void onClick(View v) {
                    showSaved(f);
                }
            });
        }
        button("Back", new View.OnClickListener() {
            public void onClick(View v) {
                showHome();
            }
        });
    }

    private void showSaved(File f) {
        String content;
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] b = new byte[(int) f.length()];
                int n = 0;
                while (n < b.length) {
                    int r = in.read(b, n, b.length - n);
                    if (r < 0) break;
                    n += r;
                }
                content = new String(b, 0, n, "UTF-8");
            } finally {
                in.close();
            }
        } catch (IOException e) {
            content = "Could not read file: " + e.getMessage();
        }
        final String shown = content;
        screen("saved");
        body.addView(mono(shown));
        button("Share", new View.OnClickListener() {
            public void onClick(View v) {
                share("AUTopsy report", shown);
            }
        });
        button("Back", new View.OnClickListener() {
            public void onClick(View v) {
                showHistory();
            }
        });
    }

    // ---- live data ----

    private void runLive(final Connector device) {
        if (busy) return;
        busy = true;
        liveRunning = true;
        screen("live");
        body.addView(text(device == null ? "Live data (DEMO)" : "Live data", 22));
        status = text("Connecting...", 14);
        body.addView(status);
        final TextView table = mono("");
        body.addView(table);
        button("Stop", new View.OnClickListener() {
            public void onClick(View v) {
                liveRunning = false;
            }
        });
        new Thread(new Runnable() {
            public void run() {
                Link link = null;
                String end = "Stopped.";
                try {
                    link = device == null ? new DemoLink() : device.open(new StringBuilder());
                    Scan s = new Scan();
                    boolean ok = ScanRunner.prepare(link, s, new ScanRunner.Progress() {
                        public void step(final String t) {
                            runOnUiThread(new Runnable() {
                                public void run() {
                                    status.setText(t);
                                }
                            });
                        }
                    });
                    if (!ok) {
                        end = s.notes.isEmpty() ? "Could not connect." : s.notes.get(0);
                    } else {
                        poll(link, s, table);
                    }
                } catch (IOException e) {
                    end = "Stopped: " + e.getMessage();
                    if (device != null && device.hint() != null) end += "\n" + device.hint();
                } finally {
                    if (link != null) link.close();
                }
                final String msg = end;
                runOnUiThread(new Runnable() {
                    public void run() {
                        liveRunning = false;
                        busy = false;
                        status.setText(msg);
                    }
                });
            }
        }).start();
    }

    private void poll(Link link, Scan s, final TextView table) throws IOException {
        Map<Integer, double[]> stats = new LinkedHashMap<>(); // last, min, max
        long started = System.currentTimeMillis();
        int passes = 0;
        while (liveRunning) {
            for (Pids.Def d : Pids.ALL) {
                if (!liveRunning) break;
                if (!s.supported.contains(d.id)) continue;
                int[] b = Obd.pid(link.send("01" + d.hex()), d.hex(), d.len);
                if (b == null) continue;
                double v = Pids.decode(d.id, b);
                double[] st = stats.get(d.id);
                if (st == null) stats.put(d.id, new double[] {v, v, v});
                else {
                    st[0] = v;
                    st[1] = Math.min(st[1], v);
                    st[2] = Math.max(st[2], v);
                }
            }
            passes++;
            final StringBuilder sb = new StringBuilder();
            for (Map.Entry<Integer, double[]> e : stats.entrySet()) {
                Pids.Def d = Pids.get(e.getKey());
                double[] st = e.getValue();
                sb.append(String.format(Locale.US, "%-24s %s\n    min %s   max %s\n", d.name, Pids.format(d, st[0]),
                    Pids.format(d, st[1]), Pids.format(d, st[2])));
            }
            final String head = String.format(Locale.US, "Reading... %d passes, %.1f s each", passes,
                (System.currentTimeMillis() - started) / 1000.0 / passes);
            runOnUiThread(new Runnable() {
                public void run() {
                    status.setText(head);
                    table.setText(sb.toString());
                }
            });
            if (stats.isEmpty()) throw new IOException("The car listed no readable live data");
        }
    }
}
