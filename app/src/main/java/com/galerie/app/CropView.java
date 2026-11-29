package com.galerie.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Image avec un cadre de rognage déplaçable : coins, bords, et rapport largeur/hauteur imposé en option. */
public class CropView extends View {
    public interface Listener {
        void onCropChanged();
    }

    private static final int MOVE = 1, LEFT = 2, TOP = 4, RIGHT = 8, BOTTOM = 16;

    private Bitmap bm;
    private final RectF crop = new RectF();   // en pixels de l'aperçu
    private final RectF imgOnScreen = new RectF();
    private float scale = 1f;
    private float ratio = 0f;                  // largeur / hauteur ; 0 = libre
    private float minSize = 16f;
    private int mode = 0;
    private float lastX, lastY;
    private Listener listener;

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint dimPaint = new Paint();
    private final Paint gridPaint = new Paint();
    private final Paint framePaint = new Paint();
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    public CropView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        dimPaint.setColor(0xB3000000);
        gridPaint.setColor(0x66FFFFFF);
        gridPaint.setStrokeWidth(Math.max(1f, dp * 0.7f));
        framePaint.setColor(Color.WHITE);
        framePaint.setStyle(Paint.Style.STROKE);
        framePaint.setStrokeWidth(Math.max(1f, dp * 1.2f));
        handlePaint.setColor(Color.WHITE);
        handlePaint.setStyle(Paint.Style.STROKE);
        handlePaint.setStrokeWidth(dp * 3.5f);
        handlePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setListener(Listener l) { listener = l; }

    public void setBitmap(Bitmap b) {
        bm = b;
        if (b != null) {
            crop.set(0, 0, b.getWidth(), b.getHeight());
            minSize = Math.max(16f, Math.min(b.getWidth(), b.getHeight()) / 12f);
        }
        invalidate();
        changed();
    }

    public boolean hasBitmap() { return bm != null; }

    /** Cadre en fractions (0..1) de l'image affichée. */
    public RectF normalized() {
        return new RectF(crop.left / bm.getWidth(), crop.top / bm.getHeight(),
                crop.right / bm.getWidth(), crop.bottom / bm.getHeight());
    }

    public float imageRatio() {
        return bm == null ? 1f : (float) bm.getWidth() / bm.getHeight();
    }

    /** r = largeur/hauteur voulue, 0 = libre. Le cadre garde son centre et rentre dans l'ancien cadre. */
    public void setRatio(float r) {
        ratio = r;
        if (bm != null && r > 0f) {
            float cx = crop.centerX(), cy = crop.centerY();
            float w = crop.width(), h = crop.height();
            if (w / h > r) w = h * r; else h = w / r;
            crop.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        }
        invalidate();
        changed();
    }

    public void reset() {
        if (bm == null) return;
        crop.set(0, 0, bm.getWidth(), bm.getHeight());
        if (ratio > 0f) setRatio(ratio);
        invalidate();
        changed();
    }

    private void changed() {
        if (listener != null) listener.onCropChanged();
    }

    private void layoutImage() {
        float pad = dp * 22f;
        float aw = getWidth() - 2 * pad, ah = getHeight() - 2 * pad;
        if (bm == null || aw <= 0 || ah <= 0) return;
        scale = Math.min(aw / bm.getWidth(), ah / bm.getHeight());
        float w = bm.getWidth() * scale, h = bm.getHeight() * scale;
        float ox = (getWidth() - w) / 2f, oy = (getHeight() - h) / 2f;
        imgOnScreen.set(ox, oy, ox + w, oy + h);
    }

    private RectF screenCrop() {
        return new RectF(imgOnScreen.left + crop.left * scale, imgOnScreen.top + crop.top * scale,
                imgOnScreen.left + crop.right * scale, imgOnScreen.top + crop.bottom * scale);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (bm == null) return;
        layoutImage();
        c.drawBitmap(bm, null, imgOnScreen, bmpPaint);
        RectF s = screenCrop();
        RectF d = imgOnScreen;
        c.drawRect(d.left, d.top, d.right, s.top, dimPaint);
        c.drawRect(d.left, s.bottom, d.right, d.bottom, dimPaint);
        c.drawRect(d.left, s.top, s.left, s.bottom, dimPaint);
        c.drawRect(s.right, s.top, d.right, s.bottom, dimPaint);
        // grille des tiers
        float w3 = s.width() / 3f, h3 = s.height() / 3f;
        for (int i = 1; i <= 2; i++) {
            c.drawLine(s.left + w3 * i, s.top, s.left + w3 * i, s.bottom, gridPaint);
            c.drawLine(s.left, s.top + h3 * i, s.right, s.top + h3 * i, gridPaint);
        }
        c.drawRect(s, framePaint);
        // poignées : coins en L, milieux des bords en traits
        float len = Math.min(dp * 24f, Math.min(s.width(), s.height()) / 3f);
        c.drawLine(s.left, s.top, s.left + len, s.top, handlePaint);
        c.drawLine(s.left, s.top, s.left, s.top + len, handlePaint);
        c.drawLine(s.right, s.top, s.right - len, s.top, handlePaint);
        c.drawLine(s.right, s.top, s.right, s.top + len, handlePaint);
        c.drawLine(s.left, s.bottom, s.left + len, s.bottom, handlePaint);
        c.drawLine(s.left, s.bottom, s.left, s.bottom - len, handlePaint);
        c.drawLine(s.right, s.bottom, s.right - len, s.bottom, handlePaint);
        c.drawLine(s.right, s.bottom, s.right, s.bottom - len, handlePaint);
        float mx = s.centerX(), my = s.centerY();
        float half = len / 2f;
        c.drawLine(mx - half, s.top, mx + half, s.top, handlePaint);
        c.drawLine(mx - half, s.bottom, mx + half, s.bottom, handlePaint);
        c.drawLine(s.left, my - half, s.left, my + half, handlePaint);
        c.drawLine(s.right, my - half, s.right, my + half, handlePaint);
    }

