package org.opensource.pdfreader;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import com.shockwave.pdfium.PdfDocument;
import com.shockwave.pdfium.PdfiumCore;
import com.shockwave.pdfium.util.Size;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe wrapper around pdfium-android for loading PDFs and caching rendered pages.
 * All native Pdfium calls happen on a single background executor thread.
 *
 * Uses newDocument(byte[]) instead of newDocument(ParcelFileDescriptor): the latter relies on
 * reflectively reading ParcelFileDescriptor.descriptor, which was removed in Android 15/16.
 */
class PdfController {
    interface RenderCallback {
        void onRendered(int pageIndex, Bitmap bitmap);
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final LruCache<Integer, Bitmap> cache;
    private final int maxBitmapBytes;
    private final Set<Integer> pending = new HashSet<Integer>();

    private PdfiumCore core;
    private PdfDocument document;
    private byte[] documentBytes;
    private int pageCount;
    private int[] pageWidths = new int[0];
    private int[] pageHeights = new int[0];
    private int generation;
    private float lastRenderWidth;

    PdfController(Context context) {
        this.context = context.getApplicationContext();
        int budgetKb = Math.max(48 * 1024, (int) (Runtime.getRuntime().maxMemory() / 5 / 1024));
        this.maxBitmapBytes = budgetKb * 1024 / 2;
        this.cache = new LruCache<Integer, Bitmap>(budgetKb) {
            @Override protected int sizeOf(Integer key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
            @Override protected void entryRemoved(boolean evicted, Integer key, Bitmap old, Bitmap newer) {
                // Bitmaps are owned by the cache; do not recycle while a draw may be in progress.
            }
        };
    }

    synchronized int getPageCount() {
        return pageCount;
    }

    synchronized int getPageWidth(int index) {
        return index >= 0 && index < pageWidths.length ? pageWidths[index] : 612;
    }

    synchronized int getPageHeight(int index) {
        return index >= 0 && index < pageHeights.length ? pageHeights[index] : 792;
    }

    synchronized Bitmap getCached(int index) {
        return cache.get(index);
    }

    /** Raw bytes of the currently opened PDF, used by print, share, search and read-aloud. */
    synchronized byte[] getDocumentBytes() {
        return documentBytes;
    }

    /** Renders a small page thumbnail for the page-thumbnails picker (blocking, up to 8 s). */
    Bitmap renderThumbnail(final int index, final int targetWidthPx) {
        final int myGen;
        synchronized (this) {
            if (document == null || index < 0 || index >= pageCount) return null;
            myGen = generation;
        }
        Future<Bitmap> task = executor.submit(new Callable<Bitmap>() {
            @Override public Bitmap call() {
                PdfDocument doc;
                PdfiumCore pdfCore;
                int pageW;
                int pageH;
                synchronized (PdfController.this) {
                    if (myGen != generation || document == null || core == null) return null;
                    doc = document;
                    pdfCore = core;
                    pageW = pageWidths[index];
                    pageH = pageHeights[index];
                }
                try {
                    pdfCore.openPage(doc, index);
                    float scale = Math.max(0.02f, Math.min(1.0f, targetWidthPx / (float) pageW));
                    int w = Math.max(1, Math.round(pageW * scale));
                    int h = Math.max(1, Math.round(pageH * scale));
                    Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    pdfCore.renderPageBitmap(doc, bm, index, 0, 0, w, h, false);
                    return bm;
                } catch (Throwable e) {
                    CrashLog.write(context, e);
                    return null;
                }
            }
        });
        try {
            return task.get(8L, TimeUnit.SECONDS);
        } catch (Exception e) {
            return null;
        }
    }

    synchronized void close() {
        generation++;
        pending.clear();
        cache.evictAll();
        if (core != null && document != null) {
            try {
                core.closeDocument(document);
            } catch (Throwable ignored) {
            }
        }
        document = null;
        core = null;
        documentBytes = null;
        pageCount = 0;
        pageWidths = new int[0];
        pageHeights = new int[0];
    }

    void open(final Uri uri, final Runnable onOpened) {
        close();
        final int myGen = ++generation;
        executor.execute(new Runnable() {
            @Override public void run() {
                PdfiumCore newCore = null;
                PdfDocument newDoc = null;
                try {
                    final byte[] bytes = readBytes(uri);
                    if (bytes.length == 0) throw new IOException("Empty PDF file");
                    newCore = new PdfiumCore(context);
                    final PdfDocument doc = newCore.newDocument(bytes);
                    newDoc = doc;
                    final int count = newCore.getPageCount(doc);
                    if (count <= 0) throw new IOException("PDF has no pages");
                    final int[] widths = new int[count];
                    final int[] heights = new int[count];
                    for (int i = 0; i < count; i++) {
                        Size size = newCore.getPageSize(doc, i);
                        int w = size != null ? size.getWidth() : 0;
                        int h = size != null ? size.getHeight() : 0;
                        if (w <= 0 || h <= 0) {
                            newCore.openPage(doc, i);
                            w = newCore.getPageWidthPoint(doc, i);
                            h = newCore.getPageHeightPoint(doc, i);
                        }
                        widths[i] = Math.max(1, w);
                        heights[i] = Math.max(1, h);
                    }
                    synchronized (PdfController.this) {
                        if (myGen != generation) {
                            newCore.closeDocument(doc);
                            return;
                        }
                        documentBytes = bytes;
                        core = newCore;
                        document = doc;
                        pageCount = count;
                        pageWidths = widths;
                        pageHeights = heights;
                        lastRenderWidth = 0f;
                        pending.clear();
                        cache.evictAll();
                    }
                    main.post(onOpened);
                } catch (final Throwable e) {
                    if (newCore != null && newDoc != null) {
                        try { newCore.closeDocument(newDoc); } catch (Throwable ignored) {}
                    }
                    CrashLog.write(context, e);
                    main.post(new Runnable() {
                        @Override public void run() {
                            onOpenFailed(e);
                        }
                    });
                }
            }
        });
    }

    private byte[] readBytes(Uri uri) throws IOException {
        InputStream in;
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            in = new FileInputStream(new File(uri.getPath()));
        } else {
            in = context.getContentResolver().openInputStream(uri);
        }
        if (in == null) throw new IOException("Cannot open PDF URI");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            try { in.close(); } catch (IOException ignored) {}
        }
    }

