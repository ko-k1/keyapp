package dev.kxki.keyapp.english;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import dev.kxki.keyapp.RetryDelay;
import dev.kxki.keyapp.WorkerThread;

/**
 * Runs {@link EnglishPredictor} off the main thread and owns what was learned.
 *
 * <p>Only the newest request matters: while one is computed, later ones replace
 * each other, so fast typing never builds up a queue. Any failure (missing or
 * damaged model, full disk) only means there are no suggestions for a while.
 */
public final class EnglishSuggester {
    public interface Listener {
        /** Main thread. {@code context} is the one passed to {@link #request}. */
        void onSuggestions(WordContext context, EnglishPredictor.Result result);
    }

    public static final int SHOWN = 3;
    private static final String TAG = "KeyApp";
    private static final String MODEL_ASSET = "english/en_US.model";
    private static final String LEARNED_FILE = "english-learned.tsv";
    /** Bumped by {@link #clearLearned}; every suggester then empties its copy. */
    private static final AtomicInteger CLEARED = new AtomicInteger();

    private static final class Request {
        final WordContext context;
        final boolean capitalize;
        final boolean personal;

        Request(WordContext context, boolean capitalize, boolean personal) {
            this.context = context;
            this.capitalize = capitalize;
            this.personal = personal;
        }
    }

    private final Callable<EnglishModel> source;
    private final File learnedFile;
    private final Listener listener;
    private final Executor worker;
    private final Executor main;
    private final RetryDelay retry;
    private final AtomicReference<Request> newest = new AtomicReference<>();
    /** Main thread: identifies the request whose answer may still be shown. */
    private Request awaited;

    // Accessed only by worker.
    private final PersonalLexicon personal = new PersonalLexicon();
    private EnglishPredictor predictor;
    private int clearedSeen = CLEARED.get();

    public EnglishSuggester(Context context, Listener listener) {
        this(() -> {
            try (InputStream in = context.getAssets().open(MODEL_ASSET)) {
                return EnglishModel.read(in);
            }
        }, learnedFile(context), listener, WorkerThread.named("KeyApp-English"),
                new Handler(Looper.getMainLooper())::post);
    }

    EnglishSuggester(Callable<EnglishModel> source, File learnedFile, Listener listener,
            Executor worker, Executor main) {
        this(source, learnedFile, listener, worker, main, System::nanoTime);
    }

    EnglishSuggester(Callable<EnglishModel> source, File learnedFile, Listener listener,
            Executor worker, Executor main, LongSupplier nanoTime) {
        this.source = source;
        this.learnedFile = learnedFile;
        this.listener = listener;
        this.worker = worker;
        this.main = main;
        this.retry = new RetryDelay(nanoTime);
    }

    /** Loads the model ahead of the first key. */
    public void warmUp() { run(this::open); }

    /**
     * Asks for suggestions; the listener hears back only about the newest request.
     *
     * @param personal whether learned words may be shown (never in private mode)
     */
    public void request(WordContext context, boolean capitalize, boolean personal) {
        Request request = new Request(context, capitalize, personal);
        awaited = request;
        if (newest.getAndSet(request) == null) run(this::answerNewest);
    }

    /** Drops the answer to any earlier request. */
    public void cancel() { awaited = null; }

    /**
     * Records a word the user finished. The caller checks that learning is allowed.
     * A typo is not recorded, however often it is made: it would soon count as a
     * word and never be corrected again. Only {@link #trust} can overrule that.
     */
    public void learn(String previous, String word) {
        run(() -> {
            if (!open()) return;
            if (!predictor.isKnown(word, personal) && isTypo(previous, word)) return;
            personal.learn(canonical(previous), canonical(word));
        });
    }

    /** The user insisted on this spelling: treat it as a word from now on. */
    public void trust(String word) {
        run(() -> {
            if (!open()) return;
            for (int i = personal.count(word); i < PersonalLexicon.TRUSTED_USES; i++) {
                personal.learn(null, word);
            }
        });
    }

    /** Writes newly learned words to disk. */
    public void save() { run(this::write); }

    /** Saves and ends the worker; every later call does nothing. */
    public void close() {
        cancel();
        save();
        if (worker instanceof ExecutorService) ((ExecutorService) worker).shutdown();
    }

    private void run(Runnable step) {
        try {
            worker.execute(step);
        } catch (RejectedExecutionException closed) {
            // The keyboard is going away; close() has saved already.
        }
    }

    /** Forgets everything learned, in this process and on disk. */
    public static boolean clearLearned(Context context) {
        return clearLearned(learnedFile(context));
    }

    static boolean clearLearned(File file) {
        // Waits for a save that has begun, which would bring the words back.
        synchronized (CLEARED) {
            CLEARED.incrementAndGet();
            boolean copyIsGone = delete(aside(file));
            return delete(file) && copyIsGone;
        }
    }

    private static boolean delete(File file) { return !file.exists() || file.delete(); }

    /** Where the words are written first: a kill halfway must not lose the previous ones. */
    private static File aside(File file) { return new File(file.getPath() + ".new"); }

    private static File learnedFile(Context context) {
        return new File(context.getFilesDir(), LEARNED_FILE);
    }

    // ------------------------------------------------------------------ worker

    private void answerNewest() {
        Request request = newest.getAndSet(null);
        if (request == null) return;
        EnglishPredictor.Result result = EnglishPredictor.Result.EMPTY;
        if (open()) {
            try {
                WordContext context = request.context;
                result = predictor.predict(context.typed, context.older, context.newer,
                        request.capitalize, request.personal ? personal : null, SHOWN);
            } catch (RuntimeException unexpected) {
                Log.w(TAG, "English suggestion failed", unexpected);
            }
        }
        EnglishPredictor.Result answer = result;
        main.execute(() -> {
            if (awaited == request) listener.onSuggestions(request.context, answer);
        });
    }

    /** Loads model and learned words once; also applies a pending clear. */
    private boolean open() {
        if (predictor == null && retry.isOver()) {
            try {
                predictor = new EnglishPredictor(source.call());
            } catch (Exception | LinkageError unavailable) {
                Log.w(TAG, "English suggestions are unavailable", unavailable);
                retry.onFailure();
            }
            if (predictor != null) read();
        }
        int cleared = CLEARED.get();
        if (cleared != clearedSeen) {
            clearedSeen = cleared;
            personal.clear();
        }
        return predictor != null;
    }

    /** The dictionary's spelling, so "The" at a sentence start counts as "the". */
    private String canonical(String word) {
        return word == null ? null : predictor.canonical(word);
    }

    private boolean isTypo(String previous, String word) {
        return predictor.predict(word, null, previous, false, null, 1).correction != null;
    }

    private void read() {
        if (!learnedFile.exists()) return;
        try (Reader in = new InputStreamReader(
                new FileInputStream(learnedFile), StandardCharsets.UTF_8)) {
            personal.load(in);
        } catch (IOException unreadable) {
            Log.w(TAG, "Learned words could not be read", unreadable);
        }
    }

    private void write() {
        synchronized (CLEARED) {
            if (predictor != null && open() && personal.isChanged()) replaceLearnedFile();
        }
    }

    private void replaceLearnedFile() {
        File next = aside(learnedFile);
        try {
            try (Writer out = new OutputStreamWriter(
                    new FileOutputStream(next), StandardCharsets.UTF_8)) {
                personal.save(out);
            }
            if (!next.renameTo(learnedFile)) throw new IOException("Could not replace " + learnedFile);
            personal.markSaved();
        } catch (IOException unwritable) {
            Log.w(TAG, "Learned words could not be saved", unwritable);
            delete(next);
        }
    }
}
