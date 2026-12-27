package org.opensource.pdfreader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * Viewer shell for Open PDF Reader (org.opensource.pdfreader).
 *
 * The "More options" menu offers the same document actions as the original PDF reader
 * built on this device: full screen, night mode, theme, page layout, go to page,
 * page thumbnails, find in document, contents/outline, bookmarks, read aloud,
 * print, share PDF, PDF to CSV, open PDF, licenses and about.
 */
public final class MainActivity extends Activity {
    private static final int REQ_OPEN = 42;
    private static final long CHROME_DELAY_MS = 3500L;

    private static final int ID_FULLSCREEN = 1;
    private static final int ID_NIGHT = 2;
    private static final int ID_THEME_SYSTEM = 3;
    private static final int ID_THEME_LIGHT = 4;
    private static final int ID_THEME_DARK = 5;
    private static final int ID_LAYOUT_CONTINUOUS = 6;
    private static final int ID_LAYOUT_SINGLE = 7;
    private static final int ID_LAYOUT_TWO = 8;
    private static final int ID_GOTO = 9;
    private static final int ID_THUMBS = 10;
    private static final int ID_FIND = 11;
    private static final int ID_CONTENTS = 12;
    private static final int ID_BOOKMARK = 13;
    private static final int ID_BOOKMARKS = 14;
    private static final int ID_READ = 15;
    private static final int ID_PRINT = 16;
    private static final int ID_SHARE = 17;
    private static final int ID_CSV = 18;
    private static final int ID_OPEN = 19;
    private static final int ID_LICENSES = 20;
    private static final int ID_ABOUT = 21;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PdfView pdfView;
    private LinearLayout toolbar;
    private TextView titleView;
    private TextView menuButton;
    private PdfController controller;
    private Uri currentUri;
    private String currentName = "Open PDF Reader";
    private boolean fullscreen = false;
    private boolean menuOpen = false;
    private boolean dialogOpen = false;
    private TextToSpeech tts;
    private boolean reading = false;

