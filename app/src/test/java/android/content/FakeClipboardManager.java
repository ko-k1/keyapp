package android.content;

/** Lives in this package because the constructor of ClipboardManager is not public. */
public final class FakeClipboardManager extends ClipboardManager {
    /** Reads of the clip itself; the system tells the user about each one. */
    public int reads;
    private OnPrimaryClipChangedListener listener;
    private String text;
    private long time;

    /** An app copies {@code text} at {@code time}, which is returned. */
    public long copy(String text, long time) {
        this.text = text;
        this.time = time;
        if (listener != null) listener.onPrimaryClipChanged();
        return time;
    }

    @Override public void addPrimaryClipChangedListener(OnPrimaryClipChangedListener next) {
        listener = next;
    }

    @Override public void removePrimaryClipChangedListener(OnPrimaryClipChangedListener old) {
        listener = null;
    }

    @Override public ClipDescription getPrimaryClipDescription() {
        if (text == null) return null;
        long copied = time;
        return new ClipDescription("", new String[0]) {
            @Override public long getTimestamp() { return copied; }
        };
    }

    @Override public ClipData getPrimaryClip() {
        reads++;
        if (text == null) return null;
        ClipDescription description = getPrimaryClipDescription();
        ClipData.Item item = new ClipData.Item(text) {
            @Override public CharSequence coerceToText(Context context) { return text; }
        };
        return new ClipData(description, item) {
            @Override public ClipDescription getDescription() { return description; }
            @Override public int getItemCount() { return 1; }
            @Override public Item getItemAt(int index) { return item; }
        };
    }
}
