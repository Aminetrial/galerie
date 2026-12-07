package com.galerie.app;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * « Inspo » : pour chaque média, y a-t-il une personne dessus ?
 * Détection sur le téléphone (silhouette d'une personne), mémorisée : chemin → date du fichier + 0/1.
 */
public final class HumanIndex {
    private HumanIndex() { }

    private static final String FILE = "human_index.tsv";
    private static volatile Map<String, long[]> cache;   // [mtime, 0 = personne / 1 = humain, empreinte, 1 = empreinte connue]
    private static volatile boolean dirty;

    /** Étiquettes (analyse rapide) qui trahissent une personne, en plus de la silhouette. */
    private static final Set<String> HUMAN_LABELS = new HashSet<>(Arrays.asList(
            "selfie", "smile", "beard", "eyelash", "moustache", "hand", "flesh", "skin", "tattoo", "muscle",
            "child", "baby", "bride", "crowd", "people", "person", "team", "dude", "girl", "boy", "man", "woman"));

    public static synchronized Map<String, long[]> load(Context c) {
        if (cache != null) return cache;
        Map<String, long[]> m = new ConcurrentHashMap<>();
        File f = new File(c.getFilesDir(), FILE);
        if (f.isFile()) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\t");
                    if (p.length < 3) continue;
                    try {
                        long hash = p.length >= 4 ? Long.parseLong(p[3]) : 0;
                        m.put(p[0], new long[]{Long.parseLong(p[1]), Long.parseLong(p[2]), hash, p.length >= 4 ? 1 : 0});
                    } catch (NumberFormatException ignored) { }
                }
            } catch (Exception ignored) { }
        }
        cache = m;
        return m;
    }

    public static synchronized void save(Context c) {
        if (cache == null || !dirty) return;
        File f = new File(c.getFilesDir(), FILE), tmp = new File(c.getFilesDir(), FILE + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, long[]> e : cache.entrySet())
            {
                long[] v = e.getValue();
                w.write(e.getKey().replace('\t', ' ') + "\t" + v[0] + "\t" + v[1] + (v.length >= 4 && v[3] == 1 ? "\t" + v[2] : "") + "\n");
            }
        } catch (Exception ex) { return; }
        if (tmp.renameTo(f)) dirty = false;
    }

    public static void put(Context c, String path, long mtime, boolean human) { put(c, path, mtime, human, 0, false); }

    /** Avec l'empreinte de l'image (sert à masquer / mettre en avant les images semblables). */
    public static void put(Context c, String path, long mtime, boolean human, long hash, boolean hasHash) {
        load(c).put(path, new long[]{mtime, human ? 1 : 0, hash, hasHash ? 1 : 0});
        dirty = true;
    }

    /** Déjà regardé (et le fichier n'a pas changé depuis) ? */
    public static boolean isFresh(Map<String, long[]> idx, MediaItem m) {
        long[] v = idx.get(m.path);
        return v != null && v[0] == new File(m.path).lastModified();
    }

    public static void moved(Context c, String oldPath, String newPath) {
        Map<String, long[]> idx = load(c);
        long[] v = idx.remove(oldPath);
        if (v != null) {
            long mt = new File(newPath).lastModified();
            long[] nv = v.clone();
            nv[0] = mt > 0 ? mt : v[0];
            idx.put(newPath, nv);
            dirty = true;
        }
    }

    static boolean labelsSayHuman(String labels) {
        if (labels == null || labels.isEmpty()) return false;
        for (String part : labels.split(",")) {
            int k = part.indexOf(':');
            String w = (k > 0 ? part.substring(0, k) : part).trim();
            if (HUMAN_LABELS.contains(w)) return true;
        }
        return false;
    }

    /** Une personne visible ? (silhouette sur au moins 3 % de l'image) */
    static boolean detect(Bitmap bmp) {
        return SearchIndexService.personCoverage(bmp) >= 0.03f;
    }

    /** Média rangé dans un dossier épinglé ? (Inspo n'y touche pas) */
    private static boolean inPinned(Set<String> pinned, String path) {
        File p = new File(path).getParentFile();
        return p != null && pinned.contains(p.getAbsolutePath());
    }

    /** Médias sans personne, déjà regardés (les plus récents d'abord), hors dossiers épinglés. */
    public static List<MediaItem> inspo(Context c, List<MediaItem> all) {
        Map<String, long[]> idx = load(c);
        Map<String, SearchIndex.Entry> labels = SearchIndex.load(c);
        Set<String> pinned = new HashSet<>(Pins.list(c));
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem m : all) {
            if (m.path.contains("/.Galerie-coffre") || inPinned(pinned, m.path)) continue;
            long[] v = idx.get(m.path);
            if (v == null || v[1] != 0) continue;
            SearchIndex.Entry e = labels.get(m.path);
            if (e != null && labelsSayHuman(e.labels)) continue;
            out.add(m);
        }
        java.util.Collections.sort(out, (a, b) -> Long.compare(b.date, a.date));
        return out;
    }

    /** Médias pas encore regardés pour Inspo. */
    public static List<MediaItem> todo(Context c, List<MediaItem> all) {
        Map<String, long[]> idx = load(c);
        Set<String> pinned = new HashSet<>(Pins.list(c));
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem m : all) if (!m.path.contains("/.Galerie-coffre") && !inPinned(pinned, m.path) && !isFresh(idx, m)) out.add(m);
        java.util.Collections.sort(out, (a, b) -> Long.compare(b.date, a.date));
        return out;
    }
}
