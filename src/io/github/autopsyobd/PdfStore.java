package io.github.autopsyobd;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** PDF reports received from a scan tool (print or share). Kept in app storage only; the newest few are kept. */
final class PdfStore {
    static final String AUTHORITY = "io.github.autopsyobd.pdf";
    private static final int KEEP = 10;
    private static final long MAX_BYTES = 40L * 1024 * 1024;

    private PdfStore() {
    }

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "pdfs");
        d.mkdirs();
        return d;
    }

    /** Copies a PDF in. Throws if the data is not a PDF or is very large; nothing is kept in that case. */
    static File save(Context c, InputStream in) throws IOException {
        File f = new File(dir(c), PdfFiles.nameFor(System.currentTimeMillis()));
        long total = 0;
        boolean ok = false;
        FileOutputStream out = new FileOutputStream(f);
        try {
            byte[] buf = new byte[16384];
            int n;
            byte[] head = new byte[4];
            int have = 0;
            while ((n = in.read(buf)) > 0) {
                if (have < 4) {
                    int take = Math.min(4 - have, n);
                    System.arraycopy(buf, 0, head, have, take);
                    have += take;
                }
                total += n;
                if (total > MAX_BYTES) throw new IOException("file is larger than 40 MB");
                out.write(buf, 0, n);
            }
            if (have < 4 || head[0] != '%' || head[1] != 'P' || head[2] != 'D' || head[3] != 'F') {
                throw new IOException("that is not a PDF");
            }
            ok = true;
        } finally {
            out.close();
            if (!ok) f.delete();
        }
        trim(c);
        return f;
    }

    /** Newest first. */
    static List<File> list(Context c) {
        List<File> out = new ArrayList<>();
        File[] all = dir(c).listFiles();
        if (all != null) for (File f : all) if (PdfFiles.validName(f.getName())) out.add(f);
        Collections.sort(out, Collections.reverseOrder());
        return out;
    }

    private static void trim(Context c) {
        List<File> all = list(c);
        for (int i = KEEP; i < all.size(); i++) all.get(i).delete();
    }

    static Uri uri(File f) {
        return Uri.parse("content://" + AUTHORITY + "/pdf/" + f.getName());
    }
}
