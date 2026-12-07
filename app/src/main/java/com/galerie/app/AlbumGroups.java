package com.galerie.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Albums qui contiennent des dossiers (« groupes ») : « Pseudos » → amine, sarah, lea…
 * Rien ne bouge sur le téléphone : c'est un rangement dans la galerie seulement.
 */
public final class AlbumGroups {
    private AlbumGroups() { }

    private static final String KEY = "album_groups";
    private static Map<String, List<String>> cache;

    /** nom du groupe → chemins des dossiers (dans l'ordre d'ajout). */
    public static synchronized Map<String, List<String>> all(Context c) {
        if (cache != null) return cache;
        Map<String, List<String>> m = new LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getString(KEY, "{}"));
            JSONArray names = o.names();
            if (names != null) for (int i = 0; i < names.length(); i++) {
                String g = names.getString(i);
                JSONArray a = o.getJSONArray(g);
                List<String> l = new ArrayList<>();
                for (int k = 0; k < a.length(); k++) l.add(a.getString(k));
                m.put(g, l);
            }
        } catch (Exception ignored) { }
        cache = m;
        return m;
    }

    private static void save(Context c) {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, List<String>> e : all(c).entrySet()) o.put(e.getKey(), new JSONArray(e.getValue()));
            c.getSharedPreferences("galerie", Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Groupe qui contient ce dossier, ou null. */
    public static synchronized String groupOf(Context c, String path) {
        for (Map.Entry<String, List<String>> e : all(c).entrySet()) if (e.getValue().contains(path)) return e.getKey();
        return null;
    }

    /** Option : un dossier peut être dans plusieurs albums (par défaut : un seul). */
    public static boolean multi(Context c) {
        return c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getBoolean("groups_multi", false);
    }

    /** Ajoute ces dossiers à l'album ; par défaut ils quittent leur ancien album (un seul album par dossier). */
    public static synchronized void add(Context c, String group, List<String> paths) {
        Map<String, List<String>> m = all(c);
        if (!multi(c)) for (Map.Entry<String, List<String>> e : m.entrySet()) if (!e.getKey().equals(group)) e.getValue().removeAll(paths);
        List<String> l = m.get(group);
        if (l == null) { l = new ArrayList<>(); m.put(group, l); }
        for (String p : paths) if (!l.contains(p)) l.add(p);
        cleanEmpty(m);
        save(c);
    }

    /** Retire ces dossiers d'UN album seulement (ils restent dans leurs autres albums). */
    public static synchronized void removeFrom(Context c, String group, List<String> paths) {
        Map<String, List<String>> m = all(c);
        List<String> l = m.get(group);
        if (l == null) return;
        l.removeAll(paths);
        cleanEmpty(m);
        save(c);
    }

    public static synchronized void remove(Context c, List<String> paths) {
        Map<String, List<String>> m = all(c);
        for (List<String> l : m.values()) l.removeAll(paths);
        cleanEmpty(m);
        save(c);
    }

    public static synchronized void rename(Context c, String from, String to) {
        Map<String, List<String>> m = all(c);
        List<String> l = m.remove(from);
        if (l == null) return;
        List<String> into = m.get(to);
        if (into == null) m.put(to, l); else for (String p : l) if (!into.contains(p)) into.add(p);
        save(c);
    }

    /** Supprime le groupe : les dossiers reviennent dans la liste normale (rien n'est effacé). */
    public static synchronized void dissolve(Context c, String group) {
        if (all(c).remove(group) != null) save(c);
    }

    /** Un dossier renommé / déplacé garde son groupe. */
    public static synchronized void moved(Context c, String oldPath, String newPath) {
        boolean ch = false;
        for (List<String> l : all(c).values()) {
            int i = l.indexOf(oldPath);
            if (i >= 0) { if (newPath == null) l.remove(i); else l.set(i, newPath); ch = true; }
        }
        if (ch) { cleanEmpty(all(c)); save(c); }
    }

    private static void cleanEmpty(Map<String, List<String>> m) {
        java.util.Iterator<Map.Entry<String, List<String>>> it = m.entrySet().iterator();
        while (it.hasNext()) if (it.next().getValue().isEmpty()) it.remove();
    }
}
