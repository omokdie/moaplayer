package com.moa.player;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.LooperMode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PullRefreshLayoutTest {
    private Activity act;
    private PullRefreshLayout pr;
    private GridView grid;
    private int refreshes;
    private final List<Integer> clicks = new ArrayList<>();
    private final List<Integer> longClicks = new ArrayList<>();
    private float d;
    private long downTime;

    private static ArrayAdapter<String> adapter(Activity a, int n) {
        List<String> items = new ArrayList<>();
        for (int i = 0; i < n; i++) items.add("item " + i);
        return new ArrayAdapter<String>(a, android.R.layout.simple_list_item_1, items) {
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                TextView tv = (TextView) super.getView(pos, cv, parent);
                tv.setMinHeight((int) (72 * parent.getResources().getDisplayMetrics().density));
                return tv;
            }
        };
    }

    @Before
    public void setUp() {
        act = Robolectric.buildActivity(Activity.class).setup().get();
        d = act.getResources().getDisplayMetrics().density;
        pr = new PullRefreshLayout(act);
        grid = new GridView(act);
        grid.setNumColumns(1);
        grid.setFastScrollEnabled(true);
        grid.setAdapter(adapter(act, 100));
        pr.addView(grid, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        act.setContentView(pr);
        pr.setTarget(grid);
        pr.setOnRefreshListener(() -> refreshes++);
        grid.setOnItemClickListener((p, v, pos, id) -> clicks.add(pos));
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            longClicks.add(pos);
            return true;
        });
        idle(100);
    }

    private void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private void send(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) downTime = now;
        MotionEvent e = MotionEvent.obtain(downTime, now, action, x, y, 0);
        pr.dispatchTouchEvent(e);
        e.recycle();
    }

    /** Finger down at y0, to y1 in steps 16 ms apart, then up. */
    private void drag(float y0, float y1, int steps) {
        float x = pr.getWidth() / 3f;
        send(MotionEvent.ACTION_DOWN, x, y0);
        for (int i = 1; i <= steps; i++) {
            idle(16);
            send(MotionEvent.ACTION_MOVE, x, y0 + (y1 - y0) * i / steps);
        }
        idle(16);
        send(MotionEvent.ACTION_UP, x, y1);
    }

    private View spinner() {
        return pr.getChildAt(pr.getChildCount() - 1);
    }

    @Test public void layoutIsReal() {
        assertTrue("height " + pr.getHeight(), pr.getHeight() > 1000);
        assertTrue(grid.getChildCount() > 5);
        assertEquals(grid, pr.getChildAt(0));
        assertEquals(2, pr.getChildCount());
        assertEquals(View.INVISIBLE, spinner().getVisibility());
    }

    @Test public void tapStillClicksItem() {
        float x = pr.getWidth() / 3f, y = grid.getChildAt(2).getTop() + 10 * d;
        send(MotionEvent.ACTION_DOWN, x, y);
        idle(50);
        send(MotionEvent.ACTION_UP, x, y);
        idle(500);
        assertEquals(Collections.singletonList(2), clicks);
        assertEquals(0, refreshes);
    }

    @Test public void tapWithSmallWobbleStillClicks() {
        float x = pr.getWidth() / 3f, y = grid.getChildAt(3).getTop() + 10 * d;
        send(MotionEvent.ACTION_DOWN, x, y);
        idle(16);
        send(MotionEvent.ACTION_MOVE, x, y + 3 * d);   // under the touch slop
        idle(30);
        send(MotionEvent.ACTION_UP, x, y + 3 * d);
        idle(500);
        assertEquals(Collections.singletonList(3), clicks);
        assertEquals(0, refreshes);
    }

    @Test public void pullFromTopRefreshes() {
        drag(100 * d, 350 * d, 20);
        assertEquals(1, refreshes);
        assertTrue(pr.isRefreshing());
        assertEquals(View.VISIBLE, spinner().getVisibility());
        assertTrue(clicks.isEmpty());
        assertTrue(longClicks.isEmpty());
        assertEquals(0, grid.getFirstVisiblePosition());
        idle(400);
        // turns at the refresh line: 72 dp of travel, so its top is 32 dp below the list's top
        assertEquals(32 * d, spinner().getTranslationY(), 2 * d);
        pr.setRefreshing(false);
        idle(1000);
        assertFalse(pr.isRefreshing());
        assertEquals(View.INVISIBLE, spinner().getVisibility());
    }

    @Test public void shortPullDoesNothing() {
        drag(100 * d, 160 * d, 10);
        assertEquals(0, refreshes);
        idle(500);
        assertEquals(View.INVISIBLE, spinner().getVisibility());
        assertTrue(clicks.isEmpty());
        assertFalse(pr.isRefreshing());
    }

    @Test public void listStillScrollsBothWays() {
        drag(650 * d, 100 * d, 20);
        idle(3000);
        int first = grid.getFirstVisiblePosition();
        assertTrue("scrolled to " + first, first > 0);
        drag(150 * d, 450 * d, 20);   // down again: the list is not at its top, so it scrolls
        idle(3000);
        assertEquals(0, refreshes);
        assertTrue(grid.getFirstVisiblePosition() < first);
        assertEquals(View.INVISIBLE, spinner().getVisibility());
    }

    @Test public void longPressThenDragIsNoPull() {
        float x = pr.getWidth() / 3f, y = grid.getChildAt(1).getTop() + 10 * d;
        send(MotionEvent.ACTION_DOWN, x, y);
        idle(800);
        assertEquals(Collections.singletonList(1), longClicks);
        for (int i = 1; i <= 20; i++) {
            idle(16);
            send(MotionEvent.ACTION_MOVE, x, y + 15 * d * i);
        }
        send(MotionEvent.ACTION_UP, x, y + 300 * d);
        idle(500);
        assertEquals(0, refreshes);
        assertEquals(View.INVISIBLE, spinner().getVisibility());
    }

    @Test public void disabledMeansNoPull() {
        pr.setEnabled(false);
        drag(100 * d, 400 * d, 20);
        assertEquals(0, refreshes);
        assertEquals(View.INVISIBLE, spinner().getVisibility());
    }

    @Test public void emptyListCanBePulled() {
        grid.setAdapter(adapter(act, 0));
        idle(100);
        drag(100 * d, 400 * d, 20);
        assertEquals(1, refreshes);
    }

    @Test public void menuRefreshShowsSpinnerWithoutListenerAndBlocksPulls() {
        pr.setRefreshing(true);
        idle(400);
        assertTrue(pr.isRefreshing());
        assertEquals(View.VISIBLE, spinner().getVisibility());
        assertEquals(0, refreshes);
        drag(100 * d, 400 * d, 20);
        assertEquals(0, refreshes);
        pr.setRefreshing(false);
        idle(1000);
        assertEquals(View.INVISIBLE, spinner().getVisibility());
        assertFalse(pr.isRefreshing());
    }

    @Test public void quickEndStillShowsSpinnerBriefly() {
        drag(100 * d, 400 * d, 20);
        pr.setRefreshing(false);   // at once: stays a moment
        idle(100);
        assertEquals(View.VISIBLE, spinner().getVisibility());
        idle(1000);
        assertEquals(View.INVISIBLE, spinner().getVisibility());
    }

    @Test public void pullWhileItShrinksIsIgnoredThenWorksAgain() {
        drag(100 * d, 400 * d, 20);
        assertEquals(1, refreshes);
        idle(600);
        pr.setRefreshing(false);   // shown long enough: shrinks now
        drag(100 * d, 400 * d, 20);
        assertEquals(1, refreshes);
        idle(500);
        assertEquals(View.INVISIBLE, spinner().getVisibility());
        drag(100 * d, 400 * d, 20);
        assertEquals(2, refreshes);
        assertEquals(View.VISIBLE, spinner().getVisibility());
        assertEquals(1f, spinner().getScaleX(), 0.01);
        idle(400);
        assertEquals(32 * d, spinner().getTranslationY(), 2 * d);
    }

    @Test public void secondFingerDoesNotJump() {
        float x = pr.getWidth() / 3f;
        send(MotionEvent.ACTION_DOWN, x, 100 * d);
        for (int i = 1; i <= 10; i++) {
            idle(16);
            send(MotionEvent.ACTION_MOVE, x, 100 * d + 10 * d * i);
        }
        float before = spinner().getTranslationY();
        // second finger far below
        long now = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties[] pp = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()};
        pp[0].id = 0;
        pp[1].id = 1;
        MotionEvent.PointerCoords[] pc = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()};
        pc[0].x = x;
        pc[0].y = 200 * d;
        pc[1].x = x * 2;
        pc[1].y = 500 * d;
        MotionEvent e = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, pp, pc, 0, 0, 1, 1, 0, 0, 0, 0);
        pr.dispatchTouchEvent(e);
        e.recycle();
        // first finger lifts: the second one leads, the spinner stays where it was
        e = MotionEvent.obtain(downTime, now + 16, MotionEvent.ACTION_POINTER_UP, 2, pp, pc, 0, 0, 1, 1, 0, 0, 0, 0);
        pr.dispatchTouchEvent(e);
        e.recycle();
        MotionEvent.PointerProperties[] one = {pp[1]};
        MotionEvent.PointerCoords[] oc = {pc[1]};
        e = MotionEvent.obtain(downTime, now + 32, MotionEvent.ACTION_MOVE, 1, one, oc, 0, 0, 1, 1, 0, 0, 0, 0);
        pr.dispatchTouchEvent(e);
        e.recycle();
        assertEquals(before, spinner().getTranslationY(), 1 * d);
    }
}
