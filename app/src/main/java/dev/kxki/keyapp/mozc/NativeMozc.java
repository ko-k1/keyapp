package dev.kxki.keyapp.mozc;

import android.content.Context;

import com.google.android.apps.inputmethod.libs.mozc.session.MozcJni;

import java.io.File;
import java.io.IOException;

/**
 * Mozc's native part. There is one for the whole process, which the keyboard
 * and the settings screen (clear learning) share.
 *
 * <p>It takes its data file only once. Given a damaged one it starts with an
 * empty dictionary, and starting it again with a good file changes nothing.
 */
public final class NativeMozc {
    // Guarded by the class.
    private static String version;
    private static boolean isDamaged;

    private NativeMozc() {}

    /**
     * Installs the data and starts Mozc, unless that is done already. After a
     * failure it can be called again.
     *
     * @return the directory of Mozc's profile
     */
    public static synchronized File start(Context context) throws IOException {
        if (isDamaged) throw damaged();
        MozcAssetInstaller.InstalledAssets assets = MozcAssetInstaller.install(context);
        if (version == null) {
            MozcJni.load();
            if (!MozcJni.onPostLoad(assets.profile.getAbsolutePath(),
                    assets.data.getAbsolutePath())) {
                throw new IOException("Mozc native initialization failed");
            }
            version = MozcJni.getDataVersion();
        }
        if (!assets.expectedVersion.equals(version)) {
            isDamaged = true;
            assets.distrust(); // the next process installs the file again
            throw damaged();
        }
        return assets.profile;
    }

    private static IOException damaged() {
        return new IOException("Mozc data version mismatch: " + version);
    }

    public static synchronized String version() { return version; }

    public static synchronized byte[] evaluate(byte[] command) {
        return MozcJni.evalCommand(command);
    }
}
