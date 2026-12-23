package dev.kxki.keyapp.clipboard;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;

import dev.kxki.keyapp.ClipboardLogic;
import dev.kxki.keyapp.prefs.PrefsKeys;
import dev.kxki.keyapp.privacy.PrivacyPolicy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Owns clipboard history: persistence, system-clipboard capture and clearing.
 * The service feeds it the current private-mode gate and refreshes the view
 * through {@link #setOnChanged(Runnable)}.
 */
public final class ClipboardCaptureController {
    private final Context context;
    private final LongSupplier clock;
    private final List<String> history = new ArrayList<>();
    /** When each text of the history was copied. */
    private final Map<String, Long> copiedAt = new HashMap<>();
    private final ClipboardManager manager;
    private final ClipboardManager.OnPrimaryClipChangedListener systemListener =
            this::onSystemClip;
    private boolean listenerRegistered;
    private boolean privateMode;
    private Runnable onChanged = () -> {};

    public ClipboardCaptureController(Context context) {
        this(context, System::currentTimeMillis);
    }

    ClipboardCaptureController(Context context, LongSupplier clock) {
        this.clock = clock;
        this.context = context.getApplicationContext();
        this.manager = (ClipboardManager) this.context.getSystemService(Context.CLIPBOARD_SERVICE);
    }

    /** Live history; hand it to the keyboard view. Do not mutate. */
    public List<String> history() {
        return history;
    }

    public void setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged == null ? () -> {} : onChanged;
    }

    /** Loads persisted history and starts listening. Call once from service onCreate. */
    public void start() {
        ClipboardRepository.loadInto(history, copiedAt, prefs(), clock.getAsLong());
        dropExpired();
        save(); // clips of older versions had no time, and could be too long
        // Do not read the system clipboard here: there is no active input yet,
        // and on Android 12+ every read shows a system overlay. The latest clip
        // is captured in onStartInput/onWindowShown instead.
        if (manager != null && !listenerRegistered) {
            manager.addPrimaryClipChangedListener(systemListener);
            listenerRegistered = true;
        }
    }

    /** Call from service onDestroy. */
    public void stop() {
        if (manager != null && listenerRegistered) {
            manager.removePrimaryClipChangedListener(systemListener);
            listenerRegistered = false;
        }
    }

    /**
     * Synchronous gate: the service sets this from onStartInput/onPrivateModeToggle
     * on the same thread, so unlike controller state it cannot be stale when a
     * clip changes mid-transition. The panel itself stays visible in private
     * mode; only capturing is blocked.
     */
    public void setPrivate(boolean isPrivate) {
        this.privateMode = isPrivate;
    }

    /** A clip copied in private mode must not turn up once that mode ends. */
    private void onSystemClip() {
        if (privateMode) ignoreCurrentClip(); else capture();
    }

    private void ignoreCurrentClip() {
        long time = manager == null ? 0 : timeOf(manager);
        if (time != 0) ClipboardRepository.setIgnoredClip(prefs(), time);
    }

    /** When the current clip was copied, which identifies it; 0 when unknown. */
    private static long timeOf(ClipboardManager manager) {
        try {
            // Only the description: reading the clip itself shows a system message.
            ClipDescription description = manager.getPrimaryClipDescription();
            return description == null ? 0 : description.getTimestamp();
        } catch (RuntimeException unreadable) {
            return 0;
        }
    }

    /** Brings the history up to date. The service calls this each time the keyboard appears. */
    public void capture() {
        dropExpired();
        if (privateMode || manager == null) return;
        long now = clock.getAsLong();
        long time = timeOf(manager);
        // The system may keep a clip for longer than the history does.
        if (time != 0 && (time == ClipboardRepository.ignoredClip(prefs())
                || ClipboardLogic.isExpired(time, now))) return;
        ClipData clip;
        try {
            clip = manager.getPrimaryClip();
        } catch (SecurityException ignored) {
            return;
        } catch (RuntimeException ignored) {
            return;
        }
        if (clip == null) return;
        ClipDescription description = clip.getDescription();
        if (PrivacyPolicy.isSensitiveClip(description)) return;
        if (!PrivacyPolicy.hasTextMime(description)) return;
        boolean changed = false;
        for (int i = clip.getItemCount() - 1; i >= 0; i--) {
            CharSequence value;
            try {
                value = clip.getItemAt(i).coerceToText(context);
            } catch (RuntimeException ignored) {
                continue;
            }
            String text = ClipboardLogic.normalizeText(value == null ? "" : value.toString());
            if (text == null) continue;
            changed |= remember(text, time != 0 ? time : copiedAt.getOrDefault(text, now));
        }
        if (changed) publish();
    }

    /** Returns whether that is news; copying a text again makes it last longer. */
    private boolean remember(String text, long time) {
        boolean moved = ClipboardLogic.mergeItem(history, text);
        Long previous = copiedAt.put(text, time);
        return moved || previous == null || previous != time;
    }

    private void dropExpired() {
        long now = clock.getAsLong();
        if (history.removeIf(text -> ClipboardLogic.isExpired(copiedAt.get(text), now))) publish();
    }

    private void publish() {
        copiedAt.keySet().retainAll(history);
        save();
        onChanged.run();
    }

    public void clearHistory() {
        // History-only: never touch the system clipboard here. Wiping the shared
        // clipboard from a keyboard key is surprising and destructive.
        // The clip still in there is remembered instead, so it does not return.
        ignoreCurrentClip();
        history.clear();
        publish();
    }

    private SharedPreferences prefs() {
        return context.getSharedPreferences(PrefsKeys.PREFERENCES, Context.MODE_PRIVATE);
    }

    private void save() {
        ClipboardRepository.save(history, copiedAt, prefs());
    }
}
