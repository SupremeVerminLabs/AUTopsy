import io.github.autopsyobd.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ProbeTest {
    static int n;

    static void yes(boolean c, String what) {
        n++;
        if (!c) throw new AssertionError("case " + n + ": " + what);
    }

    public static void main(String[] a) {
        ProbeLog.clear();
        yes(ProbeLog.isEmpty() && ProbeLog.summary().contains("nothing tested yet"), "empty log");
        ProbeLog.fact("route.files", "Files on storage", "12 report files", true);
        ProbeLog.fact("route.logcat", "Other apps' logs", "own log only", false);
        ProbeLog.fact("route.print", "Print from the scan tool", "needs a test", null);
        ProbeLog.fact("app", "Scan tool app", "com.example 1.0", true);
        ProbeLog.fact("route.files", "Files on storage", "13 report files", true); // replaces
        ProbeLog.section("s1", "Storage", "a\nb");
        String s = ProbeLog.summary();
        yes(s.indexOf("ROUTES") < s.indexOf("WHAT WE FOUND"), "routes first");
        yes(s.contains("[YES] Files on storage: 13 report files") && !s.contains("12 report"), "replace by key");
        yes(s.contains("[NO]  Other apps' logs") && s.contains("[ ? ] Print from the scan tool"), "marks");
        yes(s.indexOf("Scan tool app") > s.indexOf("WHAT WE FOUND"), "plain facts below the routes");
        String r = ProbeLog.report("v9");
        yes(r.contains("=== Storage ===") && r.contains("v9"), "report has sections");
        char[] big = new char[20000];
        java.util.Arrays.fill(big, 'x');
        ProbeLog.section("big", "Big", new String(big));
        yes(ProbeLog.report("v").length() < 12000, "body capped");
        for (int i = 0; i < 100; i++) ProbeLog.section("k" + i, "t", "b");
        yes(ProbeLog.report("v").split("=== ").length - 1 <= 60, "section count capped");
        ProbeLog.clear();
        yes(ProbeLog.isEmpty(), "cleared");

        String proc = "  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode\n"
            + "   0: 0100007F:1F90 00000000:0000 0A 00000000:00000000 00:00000000 00000000 10123        0 12345 1 0\n"
            + "   1: 00000000:0050 00000000:0000 0A 00000000:00000000 00:00000000 00000000     0        0 22 1 0\n"
            + "   2: 0100007F:C350 0100007F:1F90 01 00000000:00000000 00:00000000 00000000 10123        0 33 1 0\n"
            + "   3: 00000000000000000000000001000000:1F91 00000000000000000000000000000000:0000 0A 00000000:00000000 00:00000000 00000000 10200 0 44 1 0\n"
            + "garbage line\n";
        List<ProcNet.Listener> l = ProcNet.listening(proc);
        yes(l.size() == 3, "three listeners, got " + l.size());
        yes(l.get(0).port == 8080 && l.get(0).uid == 10123 && l.get(0).localOnly, "first listener");
        yes(l.get(1).port == 80 && l.get(1).uid == 0 && !l.get(1).localOnly, "all-interface listener");
        yes(l.get(2).port == 8081 && l.get(2).localOnly, "ipv6 loopback");

        Map<String, Integer> c = new LinkedHashMap<>();
        c.put("android.widget.TextView", 40);
        c.put("android.view.SurfaceView", 1);
        c.put("android.widget.Button", 3);
        String t = ScreenStructure.summary(c, 60, 38, 4, 2);
        yes(t.contains("with text: 38") && t.contains("SurfaceView x1") && t.contains("TextView x40") && t.contains("text is readable"), "structure summary");
        yes(ScreenStructure.summary(new LinkedHashMap<String, Integer>(), 5, 1, 0, 0).contains("drawn as a picture"), "unreadable verdict");
        System.out.println("all " + n + " probe checks passed");
    }
}
