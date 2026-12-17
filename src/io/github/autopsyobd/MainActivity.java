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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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
import java.io.InputStream;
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
    private boolean pendingTest;
    private boolean pendingProbes;
    private static final int STORAGE_REQUEST = 8;
    private volatile boolean cancelTest;
    private volatile boolean testRunning;
    private String hwReadout = "", hwLog = "";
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
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (body.getTag() == null) showHome(); // refresh capture status and counts after coming back
    }

    /** Text or a PDF shared to AUTopsy, or a long-press on the AUT button asking for the review screen. */
    private void handle(Intent i) {
        if (i == null) return;
        String type = i.getType();
        if (Intent.ACTION_SEND.equals(i.getAction()) && type != null) {
            if (type.startsWith("text/")) {
                String t = i.getStringExtra(Intent.EXTRA_TEXT);
                if (t != null && !t.trim().isEmpty()) {
                    CaptureStore.add("shared text", t);
                    toast("Added to captures.");
                    showCaptures();
                }
            } else if (type.equals("application/pdf")) {
                Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) {
                    try {
                        InputStream in = getContentResolver().openInputStream(u);
                        if (in == null) throw new IOException("could not open it");
                        try {
                            PdfStore.save(this, in);
                        } finally {
                            in.close();
                        }
                        toast("PDF kept.");
                        showPdfs();
                    } catch (IOException | RuntimeException e) {
                        toast("Could not keep that PDF: " + e.getMessage());
                    }
                }
            }
            setIntent(new Intent());
        } else if (i.getBooleanExtra("review", false)) {
            showCaptures();
            setIntent(new Intent());
        }
    }

    @Override
    public void onBackPressed() {
        if (testRunning) {
            cancelTest = true;
            toast("Stopping...");
        } else if (liveRunning) {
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
        body.addView(text("HELLO! First time? Plug the adapter into the car (key on), then tap the green button. "
            + "AUTopsy tries every connection by itself and shows a readout. Send a screenshot of it.", 16));
        Button hw = button("HARDWARE TEST: click me while plugged into a car", new View.OnClickListener() {
            public void onClick(View v) {
                startHardwareTest();
            }
        });
        hw.setBackgroundColor(0xFF2E7D32);
        hw.setTextColor(Color.WHITE);
        hw.setTextSize(18);
        hw.setPadding(24, 36, 24, 36);
        Button lab = button("FEASIBILITY LAB: what can this tablet tell us?", new View.OnClickListener() {
            public void onClick(View v) {
                showLab(null);
            }
        });
        lab.setBackgroundColor(0xFF1565C0);
        lab.setTextColor(Color.WHITE);
        lab.setTextSize(16);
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
        body.addView(text("Read a scan tool's own screens or reports", 18));
        if (!captureOn()) {
            button("Turn on screen capture", new View.OnClickListener() {
                public void onClick(View v) {
                    openAccessibility();
                }
            });
        }
        button("Review captures (" + CaptureStore.count() + ")", new View.OnClickListener() {
            public void onClick(View v) {
                showCaptures();
            }
        });
        button("Received PDF reports (" + PdfStore.list(this).size() + ")", new View.OnClickListener() {
            public void onClick(View v) {
                showPdfs();
            }
        });
        body.addView(text(captureOn()
            ? "Screen capture is on: open the scan tool and tap the blue AUT button to capture a screen. Long-press it to review."
            : "Screen capture adds a floating AUT button that reads the text on the screen when you tap it. It is read-only. "
            + "You can also share text or a PDF to AUTopsy, or print to \"AUTopsy (keep as PDF)\" once that printer is enabled "
            + "in Android's printing settings.", 13));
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
        if (code == STORAGE_REQUEST) {
            if (pendingProbes) {
                pendingProbes = false;
                runProbes();
            }
            return;
        }
        if (code != LOCATION_REQUEST) return;
        if (pendingTest) {
            pendingTest = false;
            runHardwareTest();
            return;
        }
        Action then = pendingLe;
        pendingLe = null;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && then != null) searchLe(then);
        else toast("Location permission is needed to search for Bluetooth LE adapters.");
    }

    // ---- feasibility lab ----

    private void showLab(String message) {
        screen("lab");
        body.addView(text("Feasibility lab", 24));
        body.addView(text("We are working out what is possible on this tablet: can AUTopsy see trouble codes from the scan tool app at all, "
            + "and by which route? Everything here is read-only. Takes about 5 minutes.", 14));
        body.addView(text("DO THIS, IN ORDER", 16));
        body.addView(text("1. Tap Step 1 and wait for it to finish (up to a minute). Say Allow if it asks for storage.\n"
            + "2. Tap Step 2 to turn on screen capture, if it is not already on (see its note).\n"
            + "3. Open the scan tool app and connect to a car. Open the trouble codes list and tap the blue AUT button. "
            + "Do the same on a live data screen, and on any saved report or history screen.\n"
            + "4. If the scan tool has a Print, Share or Export button, try it once and pick AUTopsy as the printer or share target.\n"
            + "5. Come back here and tap Step 3, wait for it to finish, then tap Show lab report. "
            + "Take a screenshot of the top, scroll down and take another, and send both to Claude.", 14));
        if (message != null) body.addView(text(message, 15));
        button("Step 1: look around the tablet (apps, files, ports, Bluetooth)", new View.OnClickListener() {
            public void onClick(View v) {
                startProbes();
            }
        });
        if (captureOn()) {
            body.addView(text("Step 2: screen capture is ON. Open the scan tool and tap the blue AUT button on each screen.", 14));
        } else {
            button("Step 2: turn on screen capture", new View.OnClickListener() {
                public void onClick(View v) {
                    openAccessibility();
                }
            });
        }
        button("Step 3: Bluetooth deep probe (listens only, sends nothing)", new View.OnClickListener() {
            public void onClick(View v) {
                runDeepBluetooth();
            }
        });
        button("Show lab report", new View.OnClickListener() {
            public void onClick(View v) {
                showLabReport();
            }
        });
        button("Run the car hardware test", new View.OnClickListener() {
            public void onClick(View v) {
                startHardwareTest();
            }
        });
        button("Back", new View.OnClickListener() {
            public void onClick(View v) {
                showHome();
            }
        });
        body.addView(mono(ProbeLog.summary()));
    }

    private void showLabReport() {
        screen("labreport");
        body.addView(text("Lab report", 24));
        body.addView(text("Screenshot this screen, scroll down, screenshot again, and send them to Claude. Or tap Share.", 14));
        final String r = ProbeLog.report(Report.VERSION);
        body.addView(mono(r));
        button("Share lab report", new View.OnClickListener() {
            public void onClick(View v) {
                share("AUTopsy lab report", r);
            }
        });
        button("Clear lab results", new View.OnClickListener() {
            public void onClick(View v) {
                ProbeLog.clear();
                showLab("Cleared.");
            }
        });
        button("Back to the lab", new View.OnClickListener() {
            public void onClick(View v) {
                showLab(null);
            }
        });
    }

    private void startProbes() {
        if (busy) return;
        if (Build.VERSION.SDK_INT >= 23
            && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingProbes = true;
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE}, STORAGE_REQUEST);
            return;
        }
        runProbes();
    }

    private interface Probe {
        void run() throws Exception;
    }

    private void runProbes() {
        if (busy) return;
        busy = true;
        screen("busy");
        body.addView(text("Looking around the tablet", 24));
        body.addView(text("Read-only. Please wait, this can take up to a minute.", 14));
        status = text("Starting...", 16);
        body.addView(status);
        new Thread(new Runnable() {
            private void step(final String label, Probe p) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        status.setText(label);
                    }
                });
                try {
                    p.run();
                } catch (Throwable e) {
                    ProbeLog.section("err:" + label, label + " failed", e.toString());
                }
            }

            public void run() {
                final Context c = MainActivity.this;
                step("Tablet details", () -> Probes.device(c));
                step("Installed apps", () -> Probes.apps(c));
                step("Share and print options", () -> Probes.sharing(c));
                step("Local connections", () -> Probes.listeners(c));
                step("Paired Bluetooth devices", () -> Probes.bluetooth(c));
                step("System log", () -> Probes.logcat());
                step("Files (this is the slow one)", () -> Probes.storage(c));
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        showLab("Step 1 finished. Carry on with step 2 and 3, or tap Show lab report.");
                    }
                });
            }
        }).start();
    }

    private void runDeepBluetooth() {
        if (busy) return;
        final BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null || !bt.isEnabled()) {
            toast("Turn Bluetooth on first.");
            return;
        }
        busy = true;
        screen("busy");
        body.addView(text("Bluetooth deep probe", 24));
        body.addView(text("Listens only. If the scan tool app is connected to its adapter right now, close that app first. This can take a minute or two.", 14));
        status = text("Starting...", 16);
        body.addView(status);
        new Thread(new Runnable() {
            public void run() {
                StringBuilder all = new StringBuilder();
                String summary = "";
                for (final BluetoothDevice d : new ArrayList<>(bt.getBondedDevices())) {
                    final String name = d.getName() == null ? d.getAddress() : d.getName();
                    runOnUiThread(new Runnable() {
                        public void run() {
                            status.setText("Listening to " + name + " (classic)");
                        }
                    });
                    String classic = BtProbe.classicListen(d);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            status.setText("Listing " + name + " (Bluetooth LE)");
                        }
                    });
                    String le = BtProbe.bleDump(MainActivity.this, d);
                    all.append(name).append("\n  Classic serial: ").append(classic).append("\n  Bluetooth LE:\n    ")
                        .append(le.replace("\n", "\n    ")).append("\n\n");
                    summary += (summary.isEmpty() ? "" : "; ") + name + ": classic " + (classic.startsWith("could not") ? "refused" : "opened")
                        + ", LE " + (le.contains("service") ? "has services" : "nothing");
                }
                final String body2 = all.length() == 0 ? "no paired devices" : all.toString();
                final String sum = summary.isEmpty() ? "no paired devices" : summary;
                ProbeLog.section("bt.deep", "Bluetooth deep probe (listened only, sent nothing)", body2);
                ProbeLog.fact("route.bt.deep", "Bluetooth deep probe", sum, null);
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        showLab("Step 3 finished. Tap Show lab report.");
                    }
                });
            }
        }).start();
    }

    // ---- hardware test ----

    private void startHardwareTest() {
        if (busy) return;
        if (Build.VERSION.SDK_INT >= 23
            && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            pendingTest = true;
            toast("Allow Location so AUTopsy can search for Bluetooth LE adapters.");
            requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION}, LOCATION_REQUEST);
            return;
        }
        runHardwareTest();
    }

    private Connector btConnector(final BluetoothDevice d, final String name) {
        return new Connector() {
            public String describe() {
                return "Bluetooth Classic: " + name;
            }

            public String hint() {
                return null;
            }

            public Link open(StringBuilder log) throws IOException {
                return BtLink.open(d, log);
            }
        };
    }

    private Connector bleConnector(final BluetoothDevice d, final String name) {
        return new Connector() {
            public String describe() {
                return "Bluetooth LE: " + name;
            }

            public String hint() {
                return null;
            }

            public Link open(StringBuilder log) throws IOException {
                return BleLink.open(MainActivity.this, d, log);
            }
        };
    }

    private Connector wifiConnector(final ConnectHelp.HostPort hp) {
        return new Connector() {
            public String describe() {
                return "Wi-Fi: " + hp;
            }

            public String hint() {
                return null;
            }

            public Link open(StringBuilder log) throws IOException {
                return TcpLink.open(hp, log);
            }
        };
    }

    private boolean listed(String key) {
        try {
            String v = Settings.Secure.getString(getContentResolver(), key);
            return v != null && v.contains(getPackageName());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private List<String> deviceInfo(BluetoothAdapter bt, List<BluetoothDevice> paired) {
        List<String> info = new ArrayList<>();
        info.add("Tablet: " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE);
        info.add("Bluetooth: " + (bt == null ? "none" : bt.isEnabled() ? "on" : "OFF"));
        StringBuilder b = new StringBuilder();
        for (BluetoothDevice d : paired) {
            String n = d.getName() == null ? "(no name)" : d.getName();
            b.append(b.length() == 0 ? "" : "; ").append(n).append(ConnectHelp.deviceHint(n) == null ? "" : " (scan tool interface)");
        }
        info.add("Paired Bluetooth: " + (b.length() == 0 ? "none" : b));
        info.add("Screen capture: " + (captureOn() ? "on" : "off") + ", print service: "
            + (listed("enabled_print_services") ? "on" : "off"));
        return info;
    }

    private void runHardwareTest() {
        if (busy) return;
        busy = true;
        testRunning = true;
        cancelTest = false;
        screen("busy");
        body.addView(text("Hardware test running", 24));
        body.addView(text("Keep the key on and stay on this screen. It can take a few minutes if nothing answers.", 14));
        status = text("Starting...", 16);
        body.addView(status);
        final TextView trail = mono("");
        body.addView(trail);
        button("Stop test", new View.OnClickListener() {
            public void onClick(View v) {
                cancelTest = true;
                status.setText("Stopping after the current attempt...");
            }
        });
        new Thread(new Runnable() {
            private boolean success;

            private void tell(final String t) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        status.setText(t);
                    }
                });
            }

            private void line(final String t) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        trail.setText(trail.getText() + t + "\n");
                    }
                });
            }

            private void attempt(Connector c, List<HwTest.Attempt> attempts, StringBuilder full) {
                tell("Trying " + c.describe());
                Link link = null;
                StringBuilder log = new StringBuilder();
                Scan sc = null;
                String err = null;
                try {
                    link = c.open(log);
                    sc = ScanRunner.run(link, "CAR", new ScanRunner.Progress() {
                        public void step(String t) {
                            tell(t);
                        }
                    });
                } catch (IOException e) {
                    err = e.getMessage();
                } catch (RuntimeException e) {
                    err = e.toString();
                } finally {
                    if (link != null) link.close();
                }
                full.append("=== ").append(c.describe()).append(" ===\n").append(log);
                if (sc != null) {
                    for (String n : sc.notes) full.append("note: ").append(n).append('\n');
                    full.append(sc.log);
                }
                if (err != null) full.append("error: ").append(err).append('\n');
                full.append('\n');
                HwTest.Attempt a = new HwTest.Attempt(c.describe(), sc, err);
                attempts.add(a);
                success = sc != null && sc.connected;
                line((success ? "OK    " : "FAIL  ") + c.describe());
            }

            public void run() {
                List<HwTest.Attempt> attempts = new ArrayList<>();
                StringBuilder full = new StringBuilder();
                BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
                List<BluetoothDevice> paired = new ArrayList<>();
                try {
                    if (bt != null && bt.isEnabled() && bt.getBondedDevices() != null) paired.addAll(bt.getBondedDevices());
                } catch (RuntimeException e) {
                    full.append("could not list paired devices: ").append(e).append('\n');
                }
                // adapters first, scan tool interfaces last
                Collections.sort(paired, new java.util.Comparator<BluetoothDevice>() {
                    public int compare(BluetoothDevice a, BluetoothDevice b) {
                        boolean x = ConnectHelp.deviceHint(String.valueOf(a.getName())) != null;
                        boolean y = ConnectHelp.deviceHint(String.valueOf(b.getName())) != null;
                        return x == y ? 0 : x ? 1 : -1;
                    }
                });
                List<String> info = deviceInfo(bt, paired);
                for (BluetoothDevice d : paired) {
                    if (cancelTest || success) break;
                    attempt(btConnector(d, d.getName() == null ? d.getAddress() : d.getName()), attempts, full);
                }
                if (!cancelTest && !success) {
                    ConnectHelp.HostPort hp = ConnectHelp.parse("192.168.0.10:35000");
                    if (hp != null) attempt(wifiConnector(hp), attempts, full);
                }
                if (!cancelTest && !success && bt != null && bt.isEnabled()) {
                    tell("Searching for Bluetooth LE adapters (6 s)");
                    final LinkedHashMap<String, BluetoothDevice> found = new LinkedHashMap<>();
                    final BluetoothAdapter.LeScanCallback cb = (device, rssi, record) -> {
                        synchronized (found) {
                            if (device.getName() != null && !found.containsKey(device.getAddress())) found.put(device.getAddress(), device);
                        }
                    };
                    try {
                        if (bt.startLeScan(cb)) {
                            try {
                                Thread.sleep(6000);
                            } catch (InterruptedException ignored) {
                            }
                            bt.stopLeScan(cb);
                        }
                    } catch (RuntimeException e) {
                        full.append("Bluetooth LE search failed: ").append(e).append('\n');
                    }
                    List<BluetoothDevice> le;
                    synchronized (found) {
                        le = new ArrayList<>(found.values());
                    }
                    StringBuilder names = new StringBuilder();
                    for (BluetoothDevice d : le) names.append(names.length() == 0 ? "" : "; ").append(d.getName());
                    info.add("Bluetooth LE nearby: " + (names.length() == 0 ? "nothing found" : names));
                    int tried = 0;
                    for (BluetoothDevice d : le) {
                        if (cancelTest || success || tried >= 3) break;
                        boolean already = false;
                        for (BluetoothDevice p : paired) if (p.getAddress().equals(d.getAddress())) already = true;
                        if (already) continue;
                        tried++;
                        attempt(bleConnector(d, d.getName()), attempts, full);
                    }
                }
                final String readout = HwTest.readout(Report.VERSION, info, attempts, success && !cancelTest);
                final String verdict = HwTest.verdict(attempts) + (cancelTest ? " (stopped early)" : "");
                final String log = full.toString();
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        testRunning = false;
                        hwReadout = readout;
                        hwLog = log;
                        showHwResult(verdict);
                    }
                });
            }
        }).start();
    }

    private void showHwResult(String verdict) {
        screen("hwtest");
        TextView v = text(verdict, 22);
        v.setTextColor(Color.BLACK);
        v.setPadding(16, 16, 16, 16);
        v.setBackgroundColor(verdict.startsWith("WORKED") ? 0xFFC8E6C9 : verdict.startsWith("CONNECTED") ? 0xFFFFF3C4 : 0xFFFFCDD2);
        body.addView(v);
        body.addView(mono(hwReadout));
        body.addView(text("Take a screenshot of this screen and send it. The full connection log is below.", 14));
        button("Share readout + full log", new View.OnClickListener() {
            public void onClick(View x) {
                share("AUTopsy hardware test", hwReadout + "\nFULL LOG\n" + hwLog);
            }
        });
        button("Run the test again", new View.OnClickListener() {
            public void onClick(View x) {
                startHardwareTest();
            }
        });
        button("Back", new View.OnClickListener() {
            public void onClick(View x) {
                showHome();
            }
        });
        body.addView(text("FULL LOG", 16));
        body.addView(mono(hwLog));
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

    // ---- screen capture and PDFs ----

    private boolean captureOn() {
        try {
            String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return s != null && s.contains(getPackageName() + "/");
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void openAccessibility() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            toast("Find AUTopsy under installed or downloaded apps and turn it on.");
        } catch (RuntimeException e) {
            toast("This tablet hides Accessibility settings. Use Share or Print to AUTopsy instead.");
        }
    }

    private void showCaptures() {
        screen("captures");
        final List<CaptureStore.Snapshot> snaps = CaptureStore.all();
        final String c = complaint.getText().toString();
        final String r = repairs.getText().toString();
        final boolean vin = includeVin.isChecked();
        body.addView(text("Captured screens (" + snaps.size() + ")", 24));
        if (snaps.isEmpty()) {
            body.addView(text("Nothing captured yet. Open the scan tool, show a code list or live data screen, and tap the AUT button. "
                + "Captures stay in memory only and are lost when AUTopsy is closed.", 14));
        }
        for (Rules.Finding f : CaptureReport.findings(snaps)) body.addView(card(f));
        body.addView(mono(CaptureReport.text(snaps, c, r, vin)));
        button("Share report (text)", new View.OnClickListener() {
            public void onClick(View v) {
                share("AUTopsy screen report", CaptureReport.text(snaps, c, r, vin));
            }
        });
        button("Share case file (JSON)", new View.OnClickListener() {
            public void onClick(View v) {
                share("AUTopsy screen case file", CaptureReport.json(snaps, c, r, vin));
            }
        });
        button("Copy AI prompt + case file", new View.OnClickListener() {
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("AUTopsy", Prompt.withCase(CaptureReport.json(snaps, c, r, vin))));
                toast("Copied. Paste it into your AI chat.");
            }
        });
        button("Remove last capture", new View.OnClickListener() {
            public void onClick(View v) {
                CaptureStore.removeLast();
                showCaptures();
            }
        });
        button("Clear all captures", new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this).setMessage("Clear all captured screens?")
                    .setPositiveButton("Clear", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int which) {
                            CaptureStore.clear();
                            showCaptures();
                        }
                    }).setNegativeButton("Cancel", null).show();
            }
        });
        button("Back", new View.OnClickListener() {
            public void onClick(View v) {
                showHome();
            }
        });
    }

    private void showPdfs() {
        screen("pdfs");
        body.addView(text("Received PDF reports", 24));
        body.addView(text("Print to \"AUTopsy (keep as PDF)\" or share a PDF to AUTopsy from the scan tool. PDFs stay on this tablet "
            + "(the newest 10 are kept). A PDF is shared as it is: it may contain the VIN and customer details.", 14));
        List<File> files = PdfStore.list(this);
        if (files.isEmpty()) body.addView(text("None yet.", 16));
        for (final File f : files) {
            body.addView(text(f.getName() + "  (" + (f.length() / 1024) + " KB)", 15));
            button("Share with AI prompt", new View.OnClickListener() {
                public void onClick(View v) {
                    sharePdf(f);
                }
            });
            button("Delete this PDF", new View.OnClickListener() {
                public void onClick(View v) {
                    f.delete();
                    showPdfs();
                }
            });
        }
        button("Back", new View.OnClickListener() {
            public void onClick(View v) {
                showHome();
            }
        });
    }

    private void sharePdf(File f) {
        Uri u = PdfStore.uri(f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_STREAM, u);
        i.putExtra(Intent.EXTRA_SUBJECT, "AUTopsy case PDF");
        i.putExtra(Intent.EXTRA_TEXT, Prompt.forPdf(complaint.getText().toString(), repairs.getText().toString()));
        i.setClipData(ClipData.newRawUri("pdf", u));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Share PDF"));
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
