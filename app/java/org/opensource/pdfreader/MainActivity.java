package org.opensource.pdfreader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public final class MainActivity extends Activity {
    private static final int REQ_OPEN = 42;
    private static final long CHROME_DELAY_MS = 3500L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PdfView pdfView;
    private LinearLayout toolbar;
    private TextView titleView;
    private PdfController controller;
    private Uri currentUri;
    private String currentName = "Open PDF Reader";
    private boolean fullscreen = false;
    private boolean menuOpen = false;
    private boolean dialogOpen = false;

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

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getResources().getColor(R.color.canvas_bg));

        pdfView = new PdfView(this);
        root.addView(pdfView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        toolbar = new LinearLayout(this);
        toolbar.setBackgroundColor(getResources().getColor(R.color.toolbar_bg));
        toolbar.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        toolbar.setPadding((int) (12 * d), 0, (int) (4 * d), 0);

        titleView = new TextView(this);
        titleView.setTextColor(getResources().getColor(R.color.toolbar_text));
        titleView.setTextSize(16f);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        toolbar.addView(titleView, titleParams);

        TextView menuButton = new TextView(this);
        menuButton.setText("\u22ee");
        menuButton.setTextColor(getResources().getColor(R.color.toolbar_text));
        menuButton.setTextSize(24f);
        menuButton.setGravity(Gravity.CENTER);
        int tap = (int) (48 * d);
        menuButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showMenu(v);
            }
        });
        toolbar.addView(menuButton, new LinearLayout.LayoutParams(tap, tap));

        root.addView(toolbar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (48 * d), Gravity.TOP));
        setContentView(root);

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

    private void showMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();
        menu.add(0, 1, 0, fullscreen ? getString(R.string.menu_exit_fullscreen)
                : getString(R.string.menu_fullscreen));
        menu.add(0, 2, 1, pdfView.isContinuous()
                ? getString(R.string.menu_single) : getString(R.string.menu_continuous));
        menu.add(0, 3, 2, getString(R.string.menu_export_csv));
        menu.add(0, 4, 3, getString(R.string.menu_open));
        menu.add(0, 5, 4, getString(R.string.menu_licenses));
        menu.add(0, 6, 5, getString(R.string.menu_about));
        menuOpen = true;
        handler.removeCallbacks(hideChrome);
        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(android.view.MenuItem item) {
                switch (item.getItemId()) {
                    case 1:
                        setFullscreen(!fullscreen);
                        return true;
                    case 2:
                        pdfView.setContinuous(!pdfView.isContinuous());
                        return true;
                    case 3:
                        exportCsv();
                        return true;
                    case 4:
                        openFilePicker();
                        return true;
                    case 5:
                        showLicenses();
                        return true;
                    case 6:
                        showAbout();
                        return true;
                    default:
                        return false;
                }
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

    private void showAbout() {
        dialogOpen = true;
        handler.removeCallbacks(hideChrome);
        String msg = "Open PDF Reader 1.0.3 (versionCode 4)\n\n"
                + "A clean-room, open-source PDF viewer.\n\n"
                + "App code: MIT License.\n"
                + "Third-party libraries (all permissively licensed):\n"
                + "  - pdfium-android (Apache-2.0) / PDFium (BSD-3-Clause)\n"
                + "  - PDFBox-Android (Apache-2.0)\n"
                + "  - Bouncy Castle (Bouncy Castle License / MIT-style)\n\n"
                + "Tap once in full screen to reveal the app menu; double tap a page to fit its text to the display width.";
        new AlertDialog.Builder(this)
                .setTitle("About")
                .setMessage(msg)
                .setPositiveButton("Licenses", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        showLicenses();
                    }
                })
                .setNegativeButton("OK", null)
                .show()
                .setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(android.content.DialogInterface dialog) {
                        dialogOpen = false;
                        if (fullscreen) handler.postDelayed(hideChrome, 1500L);
                    }
                });
    }

    private void showLicenses() {
        dialogOpen = true;
        handler.removeCallbacks(hideChrome);
        String text = "MIT License (app code)\n\n" + readAsset("LICENSE.txt")
                + "\n\n================ THIRD-PARTY NOTICES ================\n\n"
                + readAsset("NOTICE.txt");
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setTextColor(Color.rgb(30, 30, 30));
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle("Licenses")
                .setView(tv)
                .setPositiveButton("OK", null)
                .show()
                .setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(android.content.DialogInterface dialog) {
                        dialogOpen = false;
                        if (fullscreen) handler.postDelayed(hideChrome, 1500L);
                    }
                });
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
