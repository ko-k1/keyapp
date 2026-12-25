package dev.kxki.keyapp.ime;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage;

/** Byte-oriented Mozc session handler behind the IME controller. */
public interface ImeTransport {
    /**
     * Makes the engine available, also after a failure. Only this does: a
     * session from before the failure must not be used any more.
     */
    boolean open();
    boolean isAvailable();
    /** @return null when the engine is not available or fails, which ends its availability */
    ProtoCommands.Command evaluate(ProtoCommands.Command command);
    boolean clearLearning();
    /**
     * Replaces the file the engine reads the user's words from. The engine
     * takes it up with the next reload command.
     *
     * @return false when it could not be written; the old words stay then
     */
    boolean writeUserDictionary(UserDictionaryStorage dictionary);
    String error();
}
