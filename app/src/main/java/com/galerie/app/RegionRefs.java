package com.galerie.app;

import android.content.Context;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Zones cadrées associées à un mot : « ce sac = sac ». Quand on cherche ce mot,
 * chaque zone sert d'exemple fort (les images qui la contiennent passent devant).
 */
public final class RegionRefs {
    private RegionRefs() { }

    public static final class Ref {
        public String key;       // mot (normalisé)
        public String source;    // image d'où vient la zone
        public String labels = "", colors = "";
        public byte[] clip;      // vecteur IA de la zone (null si le modèle n'est pas là)
        public byte[] dino;      // vecteur DINOv2 de la zone (ressemblance image ↔ image)
        public byte[] hist;      // couleurs de la zone (11 parts)
    }

    private static final String FILE = "region_refs.tsv";
    private static List<Ref> cache;

    private static File file(Context c) { return new File(c.getFilesDir(), FILE); }

    private static synchronized List<Ref> all(Context c) {
        if (cache != null) return cache;
        List<Ref> out = new ArrayList<>();
        File f = file(c);
        if (f.isFile()) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\t", -1);
                    if (p.length < 5) continue;
                    Ref x = new Ref();
                    x.key = p[0];
                    x.source = p[1];
                    x.labels = p[2];
                    x.colors = p[3];
                    try { x.clip = p[4].isEmpty() ? null : Base64.decode(p[4], Base64.NO_WRAP); } catch (Throwable ignored) { }
                    try { x.dino = p.length < 6 || p[5].isEmpty() ? null : Base64.decode(p[5], Base64.NO_WRAP); } catch (Throwable ignored) { }
                    try { x.hist = p.length < 7 || p[6].isEmpty() ? null : Base64.decode(p[6], Base64.NO_WRAP); } catch (Throwable ignored) { }
                    out.add(x);
                }
            } catch (Exception ignored) { }
        }
        cache = out;
        return out;
    }

    private static void save(Context c) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file(c)), StandardCharsets.UTF_8)) {
            for (Ref x : all(c)) {
                w.write(x.key + "\t" + x.source.replace('\t', ' ') + "\t" + clean(x.labels) + "\t" + clean(x.colors) + "\t"
                        + (x.clip == null ? "" : Base64.encodeToString(x.clip, Base64.NO_WRAP)) + "\t"
                        + (x.dino == null ? "" : Base64.encodeToString(x.dino, Base64.NO_WRAP)) + "\t"
                        + (x.hist == null ? "" : Base64.encodeToString(x.hist, Base64.NO_WRAP)) + "\n");
            }
        } catch (Exception ignored) { }
    }

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }

    public static synchronized void add(Context c, String word, String source, String labels, String colors, byte[] clip) {
        add(c, word, source, labels, colors, clip, null);
    }

    public static synchronized void add(Context c, String word, String source, String labels, String colors, byte[] clip, byte[] dino) {
        add(c, word, source, labels, colors, clip, dino, null);
    }

    public static synchronized void add(Context c, String word, String source, String labels, String colors, byte[] clip, byte[] dino, byte[] hist) {
        Ref x = new Ref();
        x.key = ClipFeedback.key(word);
        x.source = source == null ? "" : source;
        x.labels = labels;
        x.colors = colors;
        x.clip = clip;
        x.dino = dino;
        x.hist = hist;
        all(c).add(x);
        save(c);
    }

    public static synchronized List<Ref> get(Context c, String word) {
        String k = ClipFeedback.key(word);
        List<Ref> out = new ArrayList<>();
        for (Ref x : all(c)) if (x.key.equals(k)) out.add(x);
        return out;
    }

    /** Retire les zones venant de ces images, pour ce mot. */
    public static synchronized int remove(Context c, String word, java.util.Collection<String> sources) {
        String k = ClipFeedback.key(word);
        int n = 0;
        for (java.util.Iterator<Ref> it = all(c).iterator(); it.hasNext(); ) {
            Ref x = it.next();
            if (x.key.equals(k) && sources.contains(x.source)) { it.remove(); n++; }
        }
        if (n > 0) save(c);
        return n;
    }

    public static synchronized void moved(Context c, String oldPath, String newPath) {
        boolean ch = false;
        for (Ref x : all(c)) if (x.source.equals(oldPath)) { x.source = newPath; ch = true; }
        if (ch) save(c);
    }
}
