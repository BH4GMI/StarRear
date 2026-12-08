package io.github.rearnative;

/**
 * Classifies taps vs drags and keeps gaze stable under tap/double-tap noise.
 * Short single/double taps never trigger drag or gaze jitter.
 */
final class RearTouchGesture {
    static final class Position {
        final float x;
        final float y;

        Position(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }

    private static final long TAP_START_DELAY_MS = 45L;

    static final class Tap {
        final float x;
        final float y;
        final long startAt;
        final long confirmAfter;
        volatile boolean cancelled;
        private boolean dispatched;

        Tap(float x, float y, long upTime, long doubleTapTimeout) {
            this.x = x;
            this.y = y;
            startAt = upTime + TAP_START_DELAY_MS;
            confirmAfter = upTime + doubleTapTimeout;
        }
    }

    private static final long TAP_LIMIT_MS = 300L;
    private static final long DRAG_HOLD_MS = 130L;
    private volatile Position target;
    private boolean touching;
    private float downX;
    private float downY;
    private int width;
    private int height;
    private long downTime;
    private boolean moved;
    private Tap pendingTap;
    private boolean secondTap;

    Position target() {
        return target;
    }

    synchronized void down(float x, float y, int width, int height, long time, int doubleTapSlop) {
        downX = x;
        downY = y;
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        secondTap = pendingTap != null && time <= pendingTap.confirmAfter
                && distance(x - pendingTap.x, y - pendingTap.y) <= doubleTapSlop;
        if (secondTap) cancelPendingTap();
        downTime = time;
        touching = true;
        moved = false;
        // Defer gaze target activation until pointer drags or holds beyond short-tap window
        target = null;
    }

    synchronized void move(float x, float y, long time) {
        if (!touching) return;
        float distFromDown = distance(x - downX, y - downY);
        float dragSlop = Math.max(18f, height * 0.04f);
        long elapsed = Math.max(0L, time - downTime);
        // Short taps/double-taps require a larger intentional displacement to become a drag
        float requiredSlop = elapsed < DRAG_HOLD_MS ? dragSlop * 1.6f : dragSlop;
        if (!moved && distFromDown > requiredSlop) {
            moved = true;
        }
        if (!moved && elapsed < DRAG_HOLD_MS) {
            return;
        }
        Position last = target;
        if (last == null) {
            target = new Position(x, y);
            return;
        }
        float radius = Math.max(1f, height * 0.0035f);
        float delta = distance(x - last.x, y - last.y);
        if (delta > radius) {
            float step = 1f - radius / delta;
            target = new Position(last.x + (x - last.x) * step, last.y + (y - last.y) * step);
        }
    }

    synchronized void up(float x, float y, long time, long doubleTapTimeout) {
        if (!touching) return;
        move(x, y, time);
        touching = false;
        target = null;
        if (!secondTap && !moved && (time - downTime) <= TAP_LIMIT_MS) {
            if (pendingTap != null) pendingTap.cancelled = true;
            pendingTap = new Tap(downX, downY, time, doubleTapTimeout);
        }
    }

    synchronized Tap takeReadyTap(long now) {
        if (pendingTap == null) return null;
        if (pendingTap.dispatched) {
            if (now > pendingTap.confirmAfter) pendingTap = null;
            return null;
        }
        if (now < pendingTap.startAt) return null;
        pendingTap.dispatched = true;
        return pendingTap;
    }

    synchronized void cancel() {
        touching = false;
        moved = false;
        target = null;
        cancelPendingTap();
    }

    synchronized void cancelPendingTap() {
        if (pendingTap != null) pendingTap.cancelled = true;
        pendingTap = null;
    }

    private float distance(float dx, float dy) {
        return (float) Math.hypot(dx * width, dy * height);
    }
}
