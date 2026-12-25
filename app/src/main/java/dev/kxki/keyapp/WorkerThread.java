package dev.kxki.keyapp;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Threads for work that must not hold up typing. */
public final class WorkerThread {
    private WorkerThread() {}

    /** One thread that does its work in order and does not keep the process alive. */
    public static ExecutorService named(String name) {
        return Executors.newSingleThreadExecutor(work -> {
            Thread thread = new Thread(work, name);
            thread.setDaemon(true);
            return thread;
        });
    }
}
