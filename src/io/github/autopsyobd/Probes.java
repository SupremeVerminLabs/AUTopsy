package io.github.autopsyobd;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelUuid;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Read-only look at what this tablet exposes. Each probe writes its findings into {@link ProbeLog}. */
final class Probes {
    private static final Pattern INTERESTING = Pattern.compile("autel|otofix|maxi|obd|elm327|vci|diag|teamviewer", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIR_HINT = Pattern.compile("autel|otofix|maxi|diag|report|log|record|vci|obd", Pattern.CASE_INSENSITIVE);
    private static final Set<String> FILE_EXT = new HashSet<>(java.util.Arrays.asList(
        "pdf", "txt", "csv", "log", "json", "xml", "db", "sqlite", "dat", "bin", "zip", "xlsx", "xls", "html", "htm", "rpt"));
    private static final Set<String> TEXT_EXT = new HashSet<>(java.util.Arrays.asList("txt", "csv", "log", "json", "xml", "html", "htm", "rpt"));
    private static final Set<String> SKIP_DIRS = new HashSet<>(java.util.Arrays.asList("DCIM", "Pictures", "Movies", "Music", "Ringtones"));

    private Probes() {
    }

    private static String when(long t) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(t));
    }

    static void device(Context c) {
        String v = Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
        ProbeLog.fact("dev", "Tablet", v, null);
        ProbeLog.section("dev", "Device", v + "\nbuild: " + Build.FINGERPRINT
            + "\nNote: Android 10 and newer hide other apps' files and network sockets, so some probes only work on older Android.");
    }

    private static boolean isSystem(ApplicationInfo ai) {
        return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    static void apps(Context c) {
        PackageManager pm = c.getPackageManager();
        List<PackageInfo> all = pm.getInstalledPackages(0);
        StringBuilder user = new StringBuilder();
        List<PackageInfo> hits = new ArrayList<>();
        int userCount = 0;
        for (PackageInfo p : all) {
            if (p.applicationInfo == null) continue;
            String label = String.valueOf(pm.getApplicationLabel(p.applicationInfo));
            boolean hit = INTERESTING.matcher(p.packageName + " " + label).find() && !p.packageName.equals(c.getPackageName());
            if (hit) hits.add(p);
            if (!isSystem(p.applicationInfo) || hit) {
                userCount++;
                user.append(hit ? "* " : "  ").append(label).append("  ").append(p.packageName).append("  v").append(p.versionName).append('\n');
            }
        }
        ProbeLog.section("apps", "Installed apps that are not part of Android (* = looks like a scan tool or remote tool)",
            userCount == 0 ? "none" : user.toString());
        StringBuilder names = new StringBuilder();
        for (PackageInfo p : hits) names.append(names.length() == 0 ? "" : "; ").append(pm.getApplicationLabel(p.applicationInfo)).append(" (").append(p.packageName).append(')');
        ProbeLog.fact("app", "Scan tool or remote apps found", hits.isEmpty() ? "none matched" : names.toString(), !hits.isEmpty());

        StringBuilder detail = new StringBuilder();
        int answering = 0;
        for (PackageInfo p : hits) {
            try {
                PackageInfo f = pm.getPackageInfo(p.packageName, PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
                    | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS | PackageManager.GET_PERMISSIONS);
                ApplicationInfo ai = f.applicationInfo;
                detail.append(pm.getApplicationLabel(ai)).append("  ").append(f.packageName).append("  v").append(f.versionName)
                    .append("\n  targetSdk ").append(ai.targetSdkVersion)
                    .append(", debuggable: ").append((ai.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 ? "yes" : "no")
                    .append(", backup allowed: ").append((ai.flags & ApplicationInfo.FLAG_ALLOW_BACKUP) != 0 ? "yes" : "no").append('\n');
                detail.append("  exported screens: ").append(exported(f.activities)).append('\n');
                StringBuilder sv = new StringBuilder();
                if (f.services != null) {
                    for (ServiceInfo s : f.services) if (s.exported && s.permission == null) sv.append(sv.length() == 0 ? "" : ", ").append(s.name);
                }
                detail.append("  exported services without a permission: ").append(sv.length() == 0 ? "none" : sv).append('\n');
                StringBuilder pr = new StringBuilder();
                int asked = 0;
                if (f.providers != null) {
                    for (ProviderInfo pi : f.providers) {
                        if (!pi.exported) continue;
                        pr.append("\n    ").append(pi.authority).append(" read permission: ").append(pi.readPermission == null ? "none" : pi.readPermission);
                        if (pi.readPermission == null && pi.authority != null && asked++ < 8) {
                            String r = askProvider(c, pi.authority.split(";")[0]);
                            pr.append("\n      asked it: ").append(r);
                            if (r.startsWith("answered")) answering++;
                        }
                    }
                }
                detail.append("  exported data providers: ").append(pr.length() == 0 ? "none" : pr).append('\n');
                if (f.requestedPermissions != null) {
                    detail.append("  asks for: ");
                    int n = 0;
                    for (String s : f.requestedPermissions) {
                        if (n++ >= 25) break;
                        detail.append(s.replace("android.permission.", "")).append(' ');
                    }
                    detail.append('\n');
                }
                detail.append('\n');
            } catch (Exception e) {
                detail.append(p.packageName).append(": could not inspect (").append(e.getClass().getSimpleName()).append(")\n\n");
            }
        }
        ProbeLog.section("apps.detail", "What those apps expose to other apps", hits.isEmpty() ? "no matching apps" : detail.toString());
        ProbeLog.fact("route.provider", "Data providers other apps can read", hits.isEmpty() ? "no scan tool app found" : answering + " answered",
            hits.isEmpty() ? null : answering > 0);
    }

    private static String exported(ActivityInfo[] list) {
        if (list == null) return "none";
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (ActivityInfo a : list) {
            if (a.exported && a.permission == null) {
                if (n++ < 12) b.append(b.length() == 0 ? "" : ", ").append(a.name.substring(a.name.lastIndexOf('.') + 1));
            }
        }
        return n == 0 ? "none" : n + " (" + b + (n > 12 ? ", ..." : "") + ")";
    }

    private static String askProvider(Context c, String authority) {
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(Uri.parse("content://" + authority), null, null, null, null);
            if (cur == null) return "refused (no data)";
            StringBuilder cols = new StringBuilder();
            String[] names = cur.getColumnNames();
            for (int i = 0; i < Math.min(names.length, 10); i++) cols.append(i == 0 ? "" : ", ").append(names[i]);
            return "answered: " + cur.getCount() + " rows, columns [" + cols + "]";
        } catch (RuntimeException e) {
            return "refused (" + e.getClass().getSimpleName() + ")";
        } finally {
            if (cur != null) cur.close();
        }
    }

    static void sharing(Context c) {
        PackageManager pm = c.getPackageManager();
        StringBuilder b = new StringBuilder();
        for (String type : new String[] {"application/pdf", "text/plain"}) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(type);
            b.append("Apps that can receive a shared ").append(type).append(":\n");
            for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
                b.append("  ").append(r.loadLabel(pm)).append("  ").append(r.activityInfo.packageName).append('\n');
            }
        }
        List<ResolveInfo> ps = pm.queryIntentServices(new Intent("android.printservice.PrintService"), 0);
        b.append("\nPrint services installed:\n");
        StringBuilder pn = new StringBuilder();
        for (ResolveInfo r : ps) {
            b.append("  ").append(r.loadLabel(pm)).append("  ").append(r.serviceInfo.packageName).append('\n');
            pn.append(pn.length() == 0 ? "" : ", ").append(r.loadLabel(pm));
        }
        String enabled = null;
        try {
            enabled = Settings.Secure.getString(c.getContentResolver(), "enabled_print_services");
        } catch (RuntimeException ignored) {
        }
        b.append("\nEnabled print services setting: ").append(enabled == null || enabled.isEmpty() ? "none" : enabled).append('\n');
        boolean a11y = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).resolveActivity(pm) != null;
        boolean printUi = new Intent("android.settings.ACTION_PRINT_SETTINGS").resolveActivity(pm) != null;
        b.append("Accessibility settings screen present: ").append(a11y ? "yes" : "NO").append('\n');
        b.append("Printing settings screen present: ").append(printUi ? "yes" : "NO").append('\n');
        ProbeLog.section("share", "Sharing, printing and settings screens", b.toString());
        ProbeLog.fact("a11y", "Accessibility settings screen", a11y ? "present" : "missing (screen capture would be hard to turn on)", a11y);
        ProbeLog.fact("route.print", "Print or share a report from the scan tool",
            "needs your test: try Print or Share in the scan tool and look for AUTopsy. Print services here: " + (pn.length() == 0 ? "none" : pn)
            + (printUi ? "" : ". No printing settings screen"), null);
    }

    static void listeners(Context c) {
        PackageManager pm = c.getPackageManager();
        StringBuilder b = new StringBuilder();
        int total = 0, hits = 0;
        boolean readable = false;
        for (String file : new String[] {"/proc/net/tcp", "/proc/net/tcp6"}) {
            try {
                BufferedReader r = new BufferedReader(new FileReader(file));
                StringBuilder content = new StringBuilder();
                try {
                    String line;
                    while ((line = r.readLine()) != null) content.append(line).append('\n');
                } finally {
                    r.close();
                }
                readable = true;
                for (ProcNet.Listener l : ProcNet.listening(content.toString())) {
                    String[] pk = pm.getPackagesForUid(l.uid);
                    String who = pk == null || pk.length == 0 ? "uid " + l.uid : pk[0];
                    total++;
                    boolean hit = INTERESTING.matcher(who).find();
                    if (hit) hits++;
                    b.append(hit ? "* " : "  ").append("port ").append(l.port).append(l.localOnly ? " (this tablet only)" : " (reachable from the network)")
                        .append("  ").append(who).append('\n');
                }
            } catch (IOException | RuntimeException e) {
                b.append(file).append(": not readable (").append(e.getClass().getSimpleName()).append(")\n");
            }
        }
        ProbeLog.section("net", "Programs listening for connections (* = scan tool)", b.length() == 0 ? "none" : b.toString());
        ProbeLog.fact("route.local", "Scan tool app listening on a local port", !readable ? "this Android hides the list"
            : hits > 0 ? hits + " listener(s) found" : "none (" + total + " other listeners)", !readable ? null : hits > 0);
    }

    static void bluetooth(Context c) {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null || !bt.isEnabled()) {
            ProbeLog.fact("route.bt", "Bluetooth interface details", bt == null ? "no Bluetooth" : "Bluetooth is off", null);
            return;
        }
        StringBuilder b = new StringBuilder();
        StringBuilder facts = new StringBuilder();
        for (BluetoothDevice d : bt.getBondedDevices()) {
            String name = d.getName() == null ? "(no name)" : d.getName();
            String addr = d.getAddress() == null ? "" : d.getAddress().substring(0, Math.min(8, d.getAddress().length())) + ":..";
            int type = d.getType();
            BluetoothClass bc = d.getBluetoothClass();
            ParcelUuid[] uuids = d.getUuids();
            boolean spp = false;
            StringBuilder u = new StringBuilder();
            if (uuids != null) {
                for (ParcelUuid p : uuids) {
                    String s = p.toString().toLowerCase(Locale.US);
                    if (s.startsWith("00001101")) spp = true;
                    u.append("\n      ").append(s).append(s.startsWith("00001101") ? "  (serial port)" : "");
                }
            }
            b.append(name).append("  ").append(addr).append("\n  type: ").append(type == 1 ? "classic" : type == 2 ? "LE only" : type == 3 ? "dual (classic + LE)" : "unknown")
                .append(", class: ").append(bc == null ? "?" : String.format(Locale.US, "0x%04X", bc.getDeviceClass()))
                .append(", serial-port service listed: ").append(uuids == null ? "unknown (not fetched)" : spp ? "yes" : "NO")
                .append("\n  services:").append(uuids == null ? " not fetched" : u.length() == 0 ? " none listed" : u).append("\n\n");
            facts.append(facts.length() == 0 ? "" : "; ").append(name).append(": ").append(type == 3 ? "dual" : type == 2 ? "LE" : type == 1 ? "classic" : "?")
                .append(uuids == null ? "" : spp ? ", serial yes" : ", serial NO");
        }
        ProbeLog.section("bt", "Paired Bluetooth devices", b.length() == 0 ? "none paired" : b.toString());
        ProbeLog.fact("route.bt", "Paired Bluetooth interfaces (details; deep probe tells more)", facts.length() == 0 ? "none paired" : facts.toString(), null);
    }

    static void logcat() {
        final StringBuilder lines = new StringBuilder();
        final int[] count = new int[1];
        final Set<String> pids = new HashSet<>();
        int mine = android.os.Process.myPid();
        Process p = null;
        try {
            p = new ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "800").redirectErrorStream(true).start();
            final Process fp = p;
            final int me = mine;
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        BufferedReader r = new BufferedReader(new InputStreamReader(fp.getInputStream()));
                        String line;
                        while ((line = r.readLine()) != null) {
                            count[0]++;
                            String[] f = line.trim().split("\\s+");
                            if (f.length > 3 && f[2].matches("\\d+")) {
                                synchronized (pids) {
                                    pids.add(f[2]);
                                }
                                if (!f[2].equals(String.valueOf(me)) && lines.length() < 1800) lines.append(line.length() > 140 ? line.substring(0, 140) : line).append('\n');
                            }
                        }
                    } catch (IOException ignored) {
                    }
                }
            });
            t.start();
            t.join(6000);
        } catch (IOException | InterruptedException | RuntimeException e) {
            ProbeLog.section("logcat", "System log", "could not run: " + e);
            ProbeLog.fact("route.logcat", "Other apps' logs", "could not run", false);
            return;
        } finally {
            if (p != null) p.destroy();
        }
        int others;
        synchronized (pids) {
            others = pids.size() - (pids.contains(String.valueOf(mine)) ? 1 : 0);
        }
        boolean seen = others > 0;
        ProbeLog.section("logcat", "System log (sample from other apps)", count[0] + " lines read, from " + others + " other processes\n"
            + (seen ? lines : "Only AUTopsy's own lines are visible.\nTo unlock the rest, connect the tablet to a computer with USB debugging on and run:\n"
            + "  adb shell pm grant io.github.autopsyobd android.permission.READ_LOGS\nThen run this probe again."));
        ProbeLog.fact("route.logcat", "Other apps' logs (might show the scan tool's traffic)",
            seen ? others + " other processes visible" : "own log only; needs a one-time adb permission", seen ? Boolean.TRUE : Boolean.FALSE);
    }

    static void storage(Context c) {
        if (Build.VERSION.SDK_INT >= 23 && c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ProbeLog.section("files", "Files on the tablet", "Storage permission was not given.");
            ProbeLog.fact("route.files", "Report, log or data files from the scan tool", "storage permission not given", null);
            return;
        }
        File root = Environment.getExternalStorageDirectory();
        final List<File> found = new ArrayList<>();
        List<String> dirHits = new ArrayList<>();
        StringBuilder top = new StringBuilder();
        int[] budget = {20000};
        File[] kids = root.listFiles();
        if (kids == null) {
            ProbeLog.section("files", "Files on the tablet", "Could not list " + root + " (Android blocks it).");
            ProbeLog.fact("route.files", "Report, log or data files from the scan tool", "storage is blocked", false);
            return;
        }
        Arrays_sort(kids);
        for (File k : kids) {
            int before = found.size();
            walk(k, 0, found, dirHits, budget);
            top.append("  ").append(k.getName()).append(k.isDirectory() ? "/" : "").append("  (").append(found.size() - before).append(" data-type files)\n");
        }
        Collections.sort(found, new Comparator<File>() {
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        StringBuilder b = new StringBuilder("Top level of " + root + ":\n").append(top);
        b.append("\nFolders whose names look related:\n");
        if (dirHits.isEmpty()) b.append("  none\n");
        for (int i = 0; i < Math.min(30, dirHits.size()); i++) b.append("  ").append(dirHits.get(i)).append('\n');
        b.append("\nNewest data-type files (pdf, txt, csv, log, json, xml, db, zip ...):\n");
        int withCodes = 0;
        StringBuilder codeFiles = new StringBuilder();
        for (int i = 0; i < found.size(); i++) {
            File f = found.get(i);
            if (i < 60) b.append("  ").append(when(f.lastModified())).append("  ").append(f.length() / 1024).append(" KB  ").append(rel(root, f)).append('\n');
            String ext = ext(f);
            if (TEXT_EXT.contains(ext) && f.length() <= 300 * 1024 && withCodes < 15) {
                List<ScreenParse.Code> cs = ScreenParse.codes(head(f, 20000));
                if (!cs.isEmpty()) {
                    withCodes++;
                    codeFiles.append("  ").append(rel(root, f)).append(": ");
                    for (int k = 0; k < Math.min(5, cs.size()); k++) codeFiles.append(cs.get(k).code).append(' ');
                    codeFiles.append('\n');
                }
            }
        }
        b.append("\nText files that contain trouble codes:\n").append(withCodes == 0 ? "  none\n" : codeFiles);
        ProbeLog.section("files", "Files on the tablet", b.toString());
        ProbeLog.fact("route.files", "Report, log or data files from the scan tool",
            found.size() + " data-type files, " + withCodes + " text files with trouble codes, " + dirHits.size() + " related folders", !found.isEmpty() && (withCodes > 0 || !dirHits.isEmpty()));
    }

    private static void Arrays_sort(File[] f) {
        java.util.Arrays.sort(f, new Comparator<File>() {
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
    }

    private static String rel(File root, File f) {
        String p = f.getAbsolutePath();
        String r = root.getAbsolutePath();
        return p.startsWith(r) ? p.substring(r.length()) : p;
    }

    private static String ext(File f) {
        String n = f.getName();
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1).toLowerCase(Locale.US);
    }

    private static void walk(File f, int depth, List<File> found, List<String> dirHits, int[] budget) {
        if (budget[0]-- <= 0 || depth > 6) return;
        if (f.isDirectory()) {
            if (depth == 0 && SKIP_DIRS.contains(f.getName())) return;
            if (DIR_HINT.matcher(f.getName()).find()) dirHits.add(f.getAbsolutePath());
            File[] kids = f.listFiles();
            if (kids == null) return;
            for (File k : kids) walk(k, depth + 1, found, dirHits, budget);
        } else if (FILE_EXT.contains(ext(f))) {
            found.add(f);
        }
    }

    private static String head(File f, int max) {
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[(int) Math.min(max, f.length())];
                int n = in.read(buf);
                return n <= 0 ? "" : new String(buf, 0, n, "UTF-8");
            } finally {
                in.close();
            }
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }
}
