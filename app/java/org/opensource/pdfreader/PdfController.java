package org.opensource.pdfreader;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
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
 * Thread-safe wrapper around Android's system PdfRenderer for page sizing and rendering.
 * All native PdfRenderer calls happen on a single background executor thread.
 *
 * The opened PDF's bytes are kept for print, share, search and read-aloud, and written to a
 * private cache file so PdfRenderer gets a stable seekable ParcelFileDescriptor even when the
 * original Uri is a virtual content document.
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

    private PdfRenderer renderer;
    private ParcelFileDescriptor pfd;
    private File cacheFile;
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
            if (renderer == null || index < 0 || index >= pageCount) return null;
            myGen = generation;
        }
        Future<Bitmap> task = executor.submit(new Callable<Bitmap>() {
            @Override public Bitmap call() {
                synchronized (PdfController.this) {
                    if (myGen != generation || renderer == null) return null;
                }
                try {
                    return renderPage(index, targetWidthPx, true);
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
        if (renderer != null) {
            try { renderer.close(); } catch (Throwable ignored) {}
            renderer = null;
        }
        if (pfd != null) {
            try { pfd.close(); } catch (Throwable ignored) {}
            pfd = null;
        }
        if (cacheFile != null) {
            //noinspection ResultOfMethodCallIgnored
            cacheFile.delete();
            cacheFile = null;
        }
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
                PdfRenderer newRenderer = null;
                ParcelFileDescriptor newPfd = null;
                File newCacheFile = null;
                try {
                    final byte[] bytes = readBytes(uri);
                    if (bytes.length == 0) throw new IOException("Empty PDF file");
                    newCacheFile = new File(context.getCacheDir(), "current.pdf");
                    FileOutputStream out = new FileOutputStream(newCacheFile);
                    try { out.write(bytes); } finally { out.close(); }
                    newPfd = ParcelFileDescriptor.open(newCacheFile, ParcelFileDescriptor.MODE_READ_ONLY);
                    newRenderer = new PdfRenderer(newPfd);
                    final int count = newRenderer.getPageCount();
                    if (count <= 0) throw new IOException("PDF has no pages");
                    final int[] widths = new int[count];
                    final int[] heights = new int[count];
                    for (int i = 0; i < count; i++) {
                        PdfRenderer.Page p = newRenderer.openPage(i);
                        try {
                            widths[i] = Math.max(1, p.getWidth());
                            heights[i] = Math.max(1, p.getHeight());
                        } finally {
                            p.close();
                        }
                    }
                    synchronized (PdfController.this) {
                        if (myGen != generation) {
                            newRenderer.close();
                            try { newPfd.close(); } catch (IOException ignored) {}
                            //noinspection ResultOfMethodCallIgnored
                            newCacheFile.delete();
                            return;
                        }
                        documentBytes = bytes;
                        renderer = newRenderer;
                        pfd = newPfd;
                        cacheFile = newCacheFile;
                        pageCount = count;
                        pageWidths = widths;
                        pageHeights = heights;
                        lastRenderWidth = 0f;
                        pending.clear();
                        cache.evictAll();
                    }
                    main.post(onOpened);
                } catch (final Throwable e) {
                    if (newRenderer != null) {
                        try { newRenderer.close(); } catch (Throwable ignored) {}
                    }
                    if (newPfd != null) {
                        try { newPfd.close(); } catch (Throwable ignored) {}
                    }
                    if (newCacheFile != null) {
                        //noinspection ResultOfMethodCallIgnored
                        newCacheFile.delete();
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
            File file = new File(uri.getPath());
            try {
                in = new FileInputStream(file);
            } catch (IOException direct) {
                // Android 11+ forbids apps from opening arbitrary file:// paths from
                // external storage. Try the MediaStore content URI for the same path.
                in = openViaMediaStore(file.getAbsolutePath());
                if (in == null) throw direct;
            }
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

    private InputStream openViaMediaStore(String path) {
        try {
            Cursor c = context.getContentResolver().query(
                    MediaStore.Files.getContentUri("external"),
                    new String[]{MediaStore.Files.FileColumns._ID},
                    MediaStore.Files.FileColumns.DATA + " = ?",
                    new String[]{path}, null);
            if (c == null) return null;
            try {
                if (!c.moveToFirst()) return null;
                long id = c.getLong(0);
                Uri contentUri = ContentUris.withAppendedId(
                        MediaStore.Files.getContentUri("external"), id);
                return context.getContentResolver().openInputStream(contentUri);
            } finally {
                c.close();
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    void onOpenFailed(Throwable e) {
        // Overridden by activity to show an error toast.
    }

    /** Must be called on the executor thread while renderer != null and generation matches. */
    private Bitmap renderPage(int index, int targetWidthPx, boolean thumbnail) {
        PdfRenderer.Page page = renderer.openPage(index);
        try {
            float pageW = page.getWidth();
            float pageH = page.getHeight();
            float scale = Math.max(0.02f, Math.min(thumbnail ? 1.0f : 4.0f, targetWidthPx / pageW));
            // Never allocate a bitmap larger than half the cache budget, otherwise
            // LruCache.put() would immediately evict it and the page would stay blank.
            float maxPixels = maxBitmapBytes / 4f;
            float pixelCapScale = (float) Math.sqrt(maxPixels / ((double) pageW * pageH));
            if (scale > pixelCapScale) scale = Math.max(0.02f, pixelCapScale);
            int w = Math.max(1, Math.round(pageW * scale));
            int h = Math.max(1, Math.round(pageH * scale));
            Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            page.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bm;
        } finally {
            page.close();
        }
    }

    void requestRender(final int index, final int targetWidthPx) {
        final int myGen;
        synchronized (this) {
            if (renderer == null || index < 0 || index >= pageCount) return;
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
                synchronized (PdfController.this) {
                    if (myGen != generation) {
                        pending.remove(index);
                        return;
                    }
                    if (cache.get(index) != null) {
                        pending.remove(index);
                        return;
                    }
                }
                try {
                    bitmap = renderPage(index, targetWidthPx, false);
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
