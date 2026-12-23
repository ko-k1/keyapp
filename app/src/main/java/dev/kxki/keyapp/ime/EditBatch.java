package dev.kxki.keyapp.ime;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Edits produced by one engine step, delivered to the editor together.
 *
 * <p>The editor then redraws once per key instead of once per edit. Composing
 * text that is replaced within the same step is never sent, and only the last
 * candidate state reaches the keyboard.
 */
public final class EditBatch {
    private final List<Runnable> edits = new ArrayList<>(4);
    private boolean endsWithComposing;
    private ImeState state;

    public void add(Runnable edit) {
        edits.add(edit);
        endsWithComposing = false;
    }

    public void addComposing(Runnable edit) {
        if (endsWithComposing) edits.remove(edits.size() - 1);
        edits.add(edit);
        endsWithComposing = true;
    }

    public void setState(ImeState next) { state = next; }

    /** @param current false once a newer editor or composition took over */
    public void deliver(ImeListener listener, long token, BooleanSupplier current) {
        if (!current.getAsBoolean()) return;
        if (!edits.isEmpty()) {
            listener.onEdits(token, () -> {
                for (Runnable edit : edits) if (current.getAsBoolean()) edit.run();
            });
        }
        if (state != null && current.getAsBoolean()) listener.onState(token, state);
    }
}
