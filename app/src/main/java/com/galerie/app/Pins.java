package com.galerie.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Dossiers épinglés : toujours en haut de la liste des dossiers, dans l'ordre où on les a épinglés. */
public final class Pins {
    private Pins() { }

    private static final String KEY = "pinned_dirs";
    private static List<String> cache;

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("galerie", Context.MODE_PRIVATE);
    }

    public static synchronized List<String> list(Context c) {
        if (cache == null) {
            cache = new ArrayList<>();
            String s = p(c).getString(KEY, "");
            for (String x : s.split("\n")) if (!x.isEmpty()) cache.add(x);
        }
        return cache;
    }

    private static void save(Context c) {
        StringBuilder sb = new StringBuilder();
        for (String x : cache) sb.append(x).append('\n');
        p(c).edit().putString(KEY, sb.toString()).apply();
    }

    public static synchronized boolean is(Context c, String dir) {
        return list(c).contains(dir);
    }

    /** Renvoie true si le dossier est maintenant épinglé. */
    public static synchronized boolean toggle(Context c, String dir) {
        List<String> l = list(c);
        boolean now;
        if (l.remove(dir)) now = false;
        else { l.add(dir); now = true; }
        save(c);
        return now;
    }

    /** Un dossier a été renommé ou déplacé (newDir == null : supprimé) ; ses sous-dossiers épinglés suivent. */
    public static synchronized void moved(Context c, String oldDir, String newDir) {
        AlbumGroups.moved(c, oldDir, newDir);   // un dossier renommé / supprimé suit aussi son groupe
        List<String> l = list(c);
        boolean changed = false;
        for (int i = l.size() - 1; i >= 0; i--) {
            String x = l.get(i);
            if (x.equals(oldDir) || x.startsWith(oldDir + "/")) {
                if (newDir == null) l.remove(i);
                else l.set(i, newDir + x.substring(oldDir.length()));
                changed = true;
            }
        }
        if (changed) save(c);
    }
}
