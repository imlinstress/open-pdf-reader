package org.opensource.pdfreader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;

import java.lang.ref.WeakReference;

/**
 * Custom PDF canvas: continuous or single-page layout, pan, pinch zoom, fling,
 * double-tap to fit text width to the display (removing white page margins),
 * and single-tap callback for fullscreen chrome.
 */
final class PdfView extends View {
    interface TapListener {
        void onSingleTap();
    }

    private static final float MIN_ZOOM = 0.8f;
    private static final float MAX_ZOOM = 6.0f;
    private static final float GAP_DP = 10f;

    private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pagePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint statusBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ColorMatrixColorFilter nightFilter;
    private final RectF dstRect = new RectF();
    private final RectF statusRect = new RectF();
    private final OverScroller scroller;
    private final GestureDetector gestureDetector;
    private final ScaleGestureDetector scaleDetector;

    private PdfController controller;
    private TapListener tapListener;
    private boolean continuous = true;
    private boolean twoPage = false;
    private boolean nightMode = false;
    private float zoom = 1.0f;
    private float zoomBeforeFitWidth = 2.5f;
    private boolean fitWidthActive = false;
    private float fitC0 = 0f;

    private float viewportWidth;
    private float viewportHeight;
    private float contentWidth;
    private float contentHeight;
    private float maxScrollX;
    private float maxScrollY;
    private float scrollX;
    private float scrollY;
    private float gapPx;

    private int rowCount;
    private int[] rowTops = new int[0];
    private int[] rowHeights = new int[0];
    private int[] rowFirstPage = new int[0];
    private int[] rowPageCount = new int[0];
    private float[] pageTops = new float[0];
    private float[] pageLefts = new float[0];
    private float[] pageWidths = new float[0];
    private float[] pageHeights = new float[0];
    private int lastReportedPage = -1;

    private WeakReference<Bitmap> inkBitmapRef;
    private float inkC0 = 0f;
    private float inkC1 = 1f;

    PdfView(Context context) {
        super(context);
        backgroundPaint.setColor(context.getResources().getColor(R.color.canvas_bg));
        pagePaint.setColor(context.getResources().getColor(R.color.page_bg));
        statusPaint.setColor(Color.WHITE);
        statusPaint.setTextSize(14f * context.getResources().getDisplayMetrics().density);
        statusBgPaint.setColor(Color.argb(170, 0, 0, 0));
        ColorMatrix invert = new ColorMatrix(new float[]{
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
        });
        nightFilter = new ColorMatrixColorFilter(invert);
        gapPx = GAP_DP * context.getResources().getDisplayMetrics().density;
        scroller = new OverScroller(context);
        gestureDetector = new GestureDetector(context, new Gestures());
        gestureDetector.setIsLongpressEnabled(false);
        scaleDetector = new ScaleGestureDetector(context, new Scales());
    }

    public PdfView(Context context, AttributeSet attrs) {
        this(context);
    }

    void setController(PdfController controller) {
        this.controller = controller;
        zoom = 1.0f;
        fitWidthActive = false;
        scrollX = 0f;
        scrollY = 0f;
        lastReportedPage = -1;
        rebuildLayout();
        requestVisibleRenders();
        invalidate();
    }

    void setTapListener(TapListener listener) {
        this.tapListener = listener;
    }

    void setContinuous(boolean continuous) {
        if (this.continuous == continuous) return;
        this.continuous = continuous;
        fitWidthActive = false;
        scrollY = 0f;
        rebuildLayout();
        requestVisibleRenders();
        invalidate();
    }

    boolean isContinuous() {
        return continuous;
    }

    void setTwoPage(boolean on) {
        if (twoPage == on) return;
        twoPage = on;
        fitWidthActive = false;
        scrollY = 0f;
        rebuildLayout();
        requestVisibleRenders();
        invalidate();
    }

    boolean isTwoPage() {
        return twoPage;
    }

    void setNightMode(boolean on) {
        if (nightMode == on) return;
        nightMode = on;
        backgroundPaint.setColor(on ? Color.rgb(20, 20, 22)
                : getResources().getColor(R.color.canvas_bg));
        pagePaint.setColor(on ? Color.BLACK : getResources().getColor(R.color.page_bg));
        bitmapPaint.setColorFilter(on ? nightFilter : null);
        invalidate();
    }

    boolean isNightMode() {
        return nightMode;
    }

    float getZoom() {
        return zoom;
    }

    int getCurrentPage() {
        return currentPageIndex();
    }

