package org.opensource.pdfreader;

import android.app.Application;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

/** Initializes PDFBox resources and installs a crash logger before any activity is created. */
public final class PdfReaderApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        PDFBoxResourceLoader.init(this);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread thread, Throwable ex) {
                CrashLog.write(PdfReaderApp.this, ex);
                if (previous != null) previous.uncaughtException(thread, ex);
                else System.exit(1);
            }
        });
    }
}
