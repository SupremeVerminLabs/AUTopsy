package io.github.autopsyobd;

import android.os.ParcelFileDescriptor;
import android.print.PrintAttributes;
import android.print.PrinterCapabilitiesInfo;
import android.print.PrinterId;
import android.print.PrinterInfo;
import android.printservice.PrintJob;
import android.printservice.PrintService;
import android.printservice.PrinterDiscoverySession;
import android.widget.Toast;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Appears in Android's print list as "AUTopsy (keep as PDF)". Anything printed to it from another app that uses
 * the Android print dialog is saved as a PDF in AUTopsy instead of going to paper. It sends nothing anywhere.
 */
public class PdfPrintService extends PrintService {
    private static final String PRINTER = "autopsy-pdf";

    @Override
    protected PrinterDiscoverySession onCreatePrinterDiscoverySession() {
        return new PrinterDiscoverySession() {
            @Override
            public void onStartPrinterDiscovery(List<PrinterId> priorityList) {
                PrinterId id = generatePrinterId(PRINTER);
                PrinterCapabilitiesInfo caps = new PrinterCapabilitiesInfo.Builder(id)
                    .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, true)
                    .addMediaSize(PrintAttributes.MediaSize.ISO_A4, false)
                    .addResolution(new PrintAttributes.Resolution("300", "300 dpi", 300, 300), true)
                    .setColorModes(PrintAttributes.COLOR_MODE_COLOR | PrintAttributes.COLOR_MODE_MONOCHROME,
                        PrintAttributes.COLOR_MODE_COLOR)
                    .setMinMargins(new PrintAttributes.Margins(0, 0, 0, 0))
                    .build();
                List<PrinterInfo> list = new ArrayList<>();
                list.add(new PrinterInfo.Builder(id, "AUTopsy (keep as PDF)", PrinterInfo.STATUS_IDLE)
                    .setCapabilities(caps).build());
                addPrinters(list);
            }

            @Override
            public void onStopPrinterDiscovery() {
            }

            @Override
            public void onValidatePrinters(List<PrinterId> printerIds) {
            }

            @Override
            public void onStartPrinterStateTracking(PrinterId printerId) {
            }

            @Override
            public void onStopPrinterStateTracking(PrinterId printerId) {
            }

            @Override
            public void onDestroy() {
            }
        };
    }

    @Override
    protected void onRequestCancelPrintJob(PrintJob job) {
        job.cancel();
    }

    @Override
    protected void onPrintJobQueued(PrintJob job) {
        if (!job.isQueued()) return;
        job.start();
        ParcelFileDescriptor pfd = job.getDocument().getData();
        if (pfd == null) {
            job.fail("No document data");
            return;
        }
        try {
            FileInputStream in = new FileInputStream(pfd.getFileDescriptor());
            try {
                PdfStore.save(this, in);
            } finally {
                in.close();
                pfd.close();
            }
            job.complete();
            Toast.makeText(this, "AUTopsy kept the PDF. Open AUTopsy > Received PDF reports.", Toast.LENGTH_LONG).show();
        } catch (IOException | RuntimeException e) {
            job.fail("Could not keep the PDF: " + e.getMessage());
        }
    }
}
