package com.hamo.styrixplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.color.MaterialColors;

/**
 * The bottom tab bar, with an optional "liquid glass" look: a floating glass pill with a bright rim, and
 * a glass lens over the selected tab. The lens springs to a new tab (stretching and shimmering as it
 * goes), swells when pressed, and can be dragged across the tabs. With glass off this is a plain
 * BottomNavigationView.
 */
public class GlassNavigationView extends BottomNavigationView {

    /** A damped spring: low damping makes the lens overshoot and settle, like a drop of liquid. */
    private static final class Spring {
        float x, v, target;
        final float k, c;

        Spring(float stiffness, float dampingRatio) {
            k = stiffness;
            c = 2f * (float) Math.sqrt(stiffness) * dampingRatio;
        }

        void step(float dt) {
            v += (k * (target - x) - c * v) * dt;
            x += v * dt;
        }

        boolean settled(float eps) {
            return Math.abs(target - x) < eps && Math.abs(v) < eps * 12f;
        }
    }

    private boolean glass;
    private final Drawable origBackground;
    private final float origElevation;

    private final Spring posX = new Spring(380f, 0.55f);
    private final Spring press = new Spring(520f, 0.5f);
    private int lastSel = -1;
    private boolean dragging;
    private boolean running;
    private long lastNs;
    private float downX;
    private int hover = -1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill = new RectF();
    private final RectF lens = new RectF();
    private final RectF tmp = new RectF();
    private final Path clip = new Path();
    private boolean dark = true;
    private int base = Color.DKGRAY;

    public GlassNavigationView(Context c) {
        this(c, null);
    }

    public GlassNavigationView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        origBackground = getBackground();
        origElevation = getElevation();
        setWillNotDraw(false);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public boolean isGlass() {
        return glass;
    }

