package com.galerie.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Barre de sélection d'un passage : deux poignées (début, fin) et un curseur de lecture. */
public class RangeBar extends View {
    public interface Listener {
        /** startMoved = true si c'est la poignée de début qui bouge. */
        void onRange(long startMs, long endMs, boolean startMoved);
        void onSeek(long posMs);
    }

    public static final long MIN_SPAN_MS = 500;

    private long dur = 1, start = 0, end = 1, pos = 0;
    private int drag = 0; // 1 début, 2 fin, 3 lecture
    private Listener listener;
    private final float dp;
    private final float thumbW;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint headPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public RangeBar(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        thumbW = dp * 18f;
        trackPaint.setColor(0xFF2A2F3A);
        selPaint.setColor(0x445B9CFF);
        thumbPaint.setColor(Ui.ACCENT);
        gripPaint.setColor(0xFF0F1115);
        gripPaint.setStrokeWidth(dp * 2f);
        gripPaint.setStrokeCap(Paint.Cap.ROUND);
        headPaint.setColor(0xFFFFFFFF);
    }

    public void setListener(Listener l) { listener = l; }

    public void setDuration(long d) {
        dur = Math.max(1, d);
        start = 0;
        end = dur;
        pos = 0;
        invalidate();
    }

    public long getStart() { return start; }
    public long getEnd() { return end; }

    public void setRange(long s, long e) {
        start = Math.max(0, Math.min(s, dur));
        end = Math.max(start, Math.min(e, dur));
        invalidate();
    }

    public void setPosition(long p) {
        pos = Math.max(0, Math.min(p, dur));
        invalidate();
    }

    private float x(long t) {
        float w = getWidth() - 2 * thumbW;
        return thumbW + w * ((float) t / dur);
    }

    private long time(float px) {
        float w = getWidth() - 2 * thumbW;
        float f = (px - thumbW) / Math.max(1f, w);
        return Math.round(Math.max(0f, Math.min(1f, f)) * dur);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec), (int) (dp * 56));
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight();
        float top = dp * 6f, bottom = h - dp * 6f;
        r.set(thumbW, top, getWidth() - thumbW, bottom);
        c.drawRoundRect(r, dp * 4, dp * 4, trackPaint);
        float xs = x(start), xe = x(end);
        r.set(xs, top, xe, bottom);
        c.drawRect(r, selPaint);
        // bords haut et bas de la sélection
        r.set(xs, top, xe, top + dp * 3f);
        c.drawRect(r, thumbPaint);
        r.set(xs, bottom - dp * 3f, xe, bottom);
        c.drawRect(r, thumbPaint);
        // poignées
        r.set(xs - thumbW, top - dp * 4f, xs, bottom + dp * 4f);
        c.drawRoundRect(r, dp * 6, dp * 6, thumbPaint);
        r.set(xe, top - dp * 4f, xe + thumbW, bottom + dp * 4f);
        c.drawRoundRect(r, dp * 6, dp * 6, thumbPaint);
        float gy = h / 2f;
        c.drawLine(xs - thumbW / 2f, gy - dp * 8, xs - thumbW / 2f, gy + dp * 8, gripPaint);
        c.drawLine(xe + thumbW / 2f, gy - dp * 8, xe + thumbW / 2f, gy + dp * 8, gripPaint);
        // curseur de lecture
        float xp = x(pos);
        r.set(xp - dp * 1.2f, 0, xp + dp * 1.2f, h);
        c.drawRoundRect(r, dp, dp, headPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float px = e.getX();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                float cs = x(start) - thumbW / 2f, ce = x(end) + thumbW / 2f;
                float ds = Math.abs(px - cs), de = Math.abs(px - ce);
                float slop = dp * 30f;
                if (ds < slop && ds <= de) drag = 1;
                else if (de < slop) drag = 2;
                else drag = 3;
                apply(px);
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                apply(px);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drag = 0;
                return true;
            default:
                return true;
        }
    }

    private void apply(float px) {
        long t = time(px);
        if (drag == 1) {
            start = Math.max(0, Math.min(t, end - MIN_SPAN_MS));
            if (end - MIN_SPAN_MS < 0) start = 0;
            invalidate();
            if (listener != null) listener.onRange(start, end, true);
        } else if (drag == 2) {
            end = Math.min(dur, Math.max(t, start + MIN_SPAN_MS));
            invalidate();
            if (listener != null) listener.onRange(start, end, false);
        } else if (drag == 3) {
            pos = Math.max(start, Math.min(t, end));
            invalidate();
            if (listener != null) listener.onSeek(pos);
        }
    }
}
