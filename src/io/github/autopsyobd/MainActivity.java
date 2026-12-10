package io.github.autopsyobd;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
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

/** Read-only proof of concept. Sends no clear-code, write or control commands. */
public class MainActivity extends Activity {
    private interface DeviceChoice {
        void chosen(BluetoothDevice device);
    }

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
        button("Full scan (Bluetooth adapter)", new View.OnClickListener() {
            public void onClick(View v) {
                pick(new DeviceChoice() {
                    public void chosen(BluetoothDevice d) {
                        runScan(d);
                    }
                });
            }
        });
        button("Live data (min / max)", new View.OnClickListener() {
            public void onClick(View v) {
                pick(new DeviceChoice() {
                    public void chosen(BluetoothDevice d) {
                        runLive(d);
                    }
                });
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
        body.addView(text("Pair your ELM327-type Bluetooth Classic adapter in Android settings first, "
            + "turn the ignition on, then choose a scan. Wi-Fi and BLE adapters are not supported yet.", 13));
    }

    private void pick(final DeviceChoice then) {
        if (busy) return;
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null || !bt.isEnabled()) {
            toast("Turn Bluetooth on first.");
            return;
        }
        final List<BluetoothDevice> devices = new ArrayList<>(bt.getBondedDevices());
        if (devices.isEmpty()) {
            toast("No paired devices. Pair the adapter in Android settings.");
            return;
        }
        String[] names = new String[devices.size()];
        for (int i = 0; i < names.length; i++) names[i] = devices.get(i).getName() + "\n" + devices.get(i).getAddress();
        new AlertDialog.Builder(this).setTitle("Choose your OBD2 adapter")
            .setItems(names, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    then.chosen(devices.get(which));
                }
            }).show();
    }

    // ---- full scan ----

    private void runScan(final BluetoothDevice device) {
        if (busy) return;
        busy = true;
        screen("busy");
        body.addView(text(device == null ? "Demo scan (fake data)" : "Scanning", 22));
        status = text("Connecting...", 16);
        body.addView(status);
        new Thread(new Runnable() {
            public void run() {
                BtLink bt = null;
                Scan result;
                try {
                    Link link;
                    if (device == null) {
                        link = new DemoLink();
                    } else {
                        bt = BtLink.open(device);
                        link = bt;
                    }
                    result = ScanRunner.run(link, device == null ? "DEMO" : "CAR", new ScanRunner.Progress() {
                        public void step(final String t) {
                            runOnUiThread(new Runnable() {
                                public void run() {
                                    status.setText(t);
                                }
                            });
                        }
                    });
                } catch (IOException e) {
                    result = new Scan();
                    result.time = System.currentTimeMillis();
                    result.notes.add("Could not connect to the adapter: " + e.getMessage());
                } finally {
                    if (bt != null) bt.close();
                }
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

    private void runLive(final BluetoothDevice device) {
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
                BtLink bt = null;
                String end = "Stopped.";
                try {
                    Link link;
                    if (device == null) {
                        link = new DemoLink();
                    } else {
                        bt = BtLink.open(device);
                        link = bt;
                    }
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
                } finally {
                    if (bt != null) bt.close();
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