    void goToPage(int index) {
        if (controller == null || index < 0 || index >= controller.getPageCount()) return;
        float targetY = 0f;
        if (continuous) {
            targetY = pageTops[index];
        } else {
            int row = index / (twoPage ? 2 : 1);
            if (row >= 0 && row < rowCount) targetY = rowTops[row];
        }
        scrollY = Math.max(0f, Math.min(maxScrollY, targetY));
        scrollX = 0f;
        scroller.forceFinished(true);
        requestVisibleRenders();
        postInvalidateOnAnimation();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildLayout();
        requestVisibleRenders();
    }

    private void rebuildLayout() {
        viewportWidth = getWidth() - getPaddingLeft() - getPaddingRight();
        viewportHeight = getHeight() - getPaddingTop() - getPaddingBottom();
        if (viewportWidth <= 0 || viewportHeight <= 0 || controller == null || controller.getPageCount() == 0) {
            rowCount = 0;
            return;
        }
        int count = controller.getPageCount();
        contentWidth = viewportWidth * zoom;
        pageTops = new float[count];
        pageLefts = new float[count];
        pageWidths = new float[count];
        pageHeights = new float[count];
        int pagesPerRow = twoPage ? 2 : 1;
        rowCount = (continuous && !twoPage) ? 1 : (count + pagesPerRow - 1) / pagesPerRow;
        rowTops = new int[rowCount];
        rowHeights = new int[rowCount];
        rowFirstPage = new int[rowCount];
        rowPageCount = new int[rowCount];

        if (continuous && !twoPage) {
            rowFirstPage[0] = 0;
            rowPageCount[0] = count;
            float y = 0f;
            for (int i = 0; i < count; i++) {
                float h = contentWidth * controller.getPageHeight(i) / (float) controller.getPageWidth(i);
                pageLefts[i] = 0f;
                pageWidths[i] = contentWidth;
                pageHeights[i] = h;
                pageTops[i] = y;
                y += h + gapPx;
            }
            contentHeight = Math.max(viewportHeight, y - gapPx);
            rowHeights[0] = Math.round(contentHeight);
        } else {
            float y = 0f;
            for (int r = 0; r < rowCount; r++) {
                int start = r * pagesPerRow;
                int n = Math.min(pagesPerRow, count - start);
                rowFirstPage[r] = start;
                rowPageCount[r] = n;
                float slotW = n == 1 ? contentWidth : Math.max(1f, (contentWidth - gapPx) * 0.5f);
                float rowContentH = 0f;
                for (int k = 0; k < n; k++) {
                    int i = start + k;
                    float h = slotW * controller.getPageHeight(i) / (float) controller.getPageWidth(i);
                    pageLefts[i] = k * (slotW + gapPx);
                    pageWidths[i] = slotW;
                    pageHeights[i] = h;
                    if (h > rowContentH) rowContentH = h;
                }
                float rowH = continuous ? (rowContentH + gapPx)
                        : Math.max(viewportHeight, rowContentH + gapPx);
                rowTops[r] = Math.round(y);
                rowHeights[r] = Math.round(rowH);
                for (int k = 0; k < n; k++) {
                    int i = start + k;
                    pageTops[i] = y + (rowH - gapPx - pageHeights[i]) * 0.5f;
                }
                y += rowH;
            }
            contentHeight = Math.max(viewportHeight, continuous ? y - gapPx : y);
        }
        maxScrollX = Math.max(0f, contentWidth - viewportWidth);
        maxScrollY = Math.max(0f, contentHeight - viewportHeight);
        scrollX = Math.max(0f, Math.min(maxScrollX, scrollX));
        scrollY = Math.max(0f, Math.min(maxScrollY, scrollY));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawRect(0f, 0f, getWidth(), getHeight(), backgroundPaint);
        if (rowCount == 0) return;

        int firstRow = findFirstRow(scrollY);
        int lastRow = Math.min(rowCount - 1, findFirstRow(scrollY + viewportHeight));
        for (int row = firstRow; row <= lastRow; row++) {
            int top = rowTops[row];
            int height = rowHeights[row];
            if (top + height < scrollY || top > scrollY + viewportHeight) continue;
            int start = rowFirstPage[row];
            int count = rowPageCount[row];
            for (int offset = 0; offset < count; offset++) {
                int index = start + offset;
                if (index >= pageWidths.length) break;
                float left = getPaddingLeft() + pageLefts[index] - scrollX;
                float topPx = getPaddingTop() + pageTops[index] - scrollY;
                dstRect.set(left, topPx, left + pageWidths[index], topPx + pageHeights[index]);
                canvas.drawRect(dstRect, pagePaint);
                Bitmap bitmap = controller != null ? controller.getCached(index) : null;
                if (bitmap != null && !bitmap.isRecycled()) {
                    canvas.drawBitmap(bitmap, null, dstRect, bitmapPaint);
                } else if (controller != null) {
                    // Visible page with no cached bitmap: request (or retry) its render.
                    controller.requestRender(index, renderTarget(index));
                }
            }
        }

        int page = currentPageIndex();
        if (page >= 0) {
            String label = (page + 1) + " / " + controller.getPageCount()
                    + "   " + Math.round(zoom * 100) + "%";
            float pad = 12f * getResources().getDisplayMetrics().density;
            float textW = statusPaint.measureText(label);
            float baseline = getHeight() - pad;
            statusRect.set(pad - 8f, baseline - 22f, pad + textW + 8f, baseline + 6f);
            canvas.drawRect(statusRect, statusBgPaint);
            canvas.drawText(label, pad, baseline, statusPaint);
        }
    }

