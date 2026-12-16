package io.github.autopsyobd;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

/** Names for reports received through the print service. The strict pattern also guards the file provider. */
public final class PdfFiles {
    private static final Pattern NAME = Pattern.compile("print-[0-9]{8}-[0-9]{6}-[0-9]{3}\\.pdf");

    private PdfFiles() {
    }

    public static String nameFor(long time) {
        return "print-" + new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date(time)) + ".pdf";
    }

    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }
}
