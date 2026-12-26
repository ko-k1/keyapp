package dev.kxki.keyapp;

import java.util.function.LongSupplier;

/**
 * When to try again what has failed. Every failure doubles the wait, so that
 * one that passes is over soon and one that lasts costs next to nothing.
 */
public final class RetryDelay {
    static final long FIRST_NANOS = 2_000_000_000L;
    static final long LONGEST_NANOS = 60_000_000_000L;

    private final LongSupplier nanoTime;
    private long failedAt;
    /** 0 before the first failure. */
    private long waitNanos;

    /** @param nanoTime {@link System#nanoTime}, except in tests */
    public RetryDelay(LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
    }

    /** True as well before the first attempt. */
    public synchronized boolean isOver() {
        return waitNanos == 0 || nanoTime.getAsLong() - failedAt >= waitNanos;
    }

    public synchronized void onFailure() {
        failedAt = nanoTime.getAsLong();
        waitNanos = waitNanos == 0 ? FIRST_NANOS : Math.min(2 * waitNanos, LONGEST_NANOS);
    }
}
