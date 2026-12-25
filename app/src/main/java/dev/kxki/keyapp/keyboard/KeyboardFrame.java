package dev.kxki.keyapp.keyboard;

import android.view.MotionEvent;

/**
 * Size and place of the keyboard inside its view, in dp, plus dragging its
 * borders in the resize screen. What is shown always fits the available room;
 * what the user wanted is kept apart, for when there is more room again.
 */
public final class KeyboardFrame {
    /** "As much as there is": no width was configured or measured yet. */
    public static final int UNBOUNDED = Integer.MAX_VALUE;
    public static final int DEFAULT_HEIGHT_DP = 300;
    /** Before the user has resized anything. */
    public static final ResizeGeometry.Frame DEFAULT =
            new ResizeGeometry.Frame(UNBOUNDED, DEFAULT_HEIGHT_DP, 0, 0);
    private static final float RESIZE_SLOP_DP = 28f;

    private final float density;
    private ResizeGeometry.Frame wanted = DEFAULT;
    private int widthDp = DEFAULT.widthDp;
    private int heightDp = DEFAULT.heightDp;
    private int leftDp;
    private int bottomGapDp;
    private int availableWidthDp = UNBOUNDED;
    private int availableHeightDp = UNBOUNDED;

    private int dragPointer = MotionEvent.INVALID_POINTER_ID;
    private int dragEdges;
    private float dragRawX;
    private float dragRawY;
    private ResizeGeometry.Frame dragStart;
    private ResizeGeometry.Frame wantedAtDragStart;

    public KeyboardFrame(float density) { this.density = density; }

    public int widthDp() { return widthDp; }
    public int heightDp() { return heightDp; }
    public int leftDp() { return leftDp; }
    public int bottomGapDp() { return bottomGapDp; }

    /** The frame to remember: as configured, except for what was dragged. */
    public ResizeGeometry.Frame wanted() { return wanted; }

    /**
     * {@link #wanted} for storing. A keyboard over the whole width is stored as
     * such, not as the width of this screen: it has to fill the next one too, when
     * the phone unfolds or the display size changes.
     */
    public ResizeGeometry.Frame toStore() {
        boolean fullWidth = wanted.leftDp == 0 && wanted.widthDp == availableWidthDp;
        return new ResizeGeometry.Frame(fullWidth ? UNBOUNDED : wanted.widthDp,
                wanted.heightDp, wanted.leftDp, wanted.bottomGapDp);
    }

    public void set(int width, int height, int left, int bottomGap) {
        wanted = new ResizeGeometry.Frame(Math.max(1, width),
                KeyboardGeometry.constrainHeight(height),
                Math.max(0, left), Math.max(0, bottomGap));
        constrain();
    }

    public void setAvailable(int width, int height) {
        availableWidthDp = width;
        availableHeightDp = height;
        constrain();
    }

    private void constrain() {
        widthDp = wanted.widthDp;
        heightDp = wanted.heightDp;
        leftDp = wanted.leftDp;
        bottomGapDp = wanted.bottomGapDp;
        if (availableWidthDp != UNBOUNDED) {
            widthDp = KeyboardGeometry.constrainWidth(widthDp, availableWidthDp);
            leftDp = KeyboardGeometry.constrainLeft(leftDp, widthDp, availableWidthDp);
        }
        if (availableHeightDp != UNBOUNDED) {
            heightDp = Math.min(heightDp, Math.max(1, availableHeightDp));
            bottomGapDp = KeyboardGeometry.constrainBottomGap(
                    bottomGapDp, heightDp, availableHeightDp);
        }
    }

    public float left() { return dp(leftDp); }

    public float right(int viewWidth) {
        return left() + (widthDp == UNBOUNDED ? viewWidth : dp(widthDp));
    }

    /** Lower edge of the keyboard, above the gap. */
    public int bottom() { return dp(heightDp); }

    /** View height for the keyboard and as much of the gap as fits. */
    public int measuredHeight() {
        int gap = bottomGapDp;
        if (availableHeightDp != UNBOUNDED) {
            gap = Math.min(gap, Math.max(0, availableHeightDp - pxToDp(bottom())));
        }
        return bottom() + dp(gap);
    }

    // ------------------------------------------------------------------ resize

    public void cancelDrag() {
        dragPointer = MotionEvent.INVALID_POINTER_ID;
        dragStart = null;
    }

    /**
     * Drags a border, a corner or the whole keyboard.
     *
     * @param screenWidth  px, used when the view has no bounds of its own
     * @param screenHeight px, likewise
     * @return true when the frame changed
     */
    public boolean onTouch(MotionEvent event, int viewWidth, int screenWidth, int screenHeight) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                int edges = ResizeGeometry.detectEdges(event.getX(), event.getY(),
                        left(), right(viewWidth), bottom(), dp(RESIZE_SLOP_DP));
                if (edges == 0) return false;
                dragPointer = event.getPointerId(0);
                dragRawX = event.getRawX();
                dragRawY = event.getRawY();
                startDrag(edges);
                return false;
            case MotionEvent.ACTION_MOVE:
                if (dragStart == null || event.findPointerIndex(dragPointer) < 0) return false;
                drag(pxToDp(event.getRawX() - dragRawX), pxToDp(event.getRawY() - dragRawY),
                        pxToDp(screenWidth), pxToDp(screenHeight));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                cancelDrag();
                return false;
            default:
                return false;
        }
    }

    void startDrag(int edges) {
        dragEdges = edges;
        dragStart = new ResizeGeometry.Frame(widthDp, heightDp, leftDp, bottomGapDp);
        wantedAtDragStart = wanted;
    }

    void drag(int dxDp, int dyDp, int screenWidthDp, int screenHeightDp) {
        boolean bounded = availableHeightDp != UNBOUNDED;
        int maxRight = availableWidthDp == UNBOUNDED ? screenWidthDp : availableWidthDp;
        int maxHeight = !bounded ? KeyboardGeometry.MAX_HEIGHT_DP
                : Math.min(KeyboardGeometry.MAX_HEIGHT_DP,
                        availableHeightDp - dragStart.bottomGapDp);
        int maxGap = !bounded ? screenHeightDp
                : Math.max(0, availableHeightDp - dragStart.heightDp);
        ResizeGeometry.Frame next = ResizeGeometry.applyDrag(dragEdges, dragStart, dxDp, dyDp,
                Math.min(KeyboardGeometry.MIN_WIDTH_DP, maxRight), maxRight, maxHeight, maxGap);
        set(dragged(dragStart.widthDp, next.widthDp, wantedAtDragStart.widthDp),
                dragged(dragStart.heightDp, next.heightDp, wantedAtDragStart.heightDp),
                dragged(dragStart.leftDp, next.leftDp, wantedAtDragStart.leftDp),
                dragged(dragStart.bottomGapDp, next.bottomGapDp, wantedAtDragStart.bottomGapDp));
    }

    /** A border that did not move keeps the wanted value, which may not fit here. */
    private static int dragged(int start, int next, int wantedAtStart) {
        return next == start ? wantedAtStart : next;
    }

    private int pxToDp(float px) { return KeyboardGeometry.pxToDp(px, density); }

    private int dp(float value) { return KeyboardGeometry.dpToPx(value, density); }
}
