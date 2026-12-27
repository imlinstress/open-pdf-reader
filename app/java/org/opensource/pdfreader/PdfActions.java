package org.opensource.pdfreader;

import android.content.Context;
import android.content.Intent;
import android.os.ParcelFileDescriptor;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Document actions shared by the viewer menu: print, share, text extraction, search and outline. */
final class PdfActions {
    static final class SearchHit {
        final int pageIndex;
        final String snippet;

        SearchHit(int pageIndex, String snippet) {
            this.pageIndex = pageIndex;
            this.snippet = snippet;
        }
    }

    static final class OutlineEntry {
        final String title;
        final int pageIndex;
        final int depth;

        OutlineEntry(String title, int pageIndex, int depth) {
            this.title = title;
            this.pageIndex = pageIndex;
            this.depth = depth;
        }
    }

    interface Callback<T> {
        void onResult(T value);

        void onError(Exception e);
    }

    private PdfActions() {}

    /** Hands the original PDF bytes to Android's system print service. */
    static void print(final Context ctx, final String jobName, final byte[] bytes) {
        PrintManager pm = (PrintManager) ctx.getSystemService(Context.PRINT_SERVICE);
        if (pm == null) throw new IllegalStateException("Print service unavailable");
        PrintDocumentAdapter adapter = new PrintDocumentAdapter() {
            @Override public void onLayout(PrintAttributes oldAttrs, PrintAttributes newAttrs,
                                           android.os.CancellationSignal signal,
                                           LayoutResultCallback callback, android.os.Bundle extras) {
                if (signal != null && signal.isCanceled()) {
                    callback.onLayoutCancelled();
                    return;
                }
                PrintDocumentInfo info = new PrintDocumentInfo.Builder(jobName)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                        .build();
                callback.onLayoutFinished(info, true);
            }

            @Override public void onWrite(android.print.PageRange[] ranges,
                                          ParcelFileDescriptor destination,
                                          android.os.CancellationSignal signal,
                                          WriteResultCallback callback) {
                FileOutputStream out = null;
                try {
                    out = new FileOutputStream(destination.getFileDescriptor());
                    out.write(bytes);
                    out.flush();
                    if (signal != null && signal.isCanceled()) {
                        callback.onWriteCancelled();
                    } else {
                        callback.onWriteFinished(new android.print.PageRange[]{
                                android.print.PageRange.ALL_PAGES});
                    }
                } catch (Exception e) {
                    callback.onWriteFailed(e.getMessage() != null ? e.getMessage() : "Print failed");
                } finally {
                    if (out != null) {
                        try {
                            out.close();
                        } catch (IOException ignored) {
                        }
                    }
                }
            }
        };
        pm.print(jobName, adapter, null);
    }

    /** Writes the PDF to the app cache and shares it via ACTION_SEND. */
    static void share(Context ctx, String name, byte[] bytes) throws IOException {
        String safe = "shared.pdf";
        if (name != null && name.toLowerCase(Locale.US).endsWith(".pdf")) {
            String base = name.replaceAll("[^A-Za-z0-9._-]", "_");
            if (base.length() > 80) base = base.substring(base.length() - 80);
            safe = "share_" + base;
        }
        File file = new File(ctx.getCacheDir(), safe);
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(bytes);
        } finally {
            out.close();
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/pdf");
        send.putExtra(Intent.EXTRA_STREAM, PdfFileProvider.uriFor(safe));
        send.putExtra(Intent.EXTRA_SUBJECT, name != null ? name : "PDF document");
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ctx.startActivity(Intent.createChooser(send, "Share PDF"));
    }

    /** Extracts plain text from a single 1-based page (for Read aloud). */
    static String pageText(byte[] bytes, int oneBasedPage) throws IOException {
        PDDocument doc = PDDocument.load(bytes);
        try {
            if (oneBasedPage < 1) oneBasedPage = 1;
            if (oneBasedPage > doc.getNumberOfPages()) return "";
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(oneBasedPage);
            stripper.setEndPage(oneBasedPage);
            return stripper.getText(doc).replace('\f', ' ').trim();
        } finally {
            doc.close();
        }
    }

    /** Searches every page of the document, returning up to [maxHits] matches. */
    static List<SearchHit> search(byte[] bytes, String query, int maxHits) throws IOException {
        List<SearchHit> hits = new ArrayList<SearchHit>();
        String needle = query.trim().toLowerCase(Locale.US);
        if (needle.isEmpty()) return hits;
        PDDocument doc = PDDocument.load(bytes);
        try {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String all = stripper.getText(doc);
            String[] pages = all.split("\f", -1);
            for (int p = 0; p < pages.length && hits.size() < maxHits; p++) {
                String page = pages[p];
                String lower = page.toLowerCase(Locale.US);
                int from = 0;
                while (hits.size() < maxHits) {
                    int at = lower.indexOf(needle, from);
                    if (at < 0) break;
                    int start = Math.max(0, at - 40);
                    int end = Math.min(page.length(), at + needle.length() + 60);
                    String snippet = page.substring(start, end).replaceAll("\\s+", " ").trim();
                    hits.add(new SearchHit(p, (start > 0 ? "…" : "") + snippet + (end < page.length() ? "…" : "")));
                    from = at + needle.length();
                }
            }
        } finally {
            doc.close();
        }
        return hits;
    }

    /** Reads the PDF bookmarks / table of contents (nested outline flattened with depth). */
    static List<OutlineEntry> outline(byte[] bytes) throws IOException {
        List<OutlineEntry> out = new ArrayList<OutlineEntry>();
        PDDocument doc = PDDocument.load(bytes);
        try {
            PDDocumentOutline root = doc.getDocumentCatalog().getDocumentOutline();
            if (root == null) return out;
            collect(root.getFirstChild(), doc, 0, out, 0);
        } finally {
            doc.close();
        }
        return out;
    }

    private static void collect(PDOutlineItem item, PDDocument doc, int depth,
                                List<OutlineEntry> out, int guard) {
        if (item == null || guard > 2000 || out.size() >= 300) return;
        String title = item.getTitle();
        int page = -1;
        try {
            PDPage target = item.findDestinationPage(doc);
            if (target != null) page = doc.getPages().indexOf(target);
        } catch (Exception ignored) {
        }
        out.add(new OutlineEntry(title != null && !title.isEmpty() ? title.trim() : "(untitled)", page, depth));
        collect(item.getFirstChild(), doc, depth + 1, out, guard + 1);
        collect(item.getNextSibling(), doc, depth, out, guard + 1);
    }
}