    private int findFirstRow(float y) {
        int lo = 0;
        int hi = rowCount - 1;
        int result = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (rowTops[mid] + rowHeights[mid] < y) {
                lo = mid + 1;
            } else {
                result = mid;
                hi = mid - 1;
            }
        }
        return result;
    }

    private int currentPageIndex() {
        if (rowCount == 0) return -1;
        int row = findFirstRow(scrollY + viewportHeight * 0.4f);
        int start = rowFirstPage[row];
        int count = rowPageCount[row];
        float centerX = scrollX + viewportWidth * 0.5f;
        int best = start;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            int idx = start + i;
            float cx = pageLefts[idx] + pageWidths[idx] * 0.5f;
            float d = Math.abs(cx - centerX);
            if (d < bestDist) {
                bestDist = d;
                best = idx;
            }
        }
        return best;
    }

    private void setZoomAround(float newZoom, float focusX, float focusY) {
        float z = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, newZoom));
        float fx = Math.max(0f, focusX - getPaddingLeft());
        float fy = Math.max(0f, focusY - getPaddingTop());
        float contentX = scrollX + fx;
        float contentY = scrollY + fy;
        float ratio = z / zoom;
        zoom = z;
        rebuildLayout();
        scrollX = Math.max(0f, Math.min(maxScrollX, contentX * ratio - fx));
        scrollY = Math.max(0f, Math.min(maxScrollY, contentY * ratio - fy));
        requestVisibleRenders();
        postInvalidateOnAnimation();
    }

    private int renderTarget(int index) {
        return Math.max(320, Math.min(3072, Math.round(1.25f * pageWidths[index])));
    }

    private void requestVisibleRenders() {
        if (controller == null || rowCount == 0) return;
        int firstRow = findFirstRow(scrollY);
        int lastRow = Math.min(rowCount - 1, findFirstRow(scrollY + viewportHeight));
        for (int row = firstRow; row <= lastRow; row++) {
            int start = rowFirstPage[row];
            int count = rowPageCount[row];
            for (int i = 0; i < count; i++) {
                int index = start + i;
                if (index >= pageWidths.length) break;
                if (continuous) {
                    float top = pageTops[index];
                    float bottom = top + pageHeights[index];
                    if (bottom < scrollY - gapPx || top > scrollY + viewportHeight + gapPx) continue;
                }
                controller.requestRender(index, renderTarget(index));
            }
        }
        int page = currentPageIndex();
        if (page >= 0 && page != lastReportedPage) {
            lastReportedPage = page;
        }
    }

    /** Double tap: fit the page's text width to the display width, removing white side margins. */
    private void fitWidth(float focusX, float focusY) {
        if (fitWidthActive) {
            fitWidthActive = false;
            setZoomAround(zoomBeforeFitWidth, focusX, focusY);
            return;
        }
        int index = currentPageIndex();
        Bitmap bitmap = controller != null ? controller.getCached(index) : null;
        float[] bounds = bitmap != null ? inkBounds(bitmap) : new float[]{0f, 1f};
        float span = bounds[1] - bounds[0];
        float target = span > 0.01f ? 1.0f / span : 1.0f;
        if (target > 3.0f) target = 3.0f;
        zoomBeforeFitWidth = zoom;
        if (target <= 1.02f) {
            fitWidthActive = false;
            setZoomAround(zoom > 1.05f ? 1.0f : 2.5f, focusX, focusY);
            return;
        }
        float center = (bounds[0] + bounds[1]) * 0.5f;
        float half = 0.5f / target;
        float c0 = center - half;
        if (c0 < 0f) c0 = 0f;
        if (c0 > 1f - 2f * half) c0 = 1f - 2f * half;
        fitC0 = c0;
        fitWidthActive = true;
        setZoomAround(target, focusX, focusY);
        float sx = Math.max(0f, Math.min(maxScrollX, c0 * contentWidth));
        if (sx != scrollX) {
            scrollX = sx;
            postInvalidateOnAnimation();
        }
    }

    /** Finds horizontal ink bounds (normalized 0..1) of a rendered page bitmap. */
    private float[] inkBounds(Bitmap bm) {
        if (inkBitmapRef != null && inkBitmapRef.get() == bm) {
            return new float[]{inkC0, inkC1};
        }
        int w = bm.getWidth();
        int h = bm.getHeight();
        if (w < 16 || h < 16) return new float[]{0f, 1f};
        int stepX = Math.max(1, w / 240);
        int stepY = Math.max(1, h / 180);
        int cols = (w + stepX - 1) / stepX;
        int[] hits = new int[cols];
        for (int y = 0; y < h; y += stepY) {
            int c = 0;
            for (int x = 0; x < w; x += stepX, c++) {
                int px = bm.getPixel(x, y);
                if (((px >>> 24) & 0xff) < 100) continue;
                int r = (px >> 16) & 0xff;
                int g = (px >> 8) & 0xff;
                int b = px & 0xff;
                if (r < 232 || g < 232 || b < 232) hits[c]++;
            }
        }
        int threshold = 2;
        int first = -1;
        int last = -1;
        for (int attempt = 0; attempt < 2 && first < 0; attempt++) {
            for (int c = 0; c < cols; c++) {
                if (hits[c] >= threshold) {
                    if (first < 0) first = c;
                    last = c;
                }
            }
            threshold = 1;
        }
        if (first < 0) return new float[]{0f, 1f};
        float c0 = Math.max(0f, (first * stepX) / (float) w - 0.004f);
        float c1 = Math.min(1f, ((last + 1) * stepX) / (float) w + 0.004f);
        if (c1 - c0 < 0.25f) return new float[]{0f, 1f};
        inkBitmapRef = new WeakReference<Bitmap>(bm);
        inkC0 = c0;
        inkC1 = c1;
        return new float[]{c0, c1};
    }

    private void snapToNearestRow() {
        if (continuous || rowCount == 0) return;
        int row = findFirstRow(scrollY + viewportHeight * 0.4f);
        int target = Math.max(0, Math.min((int) maxScrollY, rowTops[row]));
        scroller.startScroll(0, Math.round(scrollY), 0, target - Math.round(scrollY), 250);
        postInvalidateOnAnimation();
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = Math.max(0f, Math.min(maxScrollX, scroller.getCurrX()));
            scrollY = Math.max(0f, Math.min(maxScrollY, scroller.getCurrY()));
            requestVisibleRenders();
            postInvalidateOnAnimation();
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        boolean handled = scaleDetector.onTouchEvent(event);
        handled |= gestureDetector.onTouchEvent(event);
        if (event.getAction() == MotionEvent.ACTION_UP && !scroller.isFinished()) {
            postInvalidateOnAnimation();
        }
        return handled || super.onTouchEvent(event);
    }

    private final class Gestures extends GestureDetector.SimpleOnGestureListener {
        @Override public boolean onDown(MotionEvent e) {
            scroller.forceFinished(true);
            return true;
        }

        @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
            if (scaleDetector.isInProgress()) return false;
            scrollX = Math.max(0f, Math.min(maxScrollX, scrollX + dx));
            scrollY = Math.max(0f, Math.min(maxScrollY, scrollY + dy));
            requestVisibleRenders();
            postInvalidateOnAnimation();
            return true;
        }

        @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
            if (scaleDetector.isInProgress()) return false;
            scroller.fling(Math.round(scrollX), Math.round(scrollY),
                    -Math.round(vx), -Math.round(vy),
                    0, Math.round(maxScrollX), 0, Math.round(maxScrollY));
            postInvalidateOnAnimation();
            return true;
        }

        @Override public boolean onSingleTapUp(MotionEvent e) {
            if (tapListener != null) tapListener.onSingleTap();
            performClick();
            return true;
        }

        @Override public boolean onDoubleTap(MotionEvent e) {
            fitWidth(e.getX(), e.getY());
            return true;
        }
    }

    private final class Scales implements ScaleGestureDetector.OnScaleGestureListener {
        @Override public boolean onScale(ScaleGestureDetector detector) {
            fitWidthActive = false;
            setZoomAround(zoom * detector.getScaleFactor(),
                    detector.getFocusX(), detector.getFocusY());
            return true;
        }

        @Override public boolean onScaleBegin(ScaleGestureDetector detector) {
            return true;
        }

        @Override public void onScaleEnd(ScaleGestureDetector detector) {
            snapToNearestRow();
        }
    }
}
