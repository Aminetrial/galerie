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
        return suggestions(c, albums, null);
    }

    public static List<Pair> suggestions(Context c, List<MediaRepo.Album> albums, IntConsumer tick) {
        Set<String> ignored = c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getStringSet("merge_ignore", new HashSet<>());
        List<Pair> out = new ArrayList<>();
        int n = albums.size();
        String[] keys = new String[n];
        for (int i = 0; i < n; i++) keys[i] = key(albums.get(i).name);
        for (int i = 0; i < n; i++) {
            if (tick != null && i % 10 == 0) tick.accept(i);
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
        if (tick != null) tick.accept(n);
        return out;
    }

    /** Un groupe de dossiers aux noms proches (2 ou plus). */
    public static final class Group {
        public final List<MediaRepo.Album> albums = new ArrayList<>();
        public int percent = 100;   // ressemblance la plus faible dans le groupe
    }

    /**
     * Analyse tous les dossiers et réunit en groupes ceux dont les noms se ressemblent (75 % et plus).
     * Exemple : « pseudo », « pseudo_ » et « pseudo2 » forment un seul groupe. Tourne hors du fil principal.
     */
    public static List<Group> groups(Context c, List<MediaRepo.Album> albums, IntConsumer tick) {
        int n = albums.size();
        int[] parent = new int[n];
        int[] minPct = new int[n];
        for (int i = 0; i < n; i++) { parent[i] = i; minPct[i] = 100; }
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < n; i++) index.put(albums.get(i).path, i);
        List<Pair> pairs = suggestions(c, albums, tick);
        for (Pair p : pairs) {
            Integer ia = index.get(p.a.path), ib = index.get(p.b.path);
            if (ia == null || ib == null) continue;
            int ra = find(parent, ia), rb = find(parent, ib);
            int pct = Math.min(p.percent, Math.min(minPct[ra], minPct[rb]));
            if (ra != rb) parent[rb] = ra;
            minPct[ra] = pct;
        }
        Map<Integer, Group> byRoot = new HashMap<>();
        List<Group> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            Group g = byRoot.get(r);
            if (g == null) {
                g = new Group();
                byRoot.put(r, g);
                out.add(g);
            }
            g.albums.add(albums.get(i));
        }
        List<Group> res = new ArrayList<>();
        for (Group g : out) {
            if (g.albums.size() < 2) continue;
            g.percent = minPct[find(parent, index.get(g.albums.get(0).path))];
            java.util.Collections.sort(g.albums, (x, y) -> y.items.size() - x.items.size());
            res.add(g);
        }
        java.util.Collections.sort(res, (x, y) -> y.albums.size() - x.albums.size());
        return res;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) { parent[i] = parent[parent[i]]; i = parent[i]; }
        return i;
    }

    /** Ne plus proposer ces dossiers ensemble. */
    public static void ignoreGroup(Context c, List<MediaRepo.Album> albums) {
        android.content.SharedPreferences sp = c.getSharedPreferences("galerie", Context.MODE_PRIVATE);
        Set<String> s = new HashSet<>(sp.getStringSet("merge_ignore", new HashSet<>()));
        for (int i = 0; i < albums.size(); i++)
            for (int j = i + 1; j < albums.size(); j++) s.add(pairId(albums.get(i).path, albums.get(j).path));
        sp.edit().putStringSet("merge_ignore", s).apply();
    }

    /** Un groupe de dossiers aux noms proches (2 ou plus), avec la raison affichée. */
    public static final class Group {
        public final List<MediaRepo.Album> albums = new ArrayList<>();
        public String reason = "";
    }

    private static int commonPrefix(String a, String b) {
        int n = Math.min(a.length(), b.length()), i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) i++;
        return i;
    }

    private static int commonSuffix(String a, String b) {
        int n = Math.min(a.length(), b.length()), i = 0;
        while (i < n && a.charAt(a.length() - 1 - i) == b.charAt(b.length() - 1 - i)) i++;
        return i;
    }

    /** Raison pour laquelle deux noms se ressemblent, ou null. */
    static String closeReason(String ka, String kb) {
        int la = ka.length(), lb = kb.length(), mx = Math.max(la, lb);
        if (la < 4 || lb < 4) return null;
        if (ka.equals(kb)) return "même nom";
        int pre = commonPrefix(ka, kb);
        if (pre >= 5) return "même début";
        int suf = commonSuffix(ka, kb);
        if (suf >= 5) return "même fin";
        if (Math.abs(la - lb) * 4 > mx) return null;
        int d = ScreenSort.distance(ka, kb);
        if (d * 4 > mx) return null;
        return "ressemblance " + Math.round(100.0 * (mx - d) / mx) + " %";
    }

    /** Analyse tous les dossiers et regroupe ceux dont les noms sont proches. Lent si beaucoup de dossiers : hors fil principal. */
    public static List<Group> groups(Context c, List<MediaRepo.Album> albums) {
        Set<String> ignored = c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getStringSet("merge_ignore", new HashSet<>());
        int n = albums.size();
        String[] keys = new String[n];
        for (int i = 0; i < n; i++) keys[i] = key(albums.get(i).name);
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        Map<Integer, String> reasons = new HashMap<>();
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                MediaRepo.Album a = albums.get(i), b = albums.get(j);
                String r = closeReason(keys[i], keys[j]);
                if (r == null) continue;
                if (a.path.startsWith(b.path + "/") || b.path.startsWith(a.path + "/")) continue;
                if (ignored.contains(pairId(a.path, b.path))) continue;
                int ri = find(parent, i), rj = find(parent, j);
                if (ri != rj) parent[rj] = ri;
                int root = find(parent, i);
                String prev = reasons.get(root);
                reasons.put(root, prev == null ? r : prev);
            }
        }
        Map<Integer, Group> byRoot = new java.util.LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            Group g = byRoot.get(r);
            if (g == null) { g = new Group(); byRoot.put(r, g); }
            g.albums.add(albums.get(i));
        }
        List<Group> out = new ArrayList<>();
        for (Map.Entry<Integer, Group> e : byRoot.entrySet()) {
            Group g = e.getValue();
            if (g.albums.size() < 2) continue;
            String r = null;
            for (Map.Entry<Integer, String> re : reasons.entrySet()) if (find(parent, re.getKey()) == e.getKey()) { r = re.getValue(); break; }
            g.reason = r == null ? "" : r;
            java.util.Collections.sort(g.albums, (x, y) -> y.items.size() - x.items.size());
            out.add(g);
        }
        java.util.Collections.sort(out, (x, y) -> y.albums.size() - x.albums.size());
        return out;
    }

    private static int find(int[] p, int i) {
        while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; }
        return i;
    }

    /** Ne plus proposer ce groupe (toutes ses paires). */
    public static void ignore(Context c, Group g) {
        android.content.SharedPreferences sp = c.getSharedPreferences("galerie", Context.MODE_PRIVATE);
        Set<String> s = new HashSet<>(sp.getStringSet("merge_ignore", new HashSet<>()));
        for (int i = 0; i < g.albums.size(); i++)
            for (int j = i + 1; j < g.albums.size(); j++) s.add(pairId(g.albums.get(i).path, g.albums.get(j).path));
        sp.edit().putStringSet("merge_ignore", s).apply();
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
