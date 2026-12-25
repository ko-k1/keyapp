package dev.kxki.keyapp.mozc;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Properties;

/** Installs and verifies bundled Mozc data assets into private storage. */
public final class MozcAssetInstaller {
    public static final String REVISION = "e5f1494923a0a624d01f19c50d57bbdfa03ea5ba";
    static final String MANIFEST = "mozc/manifest.properties";
    static final String DATA = "mozc/mozc.data";
    /** Records the hash already verified for an installed file's size/mtime. */
    static final String STAMP = "mozc.data.verified";

    private MozcAssetInstaller() {}

    public static final class InstalledAssets {
        public final File data;
        public final File profile;
        public final String expectedVersion;

        InstalledAssets(File data, File profile, String expectedVersion) {
            this.data = data;
            this.profile = profile;
            this.expectedVersion = expectedVersion;
        }

        /** Mozc could not read the data: the next {@link #install} verifies it again. */
        void distrust() { new File(data.getParentFile(), STAMP).delete(); }
    }

    /** Synchronized: the IME and settings screen may install concurrently in one process. */
    public static synchronized InstalledAssets install(Context context) throws IOException {
        AssetManager manager = context.getAssets();
        Properties properties = loadManifest(manager);
        if (!REVISION.equals(properties.getProperty("mozc.revision"))) {
            throw new IOException("Unexpected Mozc revision");
        }
        if (!namesData(properties)) {
            throw new IOException("Mozc prebuilts have not been installed");
        }
        String expectedHash = dataHash(properties);
        String expectedVersion = dataVersion(properties);

        File root = new File(context.getNoBackupFilesDir(), "mozc");
        File profile = new File(root, "profile");
        if ((!root.isDirectory() && !root.mkdirs()) || (!profile.isDirectory() && !profile.mkdirs())) {
            throw new IOException("Cannot create Mozc private storage");
        }
        File data = new File(root, "mozc.data");
        File stamp = new File(root, STAMP);
        // Hashing ~27 MB on every process start delays the first keystroke;
        // trust a previous verification while the file is unchanged.
        if (data.isFile() && stampMatches(stamp, data, expectedHash)) {
            return new InstalledAssets(data, profile, expectedVersion);
        }
        deleteStaleTemporaries(root);
        if (!data.isFile() || !expectedHash.equals(sha256(data))) {
            stamp.delete();
            File temporary = File.createTempFile("mozc", ".data", root);
            try {
                try (InputStream input = new BufferedInputStream(manager.open(DATA));
                     FileOutputStream fileOutput = new FileOutputStream(temporary);
                     BufferedOutputStream output = new BufferedOutputStream(fileOutput)) {
                    byte[] buffer = new byte[64 * 1024];
                    for (int read; (read = input.read(buffer)) != -1; ) output.write(buffer, 0, read);
                    output.flush();
                    fileOutput.getFD().sync();
                }
                if (!expectedHash.equals(sha256(temporary))) {
                    throw new IOException("Mozc data hash mismatch");
                }
                Files.move(temporary.toPath(), data.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                if (temporary.exists()) temporary.delete();
            }
        }
        writeStamp(stamp, data, expectedHash);
        return new InstalledAssets(data, profile, expectedVersion);
    }

    public static String bundledAssetStatus(Context context) {
        try {
            Properties properties = loadManifest(context.getAssets());
            if (!namesData(properties)) return "Mozc assets not installed";
            try (InputStream ignored = context.getAssets().open(DATA)) {
                return "Offline Mozc data " + dataVersion(properties);
            }
        } catch (IOException exception) {
            return "Mozc assets not installed";
        }
    }

    static String stampLine(File data, String hash) {
        return hash + " " + data.length() + " " + data.lastModified();
    }

    static boolean stampMatches(File stamp, File data, String expectedHash) {
        if (!stamp.isFile() || stamp.length() > 256) return false;
        try {
            String line = new String(Files.readAllBytes(stamp.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8).trim();
            return line.equals(stampLine(data, expectedHash));
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private static void writeStamp(File stamp, File data, String hash) {
        try {
            Files.write(stamp.toPath(),
                    stampLine(data, hash).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ignored) {
            // Only an optimization: the next start verifies by hashing again.
        }
    }

    /** Copies interrupted by a process kill leave ~27 MB temp files behind. */
    private static void deleteStaleTemporaries(File root) {
        File[] leftovers = root.listFiles((dir, name) ->
                name.startsWith("mozc") && name.endsWith(".data") && !name.equals("mozc.data"));
        if (leftovers == null) return;
        for (File leftover : leftovers) leftover.delete();
    }

    static Properties loadManifest(AssetManager manager) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = manager.open(MANIFEST)) { properties.load(input); }
        return properties;
    }

    /** False in a checkout where the data was never built. */
    private static boolean namesData(Properties manifest) {
        return dataHash(manifest).matches("[0-9a-f]{64}") && !dataVersion(manifest).isEmpty();
    }

    private static String dataHash(Properties manifest) {
        return manifest.getProperty("data.sha256", "").toLowerCase(Locale.ROOT);
    }

    private static String dataVersion(Properties manifest) {
        return manifest.getProperty("data.version", "");
    }

    static String sha256(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            for (int read; (read = input.read(buffer)) != -1; ) digest.update(buffer, 0, read);
        }
        StringBuilder result = new StringBuilder(64);
        for (byte value : digest.digest()) {
            result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        }
        return result.toString();
    }
}
