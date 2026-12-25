package org.opensource.pdfreader;

import android.content.ContentValues;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Writes uncaught errors to a public Download/OpenPdfReader/crash-*.log file for diagnosis. */
final class CrashLog {
    private CrashLog() {}

    static void write(Context context, Throwable t) {
        try {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            pw.write("Open PDF Reader 1.0.3 (versionCode 4)\n");
            pw.write("Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")\n");
            pw.write("Time: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()) + "\n");
            if (t != null) t.printStackTrace(pw);
            pw.flush();
            byte[] data = sw.toString().getBytes("UTF-8");
            String name = "crash-" + System.currentTimeMillis() + ".log";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, name);
                values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                values.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/OpenPdfReader");
                android.net.Uri uri = context.getContentResolver()
                        .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri != null) {
                    OutputStream os = context.getContentResolver().openOutputStream(uri);
                    if (os != null) {
                        try { os.write(data); } finally { os.close(); }
                    }
                    return;
                }
            }
            File dir = new File(Environment.getExternalStorageDirectory(), "Download/OpenPdfReader");
            if (dir.exists() || dir.mkdirs()) {
                FileOutputStream fos = new FileOutputStream(new File(dir, name));
                try { fos.write(data); } finally { fos.close(); }
            }
        } catch (Throwable ignored) {
        }
    }
}
