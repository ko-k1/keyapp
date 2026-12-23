package dev.kxki.keyapp.onboarding;

import android.content.Context;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only IME enablement/selection checks for the setup flow.
 *
 * <p>Kept separate from the activity so the id-matching rules stay unit-testable
 * via {@link #isEnabledInList} / {@link #isSelected} without a device.
 */
public final class ImeStatus {
    private ImeStatus() {}

    static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }

    public static boolean isEnabledInList(List<String> enabledIds, String imeId) {
        return !isEmpty(imeId) && enabledIds.contains(imeId);
    }

    public static boolean isSelected(String selectedMethod, String imeId) {
        return !isEmpty(selectedMethod)
                && !isEmpty(imeId)
                && selectedMethod.startsWith(imeId);
    }

    public static String imeId(Context context) {
        return context.getPackageName() + "/.KeyAppImeService";
    }

    public static boolean isEnabled(Context context) {
        return isEnabledInList(enabledIds(context), imeId(context));
    }

    public static boolean isSelected(Context context) {
        String selected = Settings.Secure.getString(
                context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return isSelected(selected, imeId(context));
    }

    /**
     * Ids of the enabled keyboards. Asks the manager: reading the
     * ENABLED_INPUT_METHODS setting throws a SecurityException for apps that
     * target Android 14 or later.
     */
    private static List<String> enabledIds(Context context) {
        List<String> ids = new ArrayList<>();
        InputMethodManager manager =
                (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager == null) return ids;
        for (InputMethodInfo info : manager.getEnabledInputMethodList()) ids.add(info.getId());
        return ids;
    }
}
