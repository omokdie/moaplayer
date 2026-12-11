package com.moa.player;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.animation.AnimationUtils;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.AbsListView;
import android.widget.FrameLayout;

/**
 * Pull the list down from its top to refresh it (what SwipeRefreshLayout does, with the framework
 * only): a round spinner comes down from under the toolbar with the finger, its arc grows, and
 * letting go once the arc is full starts the refresh. The spinner keeps turning until
 * {@link #setRefreshing(boolean) setRefreshing(false)}.
 */
public class PullRefreshLayout extends FrameLayout {
    public interface OnRefreshListener {
        void onRefresh();
    }

    /** Finger travel to spinner travel. */
    private static final float DRAG_RATE = 0.5f;
    /** A refresh that ends at once still shows the spinner this long, so the pull visibly did something. */
    private static final long MIN_SPIN_MS = 500;

    private final int touchSlop;
    /** When a list item's long press fires (the list waits for a tap first). */
    private final int longPress = ViewConfiguration.getTapTimeout() + ViewConfiguration.getLongPressTimeout();
    private final float trigger;    // spinner travel that starts a refresh, also where it spins
    private final float maxExtra;   // further travel past that, against growing resistance
    private final int size;         // spinner diameter
    private final Spinner spinner;

    private View target;
    private OnRefreshListener listener;
    private boolean refreshing;
    private long refreshSince;

    private int activePointer = -1;
    private float downY, startY;    // startY: where the pull begins (downY + slop)
    private long downTime;
    private boolean dragging;
    /** This touch cannot become a pull: the list was not at its top, or an item was long-pressed. */
    private boolean blocked;
    private float drag;             // spinner travel asked for by the finger (before resistance)
    private ValueAnimator anim;
    /** The spinner is shrinking away after a refresh: no new pull until it is gone. */
    private boolean hiding;

    public PullRefreshLayout(Context c) {
        this(c, null);
    }

    public PullRefreshLayout(Context c, AttributeSet a) {
        super(c, a);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        float d = getResources().getDisplayMetrics().density;
        trigger = 72 * d;
        maxExtra = 48 * d;
        size = Math.round(40 * d);
        spinner = new Spinner(c);
        spinner.setVisibility(INVISIBLE);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        attachSpinner();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attachSpinner();
    }