    void onOpenFailed(Throwable e) {
        // Overridden by activity to show an error toast.
    }

    void requestRender(final int index, final int targetWidthPx) {
        final int myGen;
        synchronized (this) {
            if (document == null || index < 0 || index >= pageCount) return;
            if (cache.get(index) != null || pending.contains(index)) return;
            if (lastRenderWidth > 0f && Math.abs(targetWidthPx - lastRenderWidth) > lastRenderWidth * 0.25f) {
                cache.evictAll();
            }
            lastRenderWidth = targetWidthPx;
            pending.add(index);
            myGen = generation;
        }
        executor.execute(new Runnable() {
            @Override public void run() {
                Bitmap bitmap = null;
                final PdfDocument doc;
                final PdfiumCore pdfCore;
                final int pageW;
                final int pageH;
                synchronized (PdfController.this) {
                    if (myGen != generation || core == null || document == null) {
                        if (myGen == generation) pending.remove(index);
                        return;
                    }
                    if (cache.get(index) != null) {
                        pending.remove(index);
                        return;
                    }
                    doc = document;
                    pdfCore = core;
                    pageW = pageWidths[index];
                    pageH = pageHeights[index];
                }
                try {
                    pdfCore.openPage(doc, index);
                    float scale = Math.max(0.02f, Math.min(4.0f, targetWidthPx / (float) pageW));
                    // Never allocate a bitmap larger than half the cache budget, otherwise
                    // LruCache.put() would immediately evict it and the page would stay blank.
                    float maxPixels = maxBitmapBytes / 4f;
                    float pixelCapScale = (float) Math.sqrt(maxPixels / ((double) pageW * pageH));
                    if (scale > pixelCapScale) scale = Math.max(0.02f, pixelCapScale);
                    int w = Math.max(1, Math.round(pageW * scale));
                    int h = Math.max(1, Math.round(pageH * scale));
                    bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    pdfCore.renderPageBitmap(doc, bitmap, index, 0, 0, w, h, false);
                } catch (Throwable e) {
                    CrashLog.write(context, e);
                    bitmap = null;
                }
                final Bitmap rendered = bitmap;
                synchronized (PdfController.this) {
                    if (myGen == generation) pending.remove(index);
                }
                if (rendered != null && myGen == generation) {
                    synchronized (PdfController.this) {
                        if (myGen == generation) cache.put(index, rendered);
                    }
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (callback != null) callback.onRendered(index, rendered);
                        }
                    });
                }
            }
        });
    }

    RenderCallback callback;
}
