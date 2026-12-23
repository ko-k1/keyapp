package dev.kxki.keyapp.ime;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage;

/** Byte-oriented Mozc session handler behind the IME controller. */
public interface ImeTransport {
    boolean open();
    boolean isAvailable();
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
