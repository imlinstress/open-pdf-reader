package org.opensource.pdfreader;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * Extracts positioned text with Apache PDFBox-Android and writes a CSV file
 * (one row per text line, columns separated by wide horizontal gaps).
 */
final class CsvExporter {
    interface Callback {
        void onDone(String path, int rows);
        void onError(Exception e);
    }

    private static final float LINE_TOLERANCE_PT = 3.5f;
    private static final float COLUMN_GAP_PT = 18.0f;
    private static final float WORD_GAP_PT = 2.0f;

    private CsvExporter() {}

    static void export(final Context context, final Uri uri, final String baseName, final Callback callback) {
        Executors.newSingleThreadExecutor().execute(new Runnable() {
            @Override public void run() {
                try {
                    byte[] bytes = readBytes(context, uri);
                    PDDocument doc = PDDocument.load(bytes);
                    try {
                        PositionStripper stripper = new PositionStripper();
                        stripper.setSortByPosition(true);
                        stripper.writeText(doc, new StringWriter());
                        List<List<String>> rows = stripper.buildRows();
                        String csv = buildCsv(rows);
                        String name = sanitize(baseName) + ".csv";
                        String path = writeOutput(context, name, csv);
                        callback.onDone(path, rows.size());
                    } finally {
                        doc.close();
                    }
                } catch (Throwable e) {
                    CrashLog.write(context, e);
                    callback.onError(e instanceof Exception
                            ? (Exception) e : new RuntimeException(e));
                }
            }
        });
    }

    private static byte[] readBytes(Context context, Uri uri) throws IOException {
        InputStream in;
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            in = new FileInputStream(uri.getPath());
        } else {
            in = context.getContentResolver().openInputStream(uri);
        }
        if (in == null) throw new IOException("Cannot read document");
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String writeOutput(Context context, String name, String csv) throws IOException {
        byte[] data = csv.getBytes("UTF-8");
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OpenPdfReader");
            Uri out = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (out != null) {
                OutputStream os = context.getContentResolver().openOutputStream(out);
                if (os != null) {
                    try {
                        os.write(data);
                    } finally {
                        os.close();
                    }
                }
                return "Download/OpenPdfReader/" + name;
            }
        }
        File dir = new File(Environment.getExternalStorageDirectory(), "Download/OpenPdfReader");
        if (!dir.exists() && !dir.mkdirs()) {
            dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        }
        File file = new File(dir, name);
        FileOutputStream fos = new FileOutputStream(file);
        try {
            fos.write(data);
        } finally {
            fos.close();
        }
        return file.getAbsolutePath();
    }

    private static String sanitize(String name) {
        String s = name == null ? "document" : name.replaceAll("[^A-Za-z0-9._-]+", "_");
        if (s.length() > 80) s = s.substring(0, 80);
        return s.isEmpty() ? "document" : s;
    }

    private static String buildCsv(List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        for (List<String> row : rows) {
            if (row.isEmpty()) continue;
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(quote(row.get(i)));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String quote(String value) {
        String s = value.trim();
        if (s.indexOf(',') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0) return s;
        return '"' + s.replace("\"", "\"\"") + '"';
    }

    private static final class Item {
        final float x;
        final float y;
        final String text;

        Item(float x, float y, String text) {
            this.x = x;
            this.y = y;
            this.text = text;
        }
    }

    private static final class PositionStripper extends PDFTextStripper {
        PositionStripper() throws IOException {
            super();
        }

        final List<List<String>> rows = new ArrayList<List<String>>();
        private final List<Item> pageItems = new ArrayList<Item>();
        private int currentPage = -1;

        @Override protected void processTextPosition(TextPosition text) {
            int page = getCurrentPageNo();
            if (currentPage >= 0 && page != currentPage) {
                flushPage();
            }
            currentPage = page;
            String s = text.getUnicode();
            if (s == null || s.trim().isEmpty()) return;
            pageItems.add(new Item(text.getX(), text.getY(), s));
        }

        void flushPage() {
            if (pageItems.isEmpty()) {
                pageItems.clear();
                return;
            }
            List<Item> items = new ArrayList<Item>(pageItems);
            pageItems.clear();
            Collections.sort(items, new Comparator<Item>() {
                @Override public int compare(Item a, Item b) {
                    if (Math.abs(a.y - b.y) > LINE_TOLERANCE_PT) return Float.compare(b.y, a.y);
                    return Float.compare(a.x, b.x);
                }
            });
            List<Item> line = new ArrayList<Item>();
            float lineY = items.get(0).y;
            for (Item item : items) {
                if (!line.isEmpty() && Math.abs(item.y - lineY) > LINE_TOLERANCE_PT) {
                    rows.add(buildRow(line));
                    line.clear();
                    lineY = item.y;
                }
                line.add(item);
            }
            if (!line.isEmpty()) rows.add(buildRow(line));
        }

        List<List<String>> buildRows() {
            flushPage();
            return rows;
        }

        private static List<String> buildRow(List<Item> line) {
            List<String> cells = new ArrayList<String>();
            StringBuilder cell = new StringBuilder();
            float prevEnd = -1e9f;
            for (Item item : line) {
                if (prevEnd > -1e8f) {
                    float gap = item.x - prevEnd;
                    if (gap > COLUMN_GAP_PT) {
                        cells.add(cell.toString());
                        cell.setLength(0);
                    } else if (gap > WORD_GAP_PT) {
                        cell.append(' ');
                    }
                }
                cell.append(item.text);
                prevEnd = item.x + Math.max(1f, item.text.length() * 4.5f);
            }
            cells.add(cell.toString());
            List<String> out = new ArrayList<String>();
            for (String c : cells) {
                if (!c.trim().isEmpty()) out.add(c.trim());
            }
            return out;
        }
    }
}
