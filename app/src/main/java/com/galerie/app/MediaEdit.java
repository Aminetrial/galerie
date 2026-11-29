package com.galerie.app;

import android.content.Context;
import android.media.MediaScannerConnection;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Fin commune du rognage et de la coupe : copie ou remplacement de l'original, puis mise à jour de la bibliothèque. */
public final class MediaEdit {
    private MediaEdit() { }

    /** Réglage « Rogner et couper » : 0 = demander à chaque fois, 1 = toujours une copie, 2 = toujours remplacer l'original. */
    public static int saveMode(Context c) {
        return c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getInt("edit_save", 0);
    }

    public static String saveModeName(int m) {
        return m == 1 ? "Toujours une copie" : m == 2 ? "Toujours remplacer l'original" : "Demander à chaque fois";
    }

    /** Fichier temporaire caché, dans le même dossier que l'original (le renommage final est alors instantané). */
    public static File tempFor(File src, String ext) {
        File dir = src.getParentFile();
        return new File(dir, ".galerie-edit-" + System.currentTimeMillis() + "." + ext);
    }

    /**
     * Range le résultat. Copie : « nom_suffixe.ext ». Remplacement : l'original va à la corbeille
     * (restaurable 30 jours) et le résultat prend sa place.
     * À appeler hors du fil principal. Renvoie le fichier final, ou null en cas d'échec.
     */
    public static File finish(Context c, File tmp, File src, String ext, String suffix, boolean replace) {
        File dir = src.getParentFile();
        String name = src.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String srcExt = dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        File dst;
        if (replace) {
            if (!Trash.moveToTrash(src)) {
                tmp.delete();
                return null;
            }
            dst = srcExt.equals(ext.toLowerCase(Locale.ROOT)) ? src : FileUtil.uniqueFile(dir, base + "." + ext);
        } else {
            dst = FileUtil.uniqueFile(dir, base + suffix + "." + ext);
        }
        if (!tmp.renameTo(dst) && !FileUtil.copyThenDelete(tmp, dst)) {
            tmp.delete();
            return null;
        }
        MediaRepo repo = MediaRepo.get();
        if (replace) {
            repo.staleThumbs.add(src.getAbsolutePath());
            Favorites.rename(src.getAbsolutePath(), dst.getAbsolutePath());
        }
        notifyLibrary(c, replace ? new String[]{src.getAbsolutePath(), dst.getAbsolutePath()}
                : new String[]{dst.getAbsolutePath()});
        repo.loaded = false;
        repo.dirty = true;
        return dst;
    }

    /** Attend (3 s au plus) que l'index Android connaisse le nouveau fichier. */
    private static void notifyLibrary(Context c, String[] paths) {
        final CountDownLatch latch = new CountDownLatch(paths.length);
        try {
            MediaScannerConnection.scanFile(c.getApplicationContext(), paths, null,
                    (p, u) -> latch.countDown());
            latch.await(3, TimeUnit.SECONDS);
        } catch (Throwable ignored) { }
    }

    public static String twoDigits(long v) {
        return v < 10 ? "0" + v : Long.toString(v);
    }

    /** 83500 ms -> « 1:23,5 » ; au-delà d'une heure « 1:02:03,5 ». */
    public static String time(long ms) {
        if (ms < 0) ms = 0;
        long tenth = (ms / 100) % 10;
        long s = ms / 1000;
        long h = s / 3600, m = (s / 60) % 60, sec = s % 60;
        String t = h > 0 ? h + ":" + twoDigits(m) + ":" + twoDigits(sec) : m + ":" + twoDigits(sec);
        return t + "," + tenth;
    }
}
