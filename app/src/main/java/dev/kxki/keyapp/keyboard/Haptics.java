package dev.kxki.keyapp.keyboard;

import android.content.Context;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * Key haptics for the keyboard view. Never throws: feedback must not break
 * key handling.
 */
public final class Haptics {
    private static final long LONG_PRESS_MS = 30L;
    private static final long CURSOR_TICK_MS = 8L;
    private static final int CURSOR_TICK_AMPLITUDE = 80;

    private final View view;
    private boolean enabled = true;
    private Vibrator vibrator;
    private boolean vibratorResolved;

    public Haptics(View view) {
        this.view = view;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void tap() {
        perform(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    public void longPress() {
        vibrate(LONG_PRESS_MS, VibrationEffect.DEFAULT_AMPLITUDE);
    }

    public void cursorTick() {
        vibrate(CURSOR_TICK_MS, CURSOR_TICK_AMPLITUDE);
    }

    /**
     * Long-press and cursor ticks go through the Vibrator directly: some OEM
     * builds (notably Android 16) silently drop
     * {@link HapticFeedbackConstants#LONG_PRESS} from
     * {@link View#performHapticFeedback(int)} while normal key taps still work.
     */
    private void vibrate(long durationMs, int amplitude) {
        if (!enabled) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                Vibrator target = vibrator();
                if (target != null && target.hasVibrator()) {
                    // USAGE_HARDWARE_FEEDBACK is not muted by the system
                    // "Touch feedback" switch, but still follows its intensity.
                    target.vibrate(VibrationEffect.createOneShot(durationMs, amplitude),
                            VibrationAttributes.createForUsage(
                                    VibrationAttributes.USAGE_HARDWARE_FEEDBACK));
                    return;
                }
            } catch (RuntimeException ignored) {
                // Fall through to the framework effect.
            }
        } else {
            // Before Android 13 the flag still bypasses the system touch-feedback
            // switch, which is what silences raw vibrations on those releases.
            try {
                if (view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP,
                        HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)) {
                    return;
                }
            } catch (RuntimeException ignored) {
                // Fall through to the plain framework effect.
            }
        }
        perform(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void perform(int feedbackConstant) {
        if (!enabled) return;
        try {
            view.performHapticFeedback(feedbackConstant);
        } catch (RuntimeException ignored) {
            // Haptics must never break key handling.
        }
    }

    private Vibrator vibrator() {
        if (!vibratorResolved) {
            vibratorResolved = true;
            try {
                Context context = view.getContext();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    VibratorManager manager = (VibratorManager)
                            context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    vibrator = manager == null ? null : manager.getDefaultVibrator();
                } else {
                    vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
                }
            } catch (RuntimeException ignored) {
                vibrator = null;
            }
        }
        return vibrator;
    }
}