    public void setGlass(boolean on) {
        if (on == glass) return;
        glass = on;
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (on) {
            readColors();
            setBackground(null);
            setElevation(dp(8));
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) {
                    int h = v.getHeight() - v.getPaddingBottom();
                    if (h <= 0 || v.getWidth() <= 0) return;
                    o.setRoundRect(0, 0, v.getWidth(), h, h / 2f);
                    o.setAlpha(1f);
                }
            });
            setClipToOutline(false);
            setItemActiveIndicatorEnabled(false);
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ((ViewGroup.MarginLayoutParams) lp).setMargins((int) dp(16), 0, (int) dp(16), (int) dp(8));
            }
        } else {
            setBackground(origBackground);
            setElevation(origElevation);
            setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            setItemActiveIndicatorEnabled(true);
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ((ViewGroup.MarginLayoutParams) lp).setMargins(0, 0, 0, 0);
            }
            dragging = false;
        }
        lastSel = -1;
        if (lp != null) setLayoutParams(lp);
        invalidateOutline();
        invalidate();
    }

    private void readColors() {
        int surface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, Color.BLACK);
        int high = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHighest, surface);
        dark = ColorUtils.calculateLuminance(surface) < 0.5;
        base = ColorUtils.setAlphaComponent(high, dark ? 0xD2 : 0xDC);
    }

    // ---------- geometry ----------

    private boolean rtl() {
        return getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    private int count() {
        return Math.max(1, getMenu().size());
    }

    private float itemWidth() {
        return (getWidth() - getPaddingLeft() - getPaddingRight()) / (float) count();
    }

    private float centerX(int index) {
        int pos = rtl() ? count() - 1 - index : index;
        return getPaddingLeft() + itemWidth() * (pos + 0.5f);
    }

    private int indexAt(float x) {
        int pos = (int) ((x - getPaddingLeft()) / Math.max(1f, itemWidth()));
        pos = Math.max(0, Math.min(count() - 1, pos));
        return rtl() ? count() - 1 - pos : pos;
    }

    private int selectedIndex() {
        Menu m = getMenu();
        int id = getSelectedItemId();
        for (int i = 0; i < m.size(); i++) if (m.getItem(i).getItemId() == id) return i;
        return 0;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (glass && w > 0) {
            lastSel = selectedIndex();
            posX.x = posX.target = centerX(lastSel);
            posX.v = 0;
        }
        invalidateOutline();
    }

    // ---------- motion ----------

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            long now = System.nanoTime();
            float dt = lastNs == 0 ? 1f / 60f : Math.min(0.033f, (now - lastNs) / 1e9f);
            lastNs = now;
            posX.step(dt);
            press.step(dt);
            invalidate();
            if (posX.settled(0.4f) && press.settled(0.004f)) {
                posX.x = posX.target;
                posX.v = 0;
                press.x = press.target;
                press.v = 0;
                running = false;
                lastNs = 0;
            } else {
                postOnAnimation(this);
            }
        }
    };

    private void kick() {
        if (!running) {
            running = true;
            lastNs = 0;
            postOnAnimation(loop);
        }
        invalidate();
    }

    private void tick() {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(loop);
        running = false;
        lastNs = 0;
        super.onDetachedFromWindow();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (!glass) return super.dispatchTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                dragging = false;
                hover = selectedIndex();
                press.target = 1f;
                kick();
                break;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.abs(e.getX() - downX) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    dragging = true;
                    // the finger is now moving the lens: tell the tabs this is not a tap
                    MotionEvent cancel = MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
                if (dragging) {
                    float lo = centerX(rtl() ? count() - 1 : 0), hi = centerX(rtl() ? 0 : count() - 1);
                    posX.target = Math.max(lo, Math.min(hi, e.getX()));
                    int h = indexAt(e.getX());
                    if (h != hover) {
                        hover = h;
                        tick();
                    }
                    kick();
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                press.target = 0f;
                if (dragging) {
                    dragging = false;
                    if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                        int pick = indexAt(e.getX());
                        lastSel = pick;
                        posX.target = centerX(pick);
                        int id = getMenu().getItem(pick).getItemId();
                        if (id != getSelectedItemId()) setSelectedItemId(id);
                    } else {
                        posX.target = centerX(selectedIndex());
                    }
                    kick();
                    return true;
                }
                kick();
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(e);
    }

    // ---------- drawing ----------

    @Override
    protected void dispatchDraw(@NonNull Canvas c) {
        if (!glass) {
            super.dispatchDraw(c);
            return;
        }
        int sel = selectedIndex();
        if (sel != lastSel && !dragging && getWidth() > 0) {
            boolean first = lastSel < 0;
            lastSel = sel;
            posX.target = centerX(sel);
            if (first) {
                posX.x = posX.target;
                posX.v = 0;
            } else {
                tick();
                kick();
            }
        }
        drawPill(c);
        super.dispatchDraw(c);
        drawLens(c);
    }

    private void drawPill(Canvas c) {
        float w = getWidth(), h = getHeight() - getPaddingBottom();
        if (w <= 0 || h <= 0) return;
        float r = h / 2f;
        pill.set(0, 0, w, h);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(base);
        c.drawRoundRect(pill, r, r, paint);
        // sheen: lighter on top, as if light came from above
        paint.setShader(new LinearGradient(0, 0, 0, h, dark ? 0x30FFFFFF : 0xA0FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(pill, r, r, paint);
        paint.setShader(null);
        // rim: bright at the top left and bottom right, almost gone between
        float rw = dp(1.3f);
        tmp.set(pill);
        tmp.inset(rw / 2f, rw / 2f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(rw);
        paint.setShader(new LinearGradient(0, 0, w, h,
                new int[]{0xE8FFFFFF, 0x14FFFFFF, 0x14FFFFFF, 0xB8FFFFFF}, new float[]{0f, 0.32f, 0.68f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(tmp, r - rw / 2f, r - rw / 2f, paint);
        paint.setShader(null);
        if (!dark) {
            paint.setStrokeWidth(dp(0.6f));
            paint.setColor(0x18000000);
            tmp.set(pill);
            c.drawRoundRect(tmp, r, r, paint);
        }
    }

    private void drawLens(Canvas c) {
        float h = getHeight() - getPaddingBottom();
        if (getWidth() <= 0 || h <= 0) return;
        float sh = Math.min(1f, Math.abs(posX.v) / 1500f);
        float pr = Math.max(0f, Math.min(1.3f, press.x));
        float lw = (itemWidth() - dp(8)) * (1f + 0.30f * sh + 0.10f * pr);
        float lh = Math.min(h - dp(2), (h - dp(10)) * (1f - 0.06f * sh + 0.12f * pr));
        float cx = posX.x, cy = h / 2f;
        lens.set(cx - lw / 2f, cy - lh / 2f, cx + lw / 2f, cy + lh / 2f);
        float r = lh / 2f;

        // glass body
        paint.setStyle(Paint.Style.FILL);
        int top = Color.argb((int) Math.min(255, (dark ? 0x42 : 0x90) + pr * 0x30), 255, 255, 255);
        int bot = Color.argb((int) Math.min(255, (dark ? 0x10 : 0x30) + pr * 0x20), 255, 255, 255);
        paint.setShader(new LinearGradient(0, lens.top, 0, lens.bottom, top, bot, Shader.TileMode.CLAMP));
        c.drawRoundRect(lens, r, r, paint);
        paint.setShader(null);

        // colour fringes at the edge: red/blue split the way real glass bends light
        float off = dp(0.7f) * (1f + 2f * sh + pr);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x5AFF3C78);
        tmp.set(lens);
        tmp.offset(off, 0);
        c.drawRoundRect(tmp, r, r, paint);
        paint.setColor(0x5A3CC8FF);
        tmp.set(lens);
        tmp.offset(-off, 0);
        c.drawRoundRect(tmp, r, r, paint);

        // bright rim
        float rw = dp(1.4f);
        tmp.set(lens);
        tmp.inset(rw / 2f, rw / 2f);
        paint.setStrokeWidth(rw);
        paint.setShader(new LinearGradient(lens.left, lens.top, lens.right, lens.bottom,
                new int[]{0xF2FFFFFF, 0x30FFFFFF, 0x30FFFFFF, 0xD0FFFFFF}, new float[]{0f, 0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(tmp, r - rw / 2f, r - rw / 2f, paint);
        paint.setShader(null);

        // specular glints on the curve
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(2.2f));
        paint.setColor(Color.argb(150 + (int) (pr * 60), 255, 255, 255));
        tmp.set(lens);
        tmp.inset(dp(3.5f), dp(3.5f));
        float d = tmp.height();
        RectF capL = new RectF(tmp.left, tmp.top, tmp.left + d, tmp.bottom);
        c.drawArc(capL, 200f, 62f, false, paint);
        paint.setColor(0x66FFFFFF);
        RectF capR = new RectF(tmp.right - d, tmp.top, tmp.right, tmp.bottom);
        c.drawArc(capR, 20f, 52f, false, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);

        // a band of light sliding across while it moves
        if (sh > 0.04f) {
            c.save();
            clip.reset();
            clip.addRoundRect(lens, r, r, Path.Direction.CW);
            c.clipPath(clip);
            float dir = posX.v >= 0 ? 1f : -1f;
            float bx = cx - dir * lw * 0.25f * sh;
            float bw = lw * 0.35f;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(bx - bw, 0, bx + bw, 0,
                    new int[]{0x00FFFFFF, Color.argb((int) (110 * sh), 255, 255, 255), 0x00FFFFFF},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(lens, paint);
            paint.setShader(null);
            c.restore();
        }
    }
}
