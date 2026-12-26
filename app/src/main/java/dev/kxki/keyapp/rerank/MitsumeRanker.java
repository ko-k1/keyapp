package dev.kxki.keyapp.rerank;

import android.content.Context;
import android.content.res.AssetFileDescriptor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import dev.kxki.keyapp.RetryDelay;
import dev.kxki.keyapp.WorkerThread;

/**
 * The language model of Mitsume v1 nano on a thread of its own. Where its
 * library is missing (x86 emulators) or does not load, Mozc's order stays;
 * loading is tried again after a while.
 */
public final class MitsumeRanker implements SentenceRanker {
    static final String ASSET = "ranker/ranker.lm";
    private static final int MAX_CONTEXT = 40;

    /** Of the process, like the native side they are compared with. */
    private static final AtomicInteger TICKETS = new AtomicInteger();

    private final Context context;
    private final BooleanSupplier isWanted;
    private final ExecutorService thread;
    private final RetryDelay retry;
    private volatile boolean isLoaded;
    private volatile boolean isClosed;
    /** Accessed only by the thread. */
    private long handle;

    /** @param isWanted the user's setting; asked before every request, so it applies at once */
    public MitsumeRanker(Context context, BooleanSupplier isWanted) {
        this(context, isWanted, WorkerThread.named("KeyApp-Ranker"), System::nanoTime);
    }

    MitsumeRanker(Context context, BooleanSupplier isWanted, ExecutorService thread,
            LongSupplier nanoTime) {
        this.context = context;
        this.isWanted = isWanted;
        this.thread = thread;
        this.retry = new RetryDelay(nanoTime);
    }

    @Override public void prepare() { if (isAvailable()) run(this::open); }

    @Override public boolean isAvailable() {
        return !isClosed && (isLoaded || retry.isOver()) && isWanted.getAsBoolean();
    }

    @Override public void rank(String before, List<Phrase> phrases, Consumer<int[]> answer) {
        int ticket = next();
        int[] request = request(before, phrases);
        run(() -> {
            if (TICKETS.get() != ticket || !open()) return;
            MitsumeModel.expect(TICKETS.get());
            byte[] choice = MitsumeModel.rank(handle, ticket, request);
            if (choice == null || choice.length != phrases.size()) return;
            int[] result = new int[choice.length];
            for (int i = 0; i < result.length; i++) result[i] = choice[i];
            answer.accept(result);
        });
    }

    @Override public void forget() {
        next();
        run(() -> { if (handle != 0) MitsumeModel.forget(handle); });
    }

    @Override public void close() {
        isClosed = true;
        next();
        run(() -> {
            if (handle != 0) MitsumeModel.close(handle);
            handle = 0;
        });
        thread.shutdown();
    }

    /** Makes whatever is being worked on stop. */
    private int next() {
        int ticket = TICKETS.incrementAndGet();
        if (isLoaded) MitsumeModel.expect(ticket);
        return ticket;
    }

    private void run(Runnable task) {
        try {
            thread.execute(task);
        } catch (RejectedExecutionException closed) {
            // Nobody is left to answer.
        }
    }

    private boolean open() {
        if (handle != 0) return true;
        if (isClosed || !retry.isOver()) return false;
        try (AssetFileDescriptor file = context.getAssets().openFd(ASSET)) {
            MitsumeModel.load();
            handle = MitsumeModel.open(file.getParcelFileDescriptor().getFd(),
                    file.getStartOffset(), file.getLength());
        } catch (IOException | LinkageError | RuntimeException unavailable) {
            handle = 0;
        }
        if (handle == 0) retry.onFailure(); else isLoaded = true;
        return handle != 0;
    }

    /** The layout that rank() in native/ranker.c describes. */
    static int[] request(String before, List<Phrase> phrases) {
        List<Integer> context = Phrase.characters(before);
        context = context.subList(Math.max(0, context.size() - MAX_CONTEXT), context.size());
        List<Integer> request = new ArrayList<>();
        request.add(context.size());
        request.addAll(context);
        request.add(phrases.size());
        for (Phrase phrase : phrases) {
            request.add(phrase.size());
            for (int i = 0; i < phrase.size(); i++) {
                List<Integer> option = Phrase.characters(phrase.option(i));
                request.add(phrase.cost(i));
                request.add(option.size());
                request.addAll(option);
            }
        }
        int[] result = new int[request.size()];
        for (int i = 0; i < result.length; i++) result[i] = request.get(i);
        return result;
    }
}
