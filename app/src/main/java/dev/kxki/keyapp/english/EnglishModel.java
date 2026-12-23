package dev.kxki.keyapp.english;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.text.Normalizer;
import java.util.Arrays;

/**
 * Read-only English lexicon: a letter trie with word probabilities plus the
 * words that usually follow one or two others. Built by
 * {@code scripts/build-english-model.py}, which documents the file layout.
 *
 * <p>Nodes are numbered breadth-first, so the children of node n are the range
 * [firstChild(n), firstChild(n + 1)) and a word is identified by its last node.
 * JVM-pure and immutable: safe to share between threads.
 */
public final class EnglishModel {
    /** Root of the trie; as a context it means "start of a sentence". */
    public static final int ROOT = 0;
    public static final int UNKNOWN = -1;

    private static final int MAGIC = 0x4b41454e; // KAEN
    private static final int VERSION = 1;
    private static final int BLOCKED = 0x80;

    private final float step;
    private final char[] alphabet;
    private final char[] foldedAlphabet;
    private final byte[] symbols;
    private final byte[] probabilities;
    /** Highest probability at or below each node: an upper bound for search. */
    private final byte[] best;
    private final byte[] childCounts;
    private final int[] firstChild;
    final Followers pairs;
    final Followers triples;

    private EnglishModel(ByteBuffer in) throws IOException {
        if (in.getInt() != MAGIC || in.getShort() != VERSION) {
            throw new IOException("Not an English model");
        }
        step = in.getFloat();
        alphabet = new char[in.getShort()];
        int nodes = in.getInt();
        int[] sizes = {in.getInt(), in.getInt(), in.getInt(), in.getInt()};
        foldedAlphabet = new char[alphabet.length];
        for (int i = 0; i < alphabet.length; i++) {
            alphabet[i] = in.getChar();
            foldedAlphabet[i] = fold(alphabet[i]);
        }
        symbols = bytes(in, nodes);
        probabilities = bytes(in, nodes);
        childCounts = bytes(in, nodes);
        firstChild = new int[nodes + 1];
        firstChild[0] = 1;
        for (int i = 0; i < nodes; i++) {
            firstChild[i + 1] = firstChild[i] + (childCounts[i] & ~BLOCKED & 0xff);
        }
        if (firstChild[nodes] != nodes) throw new IOException("Damaged English model");
        best = probabilities.clone();
        // Children come after their parent, so one backward pass is enough.
        for (int parent = nodes - 1; parent >= 0; parent--) {
            if (isBlocked(parent)) best[parent] = 0;
            int highest = best[parent] & 0xff;
            for (int child = firstChild[parent]; child < firstChild[parent + 1]; child++) {
                highest = Math.max(highest, best[child] & 0xff);
            }
            best[parent] = (byte) highest;
        }
        pairs = new Followers(in, sizes[0], sizes[1], false, step);
        triples = new Followers(in, sizes[2], sizes[3], true, step);
    }

    public static EnglishModel read(InputStream source) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 21);
        byte[] buffer = new byte[1 << 16];
        for (int count = source.read(buffer); count > 0; count = source.read(buffer)) {
            out.write(buffer, 0, count);
        }
        try {
            return new EnglishModel(ByteBuffer.wrap(out.toByteArray()));
        } catch (RuntimeException damaged) {
            throw new IOException("Damaged English model", damaged);
        }
    }

    int firstChild(int node) { return firstChild[node]; }

    /** Lower-case, accent-free form of the letter leading to {@code node}. */
    char folded(int node) { return foldedAlphabet[symbols[node]]; }

    boolean isWord(int node) { return probabilities[node] != 0; }

    /** Real words that must never be offered (but are not typos either). */
    boolean isBlocked(int node) { return (childCounts[node] & BLOCKED) != 0; }

    /** Log probability of the word ending at {@code node}. */
    float logProbability(int node) { return ((probabilities[node] & 0xff) - 255) * step; }

    /** Highest log probability of any offerable word at or below {@code node}. */
    float bestBelow(int node) { return ((best[node] & 0xff) - 255) * step; }

    boolean leadsNowhere(int node) { return best[node] == 0; }

    /** Node of the exact spelling, or {@link #UNKNOWN}. */
    public int find(CharSequence word) {
        int node = ROOT;
        for (int i = 0; i < word.length(); i++) {
            char wanted = word.charAt(i);
            int next = UNKNOWN;
            for (int child = firstChild[node]; child < firstChild[node + 1]; child++) {
                if (alphabet[symbols[child]] == wanted) {
                    next = child;
                    break;
                }
            }
            if (next == UNKNOWN) return UNKNOWN;
            node = next;
        }
        return node != ROOT && isWord(node) ? node : UNKNOWN;
    }

    /** Node of a word as typed in running text: "The" finds "the", "tom" finds "Tom". */
    public int findAnyCase(String word) {
        int exact = find(word);
        if (exact != UNKNOWN || word.isEmpty()) return exact;
        String lower = word.toLowerCase(java.util.Locale.ROOT);
        int found = find(lower);
        return found != UNKNOWN ? found
                : find(Character.toUpperCase(lower.charAt(0)) + lower.substring(1));
    }

    /** Spelling of the word ending at {@code node}. */
    public String word(int node) {
        StringBuilder reversed = new StringBuilder();
        for (int at = node; at != ROOT; at = parent(at)) reversed.append(alphabet[symbols[at]]);
        return reversed.reverse().toString();
    }

    /** The last node whose children start at or before {@code node} owns it. */
    private int parent(int node) {
        int low = 0;
        int high = firstChild.length - 2;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (firstChild[middle] <= node) low = middle; else high = middle - 1;
        }
        return low;
    }

    /** Lower-cases and strips accents so "Café" can be typed as "cafe". */
    static char fold(char value) {
        char lower = Character.toLowerCase(value);
        if (lower == '\u2019') return '\'';
        if (lower < 0x80) return lower;
        return Normalizer.normalize(String.valueOf(lower), Normalizer.Form.NFD).charAt(0);
    }

    static String fold(CharSequence value) {
        char[] out = new char[value.length()];
        for (int i = 0; i < out.length; i++) out[i] = fold(value.charAt(i));
        return new String(out);
    }

    private static byte[] bytes(ByteBuffer in, int count) {
        byte[] out = new byte[count];
        in.get(out);
        return out;
    }

    /** Sorted contexts, each with its likeliest next words. */
    static final class Followers {
        private final long[] contexts;
        private final int[] starts;
        final int[] nodes;
        final float[] chances;

        Followers(ByteBuffer in, int contextCount, int entryCount, boolean twoWords, float step) {
            contexts = new long[contextCount];
            for (int part = twoWords ? 0 : 1; part < 2; part++) {
                for (int i = 0; i < contextCount; i++) {
                    contexts[i] = contexts[i] << 32 | in.getInt();
                }
            }
            starts = new int[contextCount + 1];
            for (int i = 0; i < contextCount; i++) starts[i + 1] = starts[i] + (in.get() & 0xff);
            nodes = new int[entryCount];
            for (int i = 0; i < entryCount; i++) nodes[i] = in.getInt();
            chances = new float[entryCount];
            for (int i = 0; i < entryCount; i++) {
                chances[i] = (float) Math.exp(((in.get() & 0xff) - 255) * step);
            }
        }

        /** Row of a context, or a negative value when nothing is known about it. */
        int row(int older, int newer) {
            return Arrays.binarySearch(contexts, (long) older << 32 | newer);
        }

        int start(int row) { return starts[row]; }

        int end(int row) { return starts[row + 1]; }
    }
}
