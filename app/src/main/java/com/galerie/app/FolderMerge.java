package com.galerie.app;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;

/** Fusion de dossiers : détection des noms proches (suggestions) et déplacement du contenu. */
public final class FolderMerge {
    private FolderMerge() { }

    public static final class Pair {
        public final MediaRepo.Album a, b;
        public final int percent;   // ressemblance des noms, en %

        Pair(MediaRepo.Album a, MediaRepo.Album b, int percent) {
            this.a = a;
            this.b = b;
            this.percent = percent;
        }
    }

    /** Nom simplifié : sans casse, accents, « _ », « . », « - » ni espaces. */
    static String key(String name) {
        return ScreenSort.fold(name).replaceAll("[\\s_.\\-]", "");
    }

    private static String pairId(String p1, String p2) {
        return p1.compareTo(p2) < 0 ? p1 + "|" + p2 : p2 + "|" + p1;
    }

    /** Paires de dossiers dont les noms se ressemblent (identiques, ou à une lettre près pour les noms longs). */
    public static List<Pair> suggestions(Context c, List<MediaRepo.Album> albums) {
        Set<String> ignored = c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getStringSet("merge_ignore", new HashSet<>());
        List<Pair> out = new ArrayList<>();
        int n = albums.size();
        String[] keys = new String[n];
        for (int i = 0; i < n; i++) keys[i] = key(albums.get(i).name);
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                MediaRepo.Album a = albums.get(i), b = albums.get(j);
                String ka = keys[i], kb = keys[j];
                int la = ka.length(), lb = kb.length(), mx = Math.max(la, lb);
                if (la < 4 || lb < 4) continue;                    // noms trop courts : trop de faux positifs
                if (Math.abs(la - lb) * 4 > mx) continue;          // longueurs trop différentes (plus de 25 %)
                int d = ka.equals(kb) ? 0 : ScreenSort.distance(ka, kb);
                if (d * 4 > mx) continue;                          // similarité sous 75 %
                if (a.path.startsWith(b.path + "/") || b.path.startsWith(a.path + "/")) continue;
                if (ignored.contains(pairId(a.path, b.path))) continue;
                int percent = (int) Math.round(100.0 * (mx - d) / mx);
                out.add(new Pair(a, b, percent));
            }
        }
        return out;
    }

    /** Ne plus proposer cette paire. */
    public static void ignore(Context c, Pair p) {
        android.content.SharedPreferences sp = c.getSharedPreferences("galerie", Context.MODE_PRIVATE);
        Set<String> s = new HashSet<>(sp.getStringSet("merge_ignore", new HashSet<>()));
        s.add(pairId(p.a.path, p.b.path));
        sp.edit().putStringSet("merge_ignore", s).apply();
    }

    /** Déplace le contenu des dossiers sources dans target. Renvoie [ancien, nouveau] pour chaque élément déplacé. */
    public static List<String[]> moveContents(List<String> sources, String target, IntConsumer tick) {
        List<String[]> moved = new ArrayList<>();
        File t = new File(target);
        int n = 0;
        for (String s : sources) {
            if (s.equals(target)) continue;
            File src = new File(s);
            File[] ch = src.listFiles();
            if (ch != null) {
                for (File f : ch) {
                    File dst = FileUtil.uniqueFile(t, f.getName());
                    if (f.renameTo(dst) || FileUtil.copyThenDelete(f, dst)) moved.add(new String[]{f.getAbsolutePath(), dst.getAbsolutePath()});
                    n++;
                    if (tick != null && n % 10 == 0) tick.accept(n);
                }
            }
            deleteIfEmpty(src);
        }
        if (tick != null) tick.accept(n);
        return moved;
    }

    /** Supprime le dossier si, sauf sous-dossiers vides, il ne contient plus rien. */
    static boolean deleteIfEmpty(File d) {
        if (!d.isDirectory()) return false;
        File[] ch = d.listFiles();
        boolean empty = true;
        if (ch != null) {
            for (File c : ch) {
                if (c.isDirectory()) { if (!deleteIfEmpty(c)) empty = false; }
                else if (c.getName().equals(".nomedia")) { if (!c.delete()) empty = false; }
                else empty = false;
            }
        }
        return empty && d.delete();
    }

    /** Met la galerie à jour après une fusion (à appeler sur le fil principal). */
    public static void applyToRepo(Context c, MediaRepo repo, List<String[]> moved, List<String> sources, String target) {
        Map<String, MediaItem> byPath = new HashMap<>();
        for (MediaItem m : repo.all) byPath.put(m.path, m);
        List<String> touched = new ArrayList<>();
        for (String[] p : moved) {
            if (new File(p[1]).isDirectory()) {
                touched.addAll(repo.folderChanged(c, p[0], p[1]));
            } else {
                MediaItem m = byPath.get(p[0]);
                if (m != null) repo.moved(m, p[1]);
                touched.add(p[0]);
                touched.add(p[1]);
            }
        }
        for (String s : sources) {
            if (!s.equals(target) && !new File(s).exists()) Pins.moved(c, s, null);
        }
        repo.rebuildAlbums(c);
        MediaRepo.scan(c, touched);
        repo.dirty = true;
    }
}