    private final Runnable hideChrome = new Runnable() {
        @Override public void run() {
            if (!fullscreen) return;
            if (menuOpen || dialogOpen) {
                handler.postDelayed(this, 1500L);
                return;
            }
            toolbar.setVisibility(View.GONE);
            hideBars();
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float d = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getResources().getColor(R.color.canvas_bg));

        toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        toolbar.setPadding((int) (12 * d), 0, (int) (4 * d), 0);

        titleView = new TextView(this);
        titleView.setTextSize(16f);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        toolbar.addView(titleView, titleParams);

        menuButton = new TextView(this);
        menuButton.setText("\u22ee");
        menuButton.setTextSize(24f);
        menuButton.setGravity(Gravity.CENTER);
        int tap = (int) (48 * d);
        menuButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showMenu(v);
            }
        });
        toolbar.addView(menuButton, new LinearLayout.LayoutParams(tap, tap));

        int toolbarHeight = (int) (48 * d);
        root.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, toolbarHeight));

        pdfView = new PdfView(this);
        root.addView(pdfView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        applyTheme();

        controller = new PdfController(this) {
            @Override public void onOpenFailed(Throwable e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                Toast.makeText(MainActivity.this, "Cannot open PDF: " + msg,
                        Toast.LENGTH_LONG).show();
            }
        };
        controller.callback = new PdfController.RenderCallback() {
            @Override public void onRendered(int pageIndex, android.graphics.Bitmap bitmap) {
                pdfView.invalidate();
            }
        };
        pdfView.setController(controller);
        pdfView.setTapListener(new PdfView.TapListener() {
            @Override public void onSingleTap() {
                if (fullscreen) revealChrome();
            }
        });

        Intent intent = getIntent();
        Uri uri = extractUri(intent);
        if (uri != null) {
            load(uri, displayName(uri));
        } else {
            openFilePicker();
        }
    }

    @Override protected void onDestroy() {
        stopReading();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
        handler.removeCallbacks(hideChrome);
        controller.close();
        super.onDestroy();
    }

    private static Uri extractUri(Intent intent) {
        if (intent == null) return null;
        Uri uri = intent.getData();
        if (uri == null) uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        return uri;
    }

    private String displayName(Uri uri) {
        if (!"file".equals(uri.getScheme())) {
            try {
                android.database.Cursor c = getContentResolver().query(uri,
                        new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null);
                if (c != null) {
                    try {
                        if (c.moveToFirst()) {
                            String name = c.getString(0);
                            if (name != null && !name.isEmpty()) return name;
                        }
                    } finally {
                        c.close();
                    }
                }
            } catch (Exception ignored) {
            }
        }
        String path = uri.getLastPathSegment();
        if (path == null) return "PDF document";
        int slash = path.lastIndexOf('/');
        if (slash >= 0) path = path.substring(slash + 1);
        return path;
    }

    /** Applies the saved theme mode (System/Light/Dark) and night mode to chrome and canvas. */
    private void applyTheme() {
        String mode = ReaderPrefs.themeMode(this);
        boolean dark = "dark".equals(mode) || ("system".equals(mode)
                && (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES);
        int bar = getResources().getColor(dark ? R.color.toolbar_bg : R.color.toolbar_bg_light);
        int text = getResources().getColor(dark ? R.color.toolbar_text : R.color.toolbar_text_light);
        toolbar.setBackgroundColor(bar);
        titleView.setTextColor(text);
        menuButton.setTextColor(text);
        getWindow().setStatusBarColor(bar);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(dark ? 0 : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
            }
        }
        pdfView.setNightMode(ReaderPrefs.nightMode(this));
    }

    private boolean isDarkUi() {
        String mode = ReaderPrefs.themeMode(this);
        return "dark".equals(mode) || ("system".equals(mode)
                && (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES);
    }

    private int dialogTextColor() {
        return isDarkUi() ? Color.rgb(235, 235, 235) : Color.rgb(30, 30, 30);
    }

    private void openFilePicker() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("application/pdf");
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(pick, REQ_OPEN);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            load(uri, displayName(uri));
        }
    }

    private void load(Uri uri, String name) {
        stopReading();
        currentUri = uri;
        currentName = name;
        titleView.setText(name);
        controller.close();
        pdfView.setController(controller);
        controller.open(uri, new Runnable() {
            @Override public void run() {
                pdfView.setController(controller);
                Toast.makeText(MainActivity.this,
                        controller.getPageCount() + " pages loaded", Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Full "More options" menu modeled on the PDF reader menu built on this device. */
    private void showMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();
        int order = 0;
        String nightLabel = ReaderPrefs.nightMode(this)
                ? getString(R.string.menu_night_off) : getString(R.string.menu_night_on);

        menu.add(0, ID_FULLSCREEN, order++, fullscreen
                ? getString(R.string.menu_exit_fullscreen) : getString(R.string.menu_fullscreen));
        menu.add(0, ID_NIGHT, order++, nightLabel);

        Menu themeSub = menu.addSubMenu(getString(R.string.menu_theme));
        String theme = ReaderPrefs.themeMode(this);
        themeSub.add(0, ID_THEME_SYSTEM, order++, "System").setCheckable(true).setChecked("system".equals(theme));
        themeSub.add(0, ID_THEME_LIGHT, order++, "Light").setCheckable(true).setChecked("light".equals(theme));
        themeSub.add(0, ID_THEME_DARK, order++, "Dark").setCheckable(true).setChecked("dark".equals(theme));

        Menu layoutSub = menu.addSubMenu(getString(R.string.menu_page_layout));
        layoutSub.add(0, ID_LAYOUT_CONTINUOUS, order++, getString(R.string.menu_continuous))
                .setCheckable(true).setChecked(pdfView.isContinuous() && !pdfView.isTwoPage());
        layoutSub.add(0, ID_LAYOUT_SINGLE, order++, getString(R.string.menu_single))
                .setCheckable(true).setChecked(!pdfView.isContinuous() && !pdfView.isTwoPage());
        layoutSub.add(0, ID_LAYOUT_TWO, order++, getString(R.string.menu_two_page))
                .setCheckable(true).setChecked(pdfView.isTwoPage());

        menu.add(0, ID_GOTO, order++, getString(R.string.menu_go_to_page));
        menu.add(0, ID_THUMBS, order++, getString(R.string.menu_thumbnails));
        menu.add(0, ID_FIND, order++, getString(R.string.menu_find));
        menu.add(0, ID_CONTENTS, order++, getString(R.string.menu_contents));
        boolean bookmarked = currentUri != null
                && ReaderPrefs.isBookmarked(this, currentUri.toString(), pdfView.getCurrentPage());
        menu.add(0, ID_BOOKMARK, order++, bookmarked
                ? getString(R.string.menu_bookmark_remove) : getString(R.string.menu_bookmark_add));
        menu.add(0, ID_BOOKMARKS, order++, getString(R.string.menu_bookmarks));
        menu.add(0, ID_READ, order++, reading
                ? getString(R.string.menu_stop_reading) : getString(R.string.menu_read_aloud));
        menu.add(0, ID_PRINT, order++, getString(R.string.menu_print));
        menu.add(0, ID_SHARE, order++, getString(R.string.menu_share));
        menu.add(0, ID_CSV, order++, getString(R.string.menu_export_csv));
        menu.add(0, ID_OPEN, order++, getString(R.string.menu_open));
        menu.add(0, ID_LICENSES, order++, getString(R.string.menu_licenses));
        menu.add(0, ID_ABOUT, order++, getString(R.string.menu_about));

        menuOpen = true;
        handler.removeCallbacks(hideChrome);
        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem item) {
                return handleMenu(item.getItemId());
            }
        });
        popup.setOnDismissListener(new PopupMenu.OnDismissListener() {
            @Override public void onDismiss(PopupMenu menu) {
                menuOpen = false;
                if (fullscreen) handler.postDelayed(hideChrome, 1200L);
            }
        });
        popup.show();
    }

    private boolean handleMenu(int id) {
        switch (id) {
            case ID_FULLSCREEN:
                setFullscreen(!fullscreen);
                return true;
            case ID_NIGHT:
                ReaderPrefs.setNightMode(this, !ReaderPrefs.nightMode(this));
                applyTheme();
                return true;
            case ID_THEME_SYSTEM:
                ReaderPrefs.setThemeMode(this, "system");
                applyTheme();
                return true;
            case ID_THEME_LIGHT:
                ReaderPrefs.setThemeMode(this, "light");
                applyTheme();
                return true;
            case ID_THEME_DARK:
                ReaderPrefs.setThemeMode(this, "dark");
                applyTheme();
                return true;
            case ID_LAYOUT_CONTINUOUS:
                pdfView.setTwoPage(false);
                pdfView.setContinuous(true);
                return true;
            case ID_LAYOUT_SINGLE:
                pdfView.setTwoPage(false);
                pdfView.setContinuous(false);
                return true;
            case ID_LAYOUT_TWO:
                pdfView.setContinuous(true);
                pdfView.setTwoPage(true);
                return true;
            case ID_GOTO:
                showGoToPage();
                return true;
            case ID_THUMBS:
                showThumbnails();
                return true;
            case ID_FIND:
                showFind();
                return true;
            case ID_CONTENTS:
                showContents();
                return true;
            case ID_BOOKMARK:
                toggleBookmark();
                return true;
            case ID_BOOKMARKS:
                showBookmarks();
                return true;
            case ID_READ:
                if (reading) stopReading();
                else readPageAloud();
                return true;
            case ID_PRINT:
                printPdf();
                return true;
            case ID_SHARE:
                sharePdf();
                return true;
            case ID_CSV:
                exportCsv();
                return true;
            case ID_OPEN:
                openFilePicker();
                return true;
            case ID_LICENSES:
                showLicenses();
                return true;
            case ID_ABOUT:
                showAbout();
                return true;
            default:
                return false;
        }
    }

    private byte[] requireDocumentBytes() {
        if (currentUri == null) {
            Toast.makeText(this, "No PDF to print", Toast.LENGTH_SHORT).show();
            return null;
        }
        byte[] bytes = controller.getDocumentBytes();
        if (bytes == null || bytes.length == 0) {
            Toast.makeText(this, "PDF is still loading", Toast.LENGTH_SHORT).show();
            return null;
        }
        return bytes;
    }

    private void printPdf() {
        byte[] bytes = requireDocumentBytes();
        if (bytes == null) return;
        try {
            String name = currentName != null ? currentName : "document.pdf";
            if (!name.toLowerCase(Locale.US).endsWith(".pdf")) name += ".pdf";
            PdfActions.print(this, name, bytes);
        } catch (Exception e) {
            Toast.makeText(this, "Print service unavailable: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void sharePdf() {
        byte[] bytes = requireDocumentBytes();
        if (bytes == null) return;
        try {
            PdfActions.share(this, currentName, bytes);
        } catch (Exception e) {
            Toast.makeText(this, "Share failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void toggleBookmark() {
        if (currentUri == null) return;
        int page = pdfView.getCurrentPage();
        boolean on = !ReaderPrefs.isBookmarked(this, currentUri.toString(), page);
        ReaderPrefs.setBookmarked(this, currentUri.toString(), page, on);
        Toast.makeText(this, on ? "Bookmarked page " + (page + 1)
                : "Removed bookmark on page " + (page + 1), Toast.LENGTH_SHORT).show();
    }

    private void showGoToPage() {
        final int count = controller.getPageCount();
        if (count <= 0) return;
        final EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("1 - " + count);
        input.setTextColor(dialogTextColor());
        showDialog(new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_go_to_page))
                .setMessage("Enter a page number between 1 and " + count)
                .setView(input)
                .setPositiveButton("Go", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        try {
                            int page = Integer.parseInt(input.getText().toString().trim()) - 1;
                            if (page >= 0 && page < count) {
                                pdfView.goToPage(page);
                            } else {
                                Toast.makeText(MainActivity.this, "Page out of range", Toast.LENGTH_SHORT).show();
                            }
                        } catch (NumberFormatException e) {
                            Toast.makeText(MainActivity.this, "Invalid page number", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("Cancel", null));
    }

    private void showThumbnails() {
        final int count = controller.getPageCount();
        if (count <= 0) return;
        Toast.makeText(this, "Rendering page thumbnails…", Toast.LENGTH_SHORT).show();
        Executors.newSingleThreadExecutor().execute(new Runnable() {
            @Override public void run() {
                final int limit = Math.min(count, 120);
                final List<Bitmap> thumbs = new ArrayList<Bitmap>();
                for (int i = 0; i < limit; i++) {
                    thumbs.add(controller.renderThumbnail(i, 180));
                }
                handler.post(new Runnable() {
                    @Override public void run() {
                        showThumbnailsDialog(thumbs, count);
                    }
                });
            }
        });
    }

    private void showThumbnailsDialog(final List<Bitmap> thumbs, final int totalPages) {
        GridView grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(8);
        grid.setVerticalSpacing(8);
        grid.setPadding(12, 12, 12, 12);
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() {
                return thumbs.size();
            }
            @Override public Object getItem(int position) {
                return thumbs.get(position);
            }
            @Override public long getItemId(int position) {
                return position;
            }
            @Override public View getView(int position, View reuse, ViewGroup parent) {
                LinearLayout cell = reuse instanceof LinearLayout ? (LinearLayout) reuse : new LinearLayout(MainActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.removeAllViews();
                ImageView img = new ImageView(MainActivity.this);
                Bitmap bm = thumbs.get(position);
                if (bm != null) img.setImageBitmap(bm);
                img.setAdjustViewBounds(true);
                img.setBackgroundColor(Color.rgb(220, 220, 220));
                cell.addView(img, new LinearLayout.LayoutParams(180, 240));
                TextView label = new TextView(MainActivity.this);
                label.setText("Page " + (position + 1));
                label.setTextColor(dialogTextColor());
                label.setGravity(Gravity.CENTER);
                cell.addView(label);
                return cell;
            }
        });
        final AlertDialog dlg = showDialog(new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_thumbnails)
                        + (totalPages > thumbs.size() ? " (first " + thumbs.size() + ")" : ""))
                .setView(grid)
                .setNegativeButton("Close", null));
        grid.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> parent, View v, int pos, long id) {
                pdfView.goToPage(pos);
                dlg.dismiss();
            }
        });
    }

    private void showFind() {
        final byte[] bytes = requireDocumentBytes();
        if (bytes == null) return;
        final EditText input = new EditText(this);
        input.setHint("Search text");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        input.setTextColor(dialogTextColor());
        showDialog(new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_find))
                .setMessage("Search across every page of this document.")
                .setView(input)
                .setPositiveButton("Find", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        final String query = input.getText().toString();
                        if (query.trim().length() < 2) {
                            Toast.makeText(MainActivity.this, "Type at least 2 characters",
                                    Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Toast.makeText(MainActivity.this, "Searching…", Toast.LENGTH_SHORT).show();
                        Executors.newSingleThreadExecutor().execute(new Runnable() {
                            @Override public void run() {
                                try {
                                    final List<PdfActions.SearchHit> hits = PdfActions.search(bytes, query, 60);
                                    handler.post(new Runnable() {
                                        @Override public void run() {
                                            showSearchResults(hits, query);
                                        }
                                    });
                                } catch (Exception e) {
                                    CrashLog.write(MainActivity.this, e);
                                    handler.post(new Runnable() {
                                        @Override public void run() {
                                            Toast.makeText(MainActivity.this,
                                                    "Search failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                                        }
                                    });
                                }
                            }
                        });
                    }
                })
                .setNegativeButton("Cancel", null));
    }

    private void showSearchResults(final List<PdfActions.SearchHit> hits, String query) {
        if (hits.isEmpty()) {
            showDialog(new AlertDialog.Builder(this)
                    .setTitle("Find in document")
                    .setMessage("No matches found for \"" + query + "\".")
                    .setPositiveButton("OK", null));
            return;
        }
        String[] labels = new String[hits.size()];
        for (int i = 0; i < hits.size(); i++) {
            labels[i] = "Page " + (hits.get(i).pageIndex + 1) + ": " + hits.get(i).snippet;
        }
        showDialog(new AlertDialog.Builder(this)
                .setTitle(hits.size() + " matches")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        pdfView.goToPage(hits.get(which).pageIndex);
                    }
                })
                .setNegativeButton("Close", null));
    }

    private void showContents() {
        final byte[] bytes = requireDocumentBytes();
        if (bytes == null) return;
        Executors.newSingleThreadExecutor().execute(new Runnable() {
            @Override public void run() {
                try {
                    final List<PdfActions.OutlineEntry> entries = PdfActions.outline(bytes);
                    handler.post(new Runnable() {
                        @Override public void run() {
                            showOutlineDialog(entries);
                        }
                    });
                } catch (Exception e) {
                    CrashLog.write(MainActivity.this, e);
                    handler.post(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(MainActivity.this, "Could not read outline",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        });
    }

    private void showOutlineDialog(final List<PdfActions.OutlineEntry> entries) {
        if (entries.isEmpty()) {
            showDialog(new AlertDialog.Builder(this)
                    .setTitle(getString(R.string.menu_contents))
                    .setMessage("This document has no table of contents.")
                    .setPositiveButton("OK", null));
            return;
        }
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            PdfActions.OutlineEntry e = entries.get(i);
            StringBuilder indent = new StringBuilder();
            for (int k = 0; k < Math.min(e.depth, 4); k++) indent.append("  ");
            labels[i] = indent + e.title + (e.pageIndex >= 0 ? "  (" + (e.pageIndex + 1) + ")" : "");
        }
        showDialog(new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_contents))
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        int page = entries.get(which).pageIndex;
                        if (page >= 0) pdfView.goToPage(page);
                    }
                })
                .setNegativeButton("Close", null));
    }

    private void showBookmarks() {
        if (currentUri == null) return;
        final Set<Integer> pages = ReaderPrefs.bookmarks(this, currentUri.toString());
        final List<Integer> sorted = new ArrayList<Integer>(pages);
        Collections.sort(sorted);
        if (sorted.isEmpty()) {
            showDialog(new AlertDialog.Builder(this)
                    .setTitle(getString(R.string.menu_bookmarks))
                    .setMessage("No bookmarks yet. Bookmark a page from the menu to find it here.")
                    .setPositiveButton("OK", null));
            return;
        }
        String[] labels = new String[sorted.size()];
        for (int i = 0; i < sorted.size(); i++) labels[i] = "Page " + (sorted.get(i) + 1);
        showDialog(new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_bookmarks))
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        pdfView.goToPage(sorted.get(which));
                    }
                })
                .setNeutralButton("Remove current", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        int cur = pdfView.getCurrentPage();
                        ReaderPrefs.setBookmarked(MainActivity.this, currentUri.toString(), cur, false);
                        Toast.makeText(MainActivity.this, "Removed bookmark on page " + (cur + 1),
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null));
    }

    private void readPageAloud() {
        final byte[] bytes = requireDocumentBytes();
        if (bytes == null) return;
        final int page = pdfView.getCurrentPage();
        Toast.makeText(this, "Read aloud (preparing…)", Toast.LENGTH_SHORT).show();
        Executors.newSingleThreadExecutor().execute(new Runnable() {
            @Override public void run() {
                try {
                    final String text = PdfActions.pageText(bytes, page + 1);
                    handler.post(new Runnable() {
                        @Override public void run() {
                            speak(text);
                        }
                    });
                } catch (Exception e) {
                    CrashLog.write(MainActivity.this, e);
                    handler.post(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(MainActivity.this, "Read aloud failed", Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        });
    }

    private void speak(String text) {
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "No text to read on this page", Toast.LENGTH_SHORT).show();
            return;
        }
        if (tts == null) {
            tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    if (status == TextToSpeech.SUCCESS) {
                        tts.setLanguage(Locale.getDefault());
                        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                            @Override public void onStart(String id) { }
                            @Override public void onDone(String id) {
                                handler.post(new Runnable() {
                                    @Override public void run() { reading = false; }
                                });
                            }
                            @Override public void onError(String id) {
                                handler.post(new Runnable() {
                                    @Override public void run() { reading = false; }
                                });
                            }
                        });
                    } else {
                        reading = false;
                        Toast.makeText(MainActivity.this, "Text-to-speech unavailable",
                                Toast.LENGTH_SHORT).show();
                    }
                }
            });
            reading = true;
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "page");
            return;
        }
        reading = true;
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "page");
    }

    private void stopReading() {
        reading = false;
        if (tts != null) {
            try {
                tts.stop();
            } catch (Exception ignored) {
            }
        }
    }

    private void exportCsv() {
        if (currentUri == null) {
            Toast.makeText(this, "Open a PDF first", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Exporting text to CSV...", Toast.LENGTH_SHORT).show();
        CsvExporter.export(this, currentUri, currentName, new CsvExporter.Callback() {
            @Override public void onDone(final String path, final int rows) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                "Saved " + rows + " rows to " + path, Toast.LENGTH_LONG).show();
                    }
                });
            }
            @Override public void onError(final Exception e) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                "CSV export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    /** Shows an AlertDialog while keeping fullscreen chrome visible until dismissed. */
    private AlertDialog showDialog(AlertDialog.Builder builder) {
        dialogOpen = true;
        handler.removeCallbacks(hideChrome);
        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                dialogOpen = false;
                if (fullscreen) handler.postDelayed(hideChrome, 1500L);
            }
        });
        dialog.show();
        return dialog;
    }

    private void setFullscreen(boolean on) {
        fullscreen = on;
        handler.removeCallbacks(hideChrome);
        if (on) {
            toolbar.setVisibility(View.GONE);
            hideBars();
        } else {
            toolbar.setVisibility(View.VISIBLE);
            showBars();
        }
    }

    private void revealChrome() {
        toolbar.setVisibility(View.VISIBLE);
        showBars();
        handler.removeCallbacks(hideChrome);
        handler.postDelayed(hideChrome, CHROME_DELAY_MS);
    }

    private void showBars() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = window.getInsetsController();
            if (c != null) c.show(WindowInsets.Type.systemBars());
        } else {
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    private void hideBars() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = window.getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private void showAbout() {
        String msg = "Open PDF Reader 1.1.1 (versionCode 6)\n\n"
                + "A clean-room, open-source PDF viewer.\n\n"
                + "Menu: full screen, night mode, theme, page layout (continuous / single / two-page), "
                + "go to page, page thumbnails, find in document, contents, bookmarks, read aloud, "
                + "print, share PDF, PDF to CSV, open PDF, licenses and about.\n\n"
                + "App code: MIT License.\n"
                + "Third-party libraries (all permissively licensed):\n"
                + "  - pdfium-android (Apache-2.0) / PDFium (BSD-3-Clause)\n"
                + "  - PDFBox-Android (Apache-2.0)\n"
                + "  - Bouncy Castle (Bouncy Castle License / MIT-style)\n\n"
                + "Tap once in full screen to reveal the app menu; double tap a page to fit its text to the display width.";
        showDialog(new AlertDialog.Builder(this)
                .setTitle("About")
                .setMessage(msg)
                .setPositiveButton("Licenses", new DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        showLicenses();
                    }
                })
                .setNegativeButton("OK", null));
    }

    private void showLicenses() {
        String text = "MIT License (app code)\n\n" + readAsset("LICENSE.txt")
                + "\n\n================ THIRD-PARTY NOTICES ================\n\n"
                + readAsset("NOTICE.txt");
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setTextColor(dialogTextColor());
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);
        showDialog(new AlertDialog.Builder(this)
                .setTitle("Licenses")
                .setView(tv)
                .setPositiveButton("OK", null));
    }

    private String readAsset(String name) {
        try {
            InputStream in = getAssets().open(name);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
                return new String(out.toByteArray(), "UTF-8");
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return "(license text unavailable)";
        }
    }
}
