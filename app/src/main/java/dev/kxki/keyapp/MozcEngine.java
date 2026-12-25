package dev.kxki.keyapp;

import android.content.Context;

import com.google.protobuf.InvalidProtocolBufferException;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage;

import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.ime.SessionManager;
import dev.kxki.keyapp.mozc.MozcAssetInstaller;
import dev.kxki.keyapp.mozc.NativeMozc;
import dev.kxki.keyapp.mozc.UserDictionaryFile;

import java.io.File;
import java.io.IOException;
import java.util.function.LongSupplier;

/**
 * Thin checked wrapper around Mozc's byte-oriented session handler.
 *
 * <p>A set-up that failed is tried again after a while, and after a failed
 * command the engine can be opened again at once. Only a damaged data file has
 * to wait for the next process, see {@link NativeMozc}.
 */
final class MozcEngine implements ImeTransport {
    static final String REVISION = MozcAssetInstaller.REVISION;
    /** The wait after the first failed set-up; every further failure doubles it. */
    static final long FIRST_WAIT_NANOS = 2_000_000_000L;
    static final long LONGEST_WAIT_NANOS = 60_000_000_000L;

    /** {@link NativeMozc}, or what stands for it in a test. */
    interface Mozc {
        /** @return the directory of Mozc's profile */
        File start() throws IOException;
        byte[] evaluate(byte[] command);
    }

    private final Mozc mozc;
    private final LongSupplier nanoTime;
    private boolean available;
    private String error = "Mozc has not been initialized";
    /** Null until the set-up has succeeded, which is needed only once. */
    private UserDictionaryFile userDictionary;
    private long failedAt;
    /** 0 before the first failure. */
    private long waitNanos;

    MozcEngine(Context context) {
        this(new Mozc() {
            private final Context application = context.getApplicationContext();

            @Override public File start() throws IOException {
                return NativeMozc.start(application);
            }

            @Override public byte[] evaluate(byte[] command) {
                return NativeMozc.evaluate(command);
            }
        }, System::nanoTime);
    }

    MozcEngine(Mozc mozc, LongSupplier nanoTime) {
        this.mozc = mozc;
        this.nanoTime = nanoTime;
    }

    @Override public synchronized boolean open() {
        if (!available && (userDictionary != null || setUp())) {
            available = true;
            error = "";
        }
        return available;
    }

    /**
     * At worst this copies 27 MB while keys are waiting. The controller asks at
     * every key, so a failure that lasts must not cost that each time.
     */
    private boolean setUp() {
        if (waitNanos != 0 && nanoTime.getAsLong() - failedAt < waitNanos) return false;
        try {
            userDictionary = new UserDictionaryFile(mozc.start());
            return true;
        } catch (IOException | LinkageError | RuntimeException exception) {
            error = describe(exception);
            failedAt = nanoTime.getAsLong();
            waitNanos = waitNanos == 0
                    ? FIRST_WAIT_NANOS : Math.min(2 * waitNanos, LONGEST_WAIT_NANOS);
            return false;
        }
    }

    private static String describe(Throwable failure) {
        return failure.getMessage() == null
                ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    @Override public boolean isAvailable() { return available; }
    @Override public String error() { return error; }

    @Override public ProtoCommands.Command evaluate(ProtoCommands.Command command) {
        if (!available) return null;
        try {
            return ProtoCommands.Command.parseFrom(mozc.evaluate(command.toByteArray()));
        } catch (InvalidProtocolBufferException | LinkageError | RuntimeException exception) {
            available = false;
            error = describe(exception);
            return null;
        }
    }

    @Override public boolean clearLearning() {
        if (!open()) return false;
        return globalCommand(ProtoCommands.Input.CommandType.CLEAR_USER_HISTORY)
                && globalCommand(ProtoCommands.Input.CommandType.CLEAR_USER_PREDICTION)
                && globalCommand(ProtoCommands.Input.CommandType.SYNC_DATA);
    }

    @Override public boolean writeUserDictionary(UserDictionaryStorage dictionary) {
        return available && userDictionary.replace(dictionary.toByteArray());
    }

    static boolean clearLearning(Context context) { return new MozcEngine(context).clearLearning(); }

    static String bundledAssetStatus(Context context) {
        return MozcAssetInstaller.bundledAssetStatus(context);
    }

    private boolean globalCommand(ProtoCommands.Input.CommandType type) {
        ProtoCommands.Command command = ProtoCommands.Command.newBuilder()
                .setInput(ProtoCommands.Input.newBuilder().setType(type))
                .build();
        ProtoCommands.Command result = evaluate(command);
        return SessionManager.succeeded(result);
    }
}
