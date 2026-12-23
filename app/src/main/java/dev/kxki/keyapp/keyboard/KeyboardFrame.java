package dev.kxki.keyapp.keyboard;

import android.view.MotionEvent;

/**
 * Size and place of the keyboard inside its view, in dp, always kept within
 * the available room, plus dragging its borders in the resize screen.
 */
public final class KeyboardFrame {
    /** "As much as there is": no width was configured or measured yet. */
    public static final int UNBOUNDED = Integer.MAX_VALUE;
    public static final int DEFAULT_HEIGHT_DP = 300;
    private static final float RESIZE_SLOP_DP = 28f;

    private final float density;
    private int widthDp = UNBOUNDED;
    private int heightDp = DEFAULT_HEIGHT_DP;
    private int leftDp;
    private int bottomGapDp;
    private int availableWidthDp = UNBOUNDED;
    private int availableHeightDp = UNBOUNDED;

    private int dragPointer = MotionEvent.INVALID_POINTER_ID;
    private int dragEdges;
    private float dragRawX;
    private float dragRawY;
    private ResizeGeometry.Frame dragStart;

    public KeyboardFrame(float density) { this.density = density; }

    public int widthDp() { return widthDp; }
    public int heightDp() { return heightDp; }
    public int leftDp() { return leftDp; }
    public int bottomGapDp() { return bottomGapDp; }

    public void set(int width, int height, int left, int bottomGap) {
        widthDp = Math.max(1, width);
        heightDp = height;
        leftDp = Math.max(0, left);
        bottomGapDp = Math.max(0, bottomGap);
        constrain();
    }

    public void setAvailable(int width, int height) {
        availableWidthDp = width;
        availableHeightDp = height;
        constrain();
    }

    private void constrain() {
        heightDp = KeyboardGeometry.constrainHeight(heightDp);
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
                dragEdges = ResizeGeometry.detectEdges(event.getX(), event.getY(),
                        left(), right(viewWidth), bottom(), dp(RESIZE_SLOP_DP));
                if (dragEdges == 0) return false;
                dragPointer = event.getPointerId(0);
                dragRawX = event.getRawX();
                dragRawY = event.getRawY();
                dragStart = new ResizeGeometry.Frame(widthDp, heightDp, leftDp, bottomGapDp);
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

    private void drag(int dxDp, int dyDp, int screenWidthDp, int screenHeightDp) {
        boolean bounded = availableHeightDp != UNBOUNDED;
        int maxRight = availableWidthDp == UNBOUNDED ? screenWidthDp : availableWidthDp;
        int maxHeight = !bounded ? KeyboardGeometry.MAX_HEIGHT_DP
                : Math.min(KeyboardGeometry.MAX_HEIGHT_DP,
                        availableHeightDp - dragStart.bottomGapDp);
        int maxGap = !bounded ? screenHeightDp
                : Math.max(0, availableHeightDp - dragStart.heightDp);
        ResizeGeometry.Frame next = ResizeGeometry.applyDrag(dragEdges, dragStart, dxDp, dyDp,
                Math.min(KeyboardGeometry.MIN_WIDTH_DP, maxRight), maxRight, maxHeight, maxGap);
        set(next.widthDp, next.heightDp, next.leftDp, next.bottomGapDp);
    }

    private int pxToDp(float px) { return KeyboardGeometry.pxToDp(px, density); }

    private int dp(float value) { return KeyboardGeometry.dpToPx(value, density); }
}
