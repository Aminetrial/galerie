package com.galerie.app;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Fichiers dont le NOM porte le mot cherché comme mot-clé (« amine (00001)_plage_soiree.jpg » → plage, soiree),
 * qu'il soit dans votre liste de mots-clés ou écrit à la main. Le premier mot (le pseudo) et les numéros ne comptent pas.
 * Ces fichiers servent d'exemples (🏷) pour la recherche de ce mot.
 */
public final class TagMatch {
    private TagMatch() { }

    private static final java.util.Map<String, List<String>> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /** Mots-clés d'un nom de fichier (sans le pseudo du début ni les numéros) — gardés en mémoire. */
    static List<String> tags(String path) {
        List<String> c = CACHE.get(path);
        if (c != null) return c;
        List<String> t = compute(path);
        if (CACHE.size() > 200000) CACHE.clear();
        CACHE.put(path, t);
        return t;
    }

    private static final java.util.regex.Pattern LEAD = java.util.regex.Pattern.compile("^[\\s_\\-.()\\[\\]@]+");
    private static final java.util.regex.Pattern SPLIT = java.util.regex.Pattern.compile("[\\s_\\-.()\\[\\]]+");
    private static final java.util.regex.Pattern DIGITS = java.util.regex.Pattern.compile("\\d+");

    private static List<String> compute(String path) {
        String name = new File(path).getName();
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        name = ScreenSort.stripAppPrefix(name);              // ahatik_lea_robe : le pseudo est « lea »
        String[] parts = SPLIT.split(LEAD.matcher(SearchIndex.norm(name)).replaceAll(""));
        List<String> out = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {           // i = 0 : le pseudo
            String p = parts[i];
            if (p.length() < 2 || DIGITS.matcher(p).matches()) continue;
            out.add(p);
        }
        return out;
    }

    private static boolean same(String a, String b) {
        return a.equals(b) || a.equals(b + "s") || b.equals(a + "s") || a.equals(b + "x") || b.equals(a + "x");
    }

    /** Tous les mots de la recherche sont des mots-clés de ce fichier. */
    static boolean matches(String path, String[] words) {
        List<String> t = tags(path);
        if (t.isEmpty()) return false;
        for (String w : words) {
            if (w.length() < 2) continue;
            boolean found = false;
            for (String x : t) if (same(x, w)) { found = true; break; }
            if (!found) return false;
        }
        return true;
    }

    public static List<MediaItem> files(String query, List<MediaItem> all) {
        List<MediaItem> out = new ArrayList<>();
        String q = SearchIndex.norm(query == null ? "" : query.trim());
        if (q.length() < 2) return out;
        String[] words = q.split(" ");
        for (MediaItem m : all) {
            if (m.path.contains("/.Galerie-coffre")) continue;
            if (matches(m.path, words)) out.add(m);
        }
        out.sort((a, b) -> Long.compare(b.date, a.date));
        return out;
    }
}