    private int hit(float x, float y) {
        RectF s = screenCrop();
        float slop = dp * 30f;
        boolean inX = x > s.left - slop && x < s.right + slop;
        boolean inY = y > s.top - slop && y < s.bottom + slop;
        float dl = Math.abs(x - s.left), dr = Math.abs(x - s.right);
        float dt = Math.abs(y - s.top), db = Math.abs(y - s.bottom);
        int m = 0;
        if (inY) {
            if (dl < slop && dl <= dr) m |= LEFT;
            else if (dr < slop) m |= RIGHT;
        }
        if (inX) {
            if (dt < slop && dt <= db) m |= TOP;
            else if (db < slop) m |= BOTTOM;
        }
        if (m == 0 && s.contains(x, y)) m = MOVE;
        return m;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bm == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mode = hit(e.getX(), e.getY());
                lastX = e.getX();
                lastY = e.getY();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mode != 0) {
                    float dx = (e.getX() - lastX) / scale, dy = (e.getY() - lastY) / scale;
                    lastX = e.getX();
                    lastY = e.getY();
                    drag(dx, dy);
                    invalidate();
                    changed();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mode = 0;
                return true;
            default:
                return true;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        if (hi < lo) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    private void drag(float dx, float dy) {
        final float W = bm.getWidth(), H = bm.getHeight();
        float l = crop.left, t = crop.top, r = crop.right, b = crop.bottom;
        if (mode == MOVE) {
            float w = r - l, h = b - t;
            l = clamp(l + dx, 0, W - w);
            t = clamp(t + dy, 0, H - h);
            crop.set(l, t, l + w, t + h);
            return;
        }
        boolean hasL = (mode & LEFT) != 0, hasR = (mode & RIGHT) != 0;
        boolean hasT = (mode & TOP) != 0, hasB = (mode & BOTTOM) != 0;
        if (hasL) l = clamp(l + dx, 0, r - minSize);
        if (hasR) r = clamp(r + dx, l + minSize, W);
        if (hasT) t = clamp(t + dy, 0, b - minSize);
        if (hasB) b = clamp(b + dy, t + minSize, H);
        if (ratio > 0f) {
            boolean horiz = hasL || hasR, vert = hasT || hasB;
            if (horiz && vert) {
                // coin : le coin opposé reste fixe
                float ax = hasL ? r : l;
                float ay = hasT ? b : t;
                float w = r - l, h = b - t;
                w = (w + h * ratio) / 2f;
                float maxW = hasL ? ax : W - ax;
                float maxH = hasT ? ay : H - ay;
                w = Math.min(w, Math.min(maxW, maxH * ratio));
                h = w / ratio;
                l = hasL ? ax - w : ax;
                r = hasL ? ax : ax + w;
                t = hasT ? ay - h : ay;
                b = hasT ? ay : ay + h;
            } else if (horiz) {
                float w = r - l;
                float cy = (t + b) / 2f;
                float maxH = 2f * Math.min(cy, H - cy);
                float h = w / ratio;
                if (h > maxH) {
                    h = maxH;
                    w = h * ratio;
                    if (hasL) l = r - w; else r = l + w;
                }
                t = cy - h / 2f;
                b = cy + h / 2f;
            } else {
                float h = b - t;
                float cx = (l + r) / 2f;
                float maxW = 2f * Math.min(cx, W - cx);
                float w = h * ratio;
                if (w > maxW) {
                    w = maxW;
                    h = w / ratio;
                    if (hasT) t = b - h; else b = t + h;
                }
                l = cx - w / 2f;
                r = cx + w / 2f;
            }
        }
        crop.set(l, t, r, b);
    }
}
