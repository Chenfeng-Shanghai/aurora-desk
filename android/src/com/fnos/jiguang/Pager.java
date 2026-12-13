package com.fnos.jiguang;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Scroller;

/** 全屏左右滑动翻页，边缘回弹，跟手。 */
public class Pager extends ViewGroup {
    public interface Listener {
        void onPage(int index);
    }

    private final Scroller scroller;
    private final int slop;
    private final int minFling;
    private float downX, downY, lastX;
    private boolean dragging;
    private int current;
    private Listener listener;
    private VelocityTracker tracker;
    private int pageWidth;

    public Pager(Context context) {
        super(context);
        scroller = new Scroller(context);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        minFling = ViewConfiguration.get(context).getScaledMinimumFlingVelocity() * 3;
        setWillNotDraw(true);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public int getCurrent() {
        return current;
    }

    public void setCurrent(int index, boolean smooth) {
        int count = getChildCount();
        if (count == 0) return;
        index = Math.max(0, Math.min(count - 1, index));
        int target = index * getWidth();
        if (smooth) {
            scroller.startScroll(getScrollX(), 0, target - getScrollX(), 0, 320);
            invalidate();
        } else {
            scrollTo(target, 0);
        }
        if (current != index) {
            current = index;
            if (listener != null) listener.onPage(index);
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        int cw = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
        int ch = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(cw, ch);
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        pageWidth = getWidth();
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).layout(i * pageWidth, 0, (i + 1) * pageWidth, getHeight());
        }
        if (changed) {
            scrollTo(current * pageWidth, 0);
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = ev.getX();
                downY = ev.getY();
                dragging = false;
                if (!scroller.isFinished()) scroller.abortAnimation();
                if (tracker == null) tracker = VelocityTracker.obtain();
                tracker.clear();
                tracker.addMovement(ev);
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                    dragging = true;
                    lastX = ev.getX();
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
            default:
                break;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (tracker == null) tracker = VelocityTracker.obtain();
        tracker.addMovement(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = ev.getX();
                downY = ev.getY();
                if (!scroller.isFinished()) scroller.abortAnimation();
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = ev.getX() - downX;
                int want = (int) (current * pageWidth - dx);
                int max = (getChildCount() - 1) * pageWidth;
                if (want < 0) want = want / 3;
                if (want > max) want = max + (want - max) / 3;
                scrollTo(want, 0);
                lastX = ev.getX();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                tracker.computeCurrentVelocity(1000);
                float vx = tracker.getXVelocity();
                int page = (getScrollX() + pageWidth / 2) / Math.max(1, pageWidth);
                if (Math.abs(vx) > minFling) {
                    page = vx < 0 ? (current + 1) : (current - 1);
                }
                page = Math.max(0, Math.min(getChildCount() - 1, page));
                int target = page * pageWidth;
                scroller.startScroll(getScrollX(), 0, target - getScrollX(), 0, 280);
                invalidate();
                if (page != current) {
                    current = page;
                    if (listener != null) listener.onPage(page);
                }
                tracker.recycle();
                tracker = null;
                return true;
            }
            default:
                return true;
        }
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrX(), 0);
            postInvalidateOnAnimation();
        }
    }
}
