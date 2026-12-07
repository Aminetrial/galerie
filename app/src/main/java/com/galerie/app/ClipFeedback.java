package com.galerie.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Exemples donnés par l'utilisateur pour une recherche : 👍 « bon exemple » / 👎 « pas ça ».
 * Mémorisés par recherche (le texte tapé, normalisé), sur le téléphone.
 */
public final class ClipFeedback {
    private ClipFeedback() { }

    public static final class Ex {
        public final Set<String> pos = new LinkedHashSet<>();
        public final Set<String> neg = new LinkedHashSet<>();
    }

    private static final String FILE = "search_feedback.tsv";
    private static Map<String, Ex> cache;

    public static String key(String query) { return SearchIndex.norm(query); }

    private static synchronized Map<String, Ex> load(Context c) {
        if (cache != null) return cache;
        Map<String, Ex> m = new HashMap<>();
        File f = new File(c.getFilesDir(), FILE);
        if (f.isFile()) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\t", 3);
                    if (p.length < 3) continue;
                    Ex e = m.get(p[0]);
                    if (e == null) { e = new Ex(); m.put(p[0], e); }
                    if (p[1].equals("+")) e.pos.add(p[2]); else e.neg.add(p[2]);
                }
            } catch (IOException ignored) { }
        }
        cache = m;
        return m;
    }

    private static synchronized void save(Context c) {
        File f = new File(c.getFilesDir(), FILE), tmp = new File(c.getFilesDir(), FILE + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, Ex> e : cache.entrySet()) {
                for (String p : e.getValue().pos) w.write(e.getKey() + "\t+\t" + p + "\n");
                for (String p : e.getValue().neg) w.write(e.getKey() + "\t-\t" + p + "\n");
            }
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
    }

    /** Exemples de cette recherche (copie, jamais null). */
    public static synchronized Ex get(Context c, String query) {
        Ex src = load(c).get(key(query));
        Ex out = new Ex();
        if (src != null) { out.pos.addAll(src.pos); out.neg.addAll(src.neg); }
        return out;
    }

    /** good = true : 👍 ; false : 👎. Un exemple ne peut pas être les deux à la fois. */
    public static synchronized void mark(Context c, String query, Iterable<String> paths, boolean good) {
        String k = key(query);
        if (k.isEmpty()) return;
        Map<String, Ex> m = load(c);
        Ex e = m.get(k);
        if (e == null) { e = new Ex(); m.put(k, e); }
        for (String p : paths) {
            if (good) { e.neg.remove(p); e.pos.add(p); } else { e.pos.remove(p); e.neg.add(p); }
        }
        save(c);
    }

    /** Retire ces images des exemples (ni 👍 ni 👎). */
    public static synchronized void unmark(Context c, String query, Iterable<String> paths) {
        Ex e = load(c).get(key(query));
        if (e == null) return;
        for (String p : paths) { e.pos.remove(p); e.neg.remove(p); }
        save(c);
    }

    public static synchronized void reset(Context c, String query) {
        if (load(c).remove(key(query)) != null) save(c);
    }

    /** Après un renommage : les exemples suivent le fichier. */
    public static synchronized void moved(Context c, String oldPath, String newPath) {
        boolean changed = false;
        for (Ex e : load(c).values()) {
            if (e.pos.remove(oldPath)) { e.pos.add(newPath); changed = true; }
            if (e.neg.remove(oldPath)) { e.neg.add(newPath); changed = true; }
        }
        if (changed) save(c);
    }
}
