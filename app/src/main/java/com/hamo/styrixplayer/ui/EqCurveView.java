package com.hamo.styrixplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import com.hamo.styrixplayer.playback.ParamEq;

import java.util.Locale;

/**
 * The equalizer graph: the combined response of the ten filters, with one dot per filter. Drag a dot
 * up or down to change its gain; with "Move frequency" on, left and right changes its frequency too.
 */
final class EqCurveView extends View {

    interface Listener {
        void onSelected(int band);

        void onChanged(int band);
    }

    private static final float F_MIN = 20f, F_MAX = 20000f;

    private ParamEq.Profile profile;
    private Listener listener;
    private int selected = 4;
    private boolean freeFreq;
    private int active = -1;
    private int accent = 0xFF80CBC4, grid = 0x33FFFFFF, text = 0xFFFFFFFF;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float d;
    private final float[] curve = new float[96];

    EqCurveView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
    }

    void setProfile(ParamEq.Profile pr) {
        profile = pr;
        invalidate();
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setSelected(int b) {
        selected = b;
        invalidate();
    }

    void setFreeFreq(boolean on) {
        freeFreq = on;
    }

    void setColors(int accent, int grid, int text) {
        this.accent = accent;
        this.grid = grid;
        this.text = text;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        final int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, Math.round(Math.min(220 * d, width * 0.62f)));
    }

    private float padL() {
        return 30 * d;
    }

    private float padR() {
        return 8 * d;
    }

    private float padT() {
        return 10 * d;
    }

    private float padB() {
        return 20 * d;
    }

    private float xOf(float hz) {
        final float t = (float) ((Math.log(hz) - Math.log(F_MIN)) / (Math.log(F_MAX) - Math.log(F_MIN)));
        return padL() + t * (getWidth() - padL() - padR());
    }

    private float hzOf(float x) {
        final float t = Math.max(0f, Math.min(1f, (x - padL()) / (getWidth() - padL() - padR())));
        return (float) Math.exp(Math.log(F_MIN) + t * (Math.log(F_MAX) - Math.log(F_MIN)));
    }

    private float yOf(float db) {
        final float t = (ParamEq.MAX_DB - db) / (2 * ParamEq.MAX_DB);
        return padT() + t * (getHeight() - padT() - padB());
    }

    private float dbOf(float y) {
        final float t = (y - padT()) / (getHeight() - padT() - padB());
        return Math.max(-ParamEq.MAX_DB, Math.min(ParamEq.MAX_DB, ParamEq.MAX_DB - t * 2 * ParamEq.MAX_DB));
    }

    @Override
    protected void onDraw(Canvas cv) {
        if (profile == null) return;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f * d);
        p.setColor(grid);
        p.setTextSize(10 * d);
        for (int db = -12; db <= 12; db += 6) {
            final float y = yOf(db);
            cv.drawLine(padL(), y, getWidth() - padR(), y, p);
        }
        final float[] marks = {100, 1000, 10000};
        for (float m : marks) cv.drawLine(xOf(m), padT(), xOf(m), getHeight() - padB(), p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(text);
        p.setAlpha(150);
        p.setTextAlign(Paint.Align.RIGHT);
        for (int db = -12; db <= 12; db += 12) {
            cv.drawText(String.format(Locale.US, "%+d", db), padL() - 4 * d, yOf(db) + 3.5f * d, p);
        }
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText("100", xOf(100), getHeight() - 5 * d, p);
        cv.drawText("1k", xOf(1000), getHeight() - 5 * d, p);
        cv.drawText("10k", xOf(10000), getHeight() - 5 * d, p);
        p.setAlpha(255);

        // combined response, filled down to 0 dB
        path.reset();
        final float zero = yOf(0);
        for (int i = 0; i < curve.length; i++) {
            final float t = i / (float) (curve.length - 1);
            final float hz = (float) Math.exp(Math.log(F_MIN) + t * (Math.log(F_MAX) - Math.log(F_MIN)));
            final float db = Math.max(-ParamEq.MAX_DB, Math.min(ParamEq.MAX_DB,
                    ParamEq.responseDb(profile, hz) + 0f));
            curve[i] = db;
            final float x = xOf(hz), y = yOf(db);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        final Path fill = new Path(path);
        fill.lineTo(xOf(F_MAX), zero);
        fill.lineTo(xOf(F_MIN), zero);
        fill.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(accent);
        p.setAlpha(46);
        cv.drawPath(fill, p);
        p.setAlpha(255);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f * d);
        p.setStrokeJoin(Paint.Join.ROUND);
        cv.drawPath(path, p);

        // dots
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < ParamEq.N; i++) {
            final float x = xOf(profile.hz[i]), y = yOf(profile.db[i]);
            p.setColor(i == selected ? accent : text);
            p.setAlpha(i == selected ? 255 : 170);
            cv.drawCircle(x, y, (i == selected ? 7.5f : 5f) * d, p);
        }
        p.setAlpha(255);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (profile == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int best = -1;
                float bd = 36 * d;
                for (int i = 0; i < ParamEq.N; i++) {
                    final float dx = xOf(profile.hz[i]) - e.getX();
                    final float dy = yOf(profile.db[i]) - e.getY();
                    final float dist = (float) Math.hypot(dx, dy);
                    if (dist < bd) {
                        bd = dist;
                        best = i;
                    }
                }
                if (best < 0) {
                    // nearest band by frequency, so a tap anywhere still picks one
                    float bx = Float.MAX_VALUE;
                    for (int i = 0; i < ParamEq.N; i++) {
                        final float dx = Math.abs(xOf(profile.hz[i]) - e.getX());
                        if (dx < bx) {
                            bx = dx;
                            best = i;
                        }
                    }
                }
                active = best;
                selected = best;
                getParent().requestDisallowInterceptTouchEvent(true);
                if (listener != null) listener.onSelected(best);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (active >= 0) {
                    profile.db[active] = Math.round(dbOf(e.getY()) * 2f) / 2f;
                    if (freeFreq) {
                        final float lo = active > 0 ? profile.hz[active - 1] * 1.05f : F_MIN;
                        final float hi = active < ParamEq.N - 1 ? profile.hz[active + 1] / 1.05f : F_MAX;
                        profile.hz[active] = Math.max(lo, Math.min(hi, hzOf(e.getX())));
                    }
                    if (listener != null) listener.onChanged(active);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                active = -1;
                return true;
            default:
                return true;
        }
    }
}
