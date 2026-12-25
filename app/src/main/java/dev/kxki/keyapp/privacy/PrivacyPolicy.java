package dev.kxki.keyapp.privacy;

import android.content.ClipDescription;
import android.view.inputmethod.EditorInfo;

import dev.kxki.keyapp.keyboard.EditorProfile;

/** Centralizes private-mode and clipboard-sensitivity decisions. */
public final class PrivacyPolicy {
    private PrivacyPolicy() {}

    public static boolean isSensitiveClip(ClipDescription description) {
        if (description == null || description.getExtras() == null) return false;
        return description.getExtras().getBoolean(ClipDescription.EXTRA_IS_SENSITIVE);
    }

    public static boolean hasTextMime(ClipDescription description) {
        if (description == null) return true;
        if (description.getMimeTypeCount() == 0) return true;
        return description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                || description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
                || description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST);
    }

    public static boolean isSensitive(EditorInfo info) {
        if (info == null) return false;
        return isSensitive(info.inputType, info.imeOptions);
    }

    /** Pure input-type check without Android objects, so it stays unit-testable. */
    public static boolean isSensitive(int inputType, int imeOptions) {
        if ((imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return true;
        return EditorProfile.classify(inputType) == EditorProfile.Kind.PASSWORD;
    }
}
