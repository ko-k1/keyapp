package android.content;

/** Lives in this package because the constructor of ClipboardManager is not public. */
public final class FakeClipboardManager extends ClipboardManager {
    /** Reads of the clip itself; the system tells the user about each one. */
    public int reads;
    private OnPrimaryClipChangedListener listener;
    private String[] texts = {};
    private long time;

    /** An app copies {@code text} at {@code time}, which is returned. */
    public long copy(String text, long time) { return copyAll(time, text); }

    /** As from a list with several rows selected. */
    public long copyAll(long time, String... texts) {
        this.texts = texts;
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
        if (texts.length == 0) return null;
        long copied = time;
        return new ClipDescription("", new String[0]) {
            @Override public long getTimestamp() { return copied; }
        };
    }

    @Override public ClipData getPrimaryClip() {
        reads++;
        if (texts.length == 0) return null;
        ClipDescription description = getPrimaryClipDescription();
        String[] copied = texts;
        return new ClipData(description, item(copied[0])) {
            @Override public ClipDescription getDescription() { return description; }
            @Override public int getItemCount() { return copied.length; }
            @Override public Item getItemAt(int index) { return item(copied[index]); }
        };
    }

    private static ClipData.Item item(String text) {
        return new ClipData.Item(text) {
            @Override public CharSequence coerceToText(Context context) { return text; }
        };
    }
}
