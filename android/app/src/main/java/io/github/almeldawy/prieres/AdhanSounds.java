package io.github.almeldawy.prieres;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.util.Base64;

import java.io.File;
import java.io.FileOutputStream;

/** Sons d'adhân choisis par l'utilisateur (adhân principal et adhân du Fajr). */
final class AdhanSounds {

    private AdhanSounds() {}

    static File file(Context c, String which) {
        String w = "fajr".equals(which) ? "fajr" : "main";
        return new File(c.getFilesDir(), "adhan_" + w + ".audio");
    }

    /** Enregistre le fichier ; refuse ce qui n'est pas un son lisible. */
    static boolean save(Context c, String which, String base64) {
        File tmp = new File(c.getFilesDir(), "adhan_tmp.audio");
        try {
            byte[] data = Base64.decode(base64, Base64.DEFAULT);
            if (data.length == 0 || data.length > 15 * 1024 * 1024) return false;
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data);
            }
            if (!isPlayable(tmp)) {
                tmp.delete();
                return false;
            }
            File dest = file(c, which);
            if (dest.exists()) dest.delete();
            return tmp.renameTo(dest);
        } catch (Exception e) {
            tmp.delete();
            return false;
        }
    }

    static void clear(Context c, String which) {
        File f = file(c, which);
        if (f.exists()) f.delete();
    }

    /** Fichier à jouer pour cette prière, ou null pour l'adhân par défaut de l'application. */
    static File forPrayer(Context c, String key) {
        if ("Fajr".equals(key)) {
            File fajr = file(c, "fajr");
            if (fajr.exists()) return fajr;
        }
        File main = file(c, "main");
        return main.exists() ? main : null;
    }

    private static boolean isPlayable(File f) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d != null && Long.parseLong(d) > 0;
        } catch (Exception e) {
            return false;
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }
}
