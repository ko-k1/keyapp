package dev.kxki.keyapp.rerank;

/** native/ranker.c. All calls but {@link #expect} belong to one thread. */
final class MitsumeModel {
    private MitsumeModel() {}

    static void load() { System.loadLibrary("ranker"); }

    /** @return a handle, or 0 when the file is no such model */
    static native long open(int descriptor, long offset, long length);

    /** Work for any request but this one stops soon. */
    static native void expect(int ticket);

    /** @return the chosen option of each phrase, or null without an answer */
    static native byte[] rank(long handle, int ticket, int[] request);

    static native void forget(long handle);

    static native void close(long handle);
}