    /** Added after the children from the layout file, so it is drawn over the list. */
    private void attachSpinner() {
        if (spinner.getParent() != null) return;
        addView(spinner, new LayoutParams(size, size, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        spinner.setTranslationY(-size);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAnim();
        removeCallbacks(hideRunnable);
        spinner.animate().cancel();
        hiding = false;
        super.onDetachedFromWindow();
    }

    /** The scrolling list: a pull only starts while it shows its first row. */
    public void setTarget(View v) {
        target = v;
    }

    public void setOnRefreshListener(OnRefreshListener l) {
        listener = l;
    }

    public boolean isRefreshing() {
        return refreshing;
    }

    /**
     * true: shows the turning spinner (e.g. for a refresh started from a menu; the listener is not
     * called). false: the refresh is over, the spinner goes away.
     */
    public void setRefreshing(boolean on) {
        if (on) {
            if (refreshing) return;
            endDrag();
            startRefreshing(false);
            return;
        }
        if (!refreshing) return;
        removeCallbacks(hideRunnable);
        long shown = SystemClock.uptimeMillis() - refreshSince;
        if (shown < MIN_SPIN_MS) postDelayed(hideRunnable, MIN_SPIN_MS - shown);
        else hideRunnable.run();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (!enabled && dragging) {
            endDrag();
            if (!refreshing) animateTo(0, 180, null);
        }
    }

    // ------------------------------------------------------------------ touch

    private boolean canStart() {
        return isEnabled() && !refreshing && target != null && listener != null;
    }

    private boolean listCanScrollUp() {
        // a grid's first row may be scrolled a little under its top padding: that counts too
        if (target instanceof AbsListView) return ((AbsListView) target).canScrollList(-1);
        return target != null && target.canScrollVertically(-1);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            begin(ev);
            return false;
        }
        if (!canStart()) return false;
        switch (action) {
            case MotionEvent.ACTION_MOVE: {
                int i = ev.findPointerIndex(activePointer);
                if (i < 0) return false;
                maybeStartDrag(ev.getY(i), ev.getEventTime());
                break;
            }
            case MotionEvent.ACTION_POINTER_UP:
                pointerUp(ev);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                activePointer = -1;
                break;
            default:
                break;
        }
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            // nothing under the finger took the touch (e.g. an empty list): follow it from here
            begin(ev);
            return canStart();
        }
        if (!canStart() && !dragging) return false;
        switch (action) {
            case MotionEvent.ACTION_MOVE: {
                int i = ev.findPointerIndex(activePointer);
                if (i < 0) return false;
                float y = ev.getY(i);
                if (!dragging) maybeStartDrag(y, ev.getEventTime());
                if (dragging) pullTo((y - startY) * DRAG_RATE);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (dragging) {
                    // the new finger takes over where the spinner is now: no jump
                    int i = ev.getActionIndex();
                    activePointer = ev.getPointerId(i);
                    startY = ev.getY(i) - drag / DRAG_RATE;
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP:
                pointerUp(ev);
                return true;
            case MotionEvent.ACTION_UP: {
                boolean was = dragging;
                endDrag();
                if (was) release();
                return false;
            }
            case MotionEvent.ACTION_CANCEL: {
                boolean was = dragging;
                endDrag();
                if (was && !refreshing) animateTo(0, 180, null);
                return false;
            }
            default:
                return true;
        }
    }

    private void begin(MotionEvent ev) {
        activePointer = ev.getPointerId(0);
        downY = ev.getY();
        downTime = ev.getEventTime();
        dragging = false;
        blocked = listCanScrollUp() || hiding || (anim != null && anim.isRunning());
    }

    private void maybeStartDrag(float y, long time) {
        if (dragging || blocked) return;
        if (listCanScrollUp()) {
            blocked = true;
            return;
        }
        if (y - downY > touchSlop - 1) {
            // held still past a long press: that selected an item (or opened its menu), not a pull
            if (time - downTime >= longPress) {
                blocked = true;
                return;
            }
            dragging = true;
            startY = downY + touchSlop;
            drag = 0;
            cancelAnim();
            spinner.setScaleX(1f);
            spinner.setScaleY(1f);
            spinner.setVisibility(VISIBLE);
            getParent().requestDisallowInterceptTouchEvent(true);
        }
    }

    private void pointerUp(MotionEvent ev) {
        int i = ev.getActionIndex();
        if (ev.getPointerId(i) != activePointer) return;
        int other = i == 0 ? 1 : 0;
        activePointer = ev.getPointerId(other);
        startY = ev.getY(other) - drag / DRAG_RATE;
    }

    private void endDrag() {
        dragging = false;
        activePointer = -1;
    }

    /** Finger moved: the spinner follows, slowing down past the refresh line. */
    private void pullTo(float d) {
        drag = Math.max(0, d);
        setTravel(travelFor(drag));
        spinner.setPull(Math.min(1f, drag / trigger), drag >= trigger);
    }

    private float travelFor(float d) {
        if (d <= trigger) return d;
        return trigger + maxExtra * (1f - (float) Math.exp(-(d - trigger) / maxExtra));
    }

    private void release() {
        if (drag >= trigger && canStart()) {
            startRefreshing(true);
        } else {
            animateTo(0, 200, null);
        }
    }

    // ------------------------------------------------------------------ spinner states

    private void startRefreshing(boolean notify) {
        refreshing = true;
        refreshSince = SystemClock.uptimeMillis();
        removeCallbacks(hideRunnable);
        hiding = false;
        spinner.animate().cancel();
        spinner.setScaleX(1f);
        spinner.setScaleY(1f);
        spinner.setVisibility(VISIBLE);
        spinner.startSpin();
        animateTo(trigger, notify ? 180 : 220, null);
        if (notify && listener != null) listener.onRefresh();
    }

    private final Runnable hideRunnable = new Runnable() {
        @Override public void run() {
            refreshing = false;
            cancelAnim();
            hiding = true;
            // shrinks away where it is, then waits above the edge for the next pull
            spinner.animate().scaleX(0f).scaleY(0f).setDuration(150).withEndAction(() -> {
                if (refreshing) return;
                hiding = false;
                drag = 0;
                spinner.stopSpin();
                spinner.setVisibility(INVISIBLE);
                setTravel(0);
                spinner.setScaleX(1f);
                spinner.setScaleY(1f);
            }).start();
        }
    };

    private float travel() {
        return spinner.getTranslationY() + size;
    }

    private void setTravel(float t) {
        spinner.setTranslationY(t - size);
    }

    private static final Interpolator DECEL = new DecelerateInterpolator(2f);

    private void animateTo(final float to, long ms, final Runnable end) {
        cancelAnim();
        spinner.animate().cancel();
        final float from = travel();
        final float fromPull = Math.min(1f, drag / trigger);
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(ms);
        anim.setInterpolator(DECEL);
        anim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            setTravel(from + (to - from) * f);
            if (!refreshing) spinner.setPull(fromPull * (1f - f), false);
        });
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override public void onAnimationCancel(Animator a) {
                cancelled = true;
            }

            @Override public void onAnimationEnd(Animator a) {
                if (cancelled) return;
                if (to == 0 && !refreshing && !dragging) {
                    drag = 0;
                    spinner.setVisibility(INVISIBLE);
                }
                if (end != null) end.run();
            }
        });
        anim.start();
    }

    private void cancelAnim() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    // ------------------------------------------------------------------ the spinner

    /** Round button with an arc: grows with the pull (arrow head at its end), then turns. */
    private static final class Spinner extends View {
        private static final long CYCLE = 1332;
        private static final Interpolator EASE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final Path arrow = new Path();
        private final float radius, stroke;
        private float pull;
        private boolean armed, spinning;
        private long spinStart;

        Spinner(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            radius = 8.75f * d;
            stroke = 2.5f * d;
            ShapeDrawable bg = new ShapeDrawable(new OvalShape());
            bg.getPaint().setColor(c.getColor(R.color.surface2));
            setBackground(bg);
            setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            setElevation(6 * d);
            int accent = c.getColor(R.color.accent);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeCap(Paint.Cap.ROUND);
            arc.setStrokeWidth(stroke);
            arc.setColor(accent);
            head.setStyle(Paint.Style.FILL);
            head.setColor(accent);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setPull(float p, boolean armed) {
            if (spinning) return;
            pull = p;
            this.armed = armed;
            invalidate();
        }

        void startSpin() {
            if (spinning) return;
            spinning = true;
            spinStart = AnimationUtils.currentAnimationTimeMillis();
            invalidate();
        }

        void stopSpin() {
            spinning = false;
            pull = 0;
            armed = false;
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            oval.set(cx - radius, cy - radius, cx + radius, cy + radius);
            if (spinning) {
                // Material style: the head runs ahead, then the tail catches up, the whole arc turning
                long t = AnimationUtils.currentAnimationTimeMillis() - spinStart;
                long cycle = t / CYCLE;
                float f = (t % CYCLE) / (float) CYCLE;
                float headP = f < 0.5f ? EASE.getInterpolation(f * 2f) : 1f;
                float tailP = f < 0.5f ? 0f : EASE.getInterpolation((f - 0.5f) * 2f);
                float base = (cycle * 270f + (cycle + f) * 216f) % 360f;
                float start = base + tailP * 270f - 90f;
                float sweep = Math.max(10f, (headP - tailP) * 270f + 10f);
                arc.setAlpha(255);
                c.drawArc(oval, start, sweep, false, arc);
                postInvalidateOnAnimation();
                return;
            }
            if (pull <= 0.01f) return;
            int alpha = armed ? 255 : 120;
            arc.setAlpha(alpha);
            head.setAlpha(alpha);
            float start = -90f + 100f * pull;
            float sweep = 290f * pull;
            c.drawArc(oval, start, sweep, false, arc);
            // arrow head at the end of the arc, pointing on round
            double a = Math.toRadians(start + sweep);
            float ex = cx + radius * (float) Math.cos(a), ey = cy + radius * (float) Math.sin(a);
            float rx = (float) Math.cos(a), ry = (float) Math.sin(a);   // outwards
            float tx = -ry, ty = rx;                                     // along the turn
            float w = stroke * 1.6f * pull, h = stroke * 2f * pull;
            arrow.reset();
            arrow.moveTo(ex + rx * w, ey + ry * w);
            arrow.lineTo(ex - rx * w, ey - ry * w);
            arrow.lineTo(ex + tx * h, ey + ty * h);
            arrow.close();
            c.drawPath(arrow, head);
        }
    }
}
