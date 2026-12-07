package com.galerie.app;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Affinage d'une recherche (Rapide et Inspo) avec vos exemples :
 *  - 🏷 les fichiers qui portent le mot-clé cherché (dans leur nom) passent en tête et servent d'exemples ;
 *  - 👍 bons exemples : en tête, et les images qui leur ressemblent remontent (et s'ajoutent) ;
 *  - 👎 pas ça : masquées, ainsi que les images qui leur ressemblent plus qu'aux bons exemples.
 * « Ressembler » = même scène / presque la même image (empreinte), ou même contenu + mêmes couleurs.
 */
public final class Refine {
    private Refine() { }

    public static final class Out {
        public final List<SearchIndex.Hit> hits = new ArrayList<>();
        public int hiddenSimilar, addedSimilar, keywordFiles;
        public final List<MediaItem> hidden = new ArrayList<>();   // semblables à un 👎, masqués
        public String keyword;
    }

    /** Ce qu'on sait d'une image pour la comparer. */
    private static final class Feat {
        long hash;
        boolean hasHash;
        Map<String, Float> labels;   // contenu (anglais) → confiance
        Map<String, Float> colors;   // couleur → part
    }

    private static final float NEG_T = 0.82f, POS_ADD_T = 0.86f;
    private static final int MAX_REFS = 150;

    public static Out apply(Context c, String query, List<SearchIndex.Hit> base, List<MediaItem> all) {
        Out out = new Out();
        ClipFeedback.Ex ex = ClipFeedback.get(c, query);
        Map<String, SearchIndex.Entry> idx = SearchIndex.load(c);
        Map<String, long[]> hum = HumanIndex.load(c);
        Map<String, MediaItem> byPath = new HashMap<>();
        for (MediaItem m : all) byPath.put(m.path, m);

        // 🏷 mot-clé : « plage » cherché et des fichiers nommés « …_plage »
        List<MediaItem> kwItems = new ArrayList<>();
        String q = SearchIndex.norm(query == null ? "" : query.trim());
        List<String> known = KeywordRename.words(c);
        for (String k : known) if (SearchIndex.norm(k).equals(q)) { out.keyword = k; break; }
        if (out.keyword != null) {
            for (MediaItem m : all) {
                if (m.path.contains("/.Galerie-coffre")) continue;
                if (KeywordRename.wordsIn(new File(m.path).getName(), known).contains(out.keyword)) kwItems.add(m);
            }
            Collections.sort(kwItems, (a, b) -> Long.compare(b.date, a.date));
            out.keywordFiles = kwItems.size();
        }

        // exemples
        Set<String> posPaths = new LinkedHashSet<>(ex.pos);
        for (MediaItem m : kwItems) posPaths.add(m.path);
        List<Feat> pos = new ArrayList<>(), neg = new ArrayList<>();
        for (String p : posPaths) { Feat f = feat(p, idx, hum); if (f != null && pos.size() < MAX_REFS) pos.add(f); }
        for (String p : ex.neg) { Feat f = feat(p, idx, hum); if (f != null && neg.size() < MAX_REFS) neg.add(f); }

        Set<String> shown = new HashSet<>();
        // 1) 👍 puis 🏷 en tête
        for (String p : ex.pos) {
            MediaItem m = byPath.get(p);
            if (m != null && shown.add(p)) out.hits.add(new SearchIndex.Hit(m, 1000f, "👍 exemple"));
        }
        for (MediaItem m : kwItems) {
            if (ex.neg.contains(m.path)) continue;
            if (shown.add(m.path)) out.hits.add(new SearchIndex.Hit(m, 900f, "🏷 " + out.keyword));
        }

        // 2) résultats normaux : 👎 et semblables masqués, semblables aux 👍 remontés
        List<SearchIndex.Hit> rest = new ArrayList<>();
        for (SearchIndex.Hit h : base) {
            String p = h.item.path;
            if (shown.contains(p)) continue;
            if (ex.neg.contains(p)) continue;
            Feat f = feat(p, idx, hum);
            float sp = f == null ? 0 : maxSim(f, pos), sn = f == null ? 0 : maxSim(f, neg);
            if (sn >= NEG_T && sn > sp + 0.03f) { out.hiddenSimilar++; out.hidden.add(h.item); continue; }
            shown.add(p);
            rest.add(new SearchIndex.Hit(h.item, h.score + 4f * sp, sp >= POS_ADD_T ? "≈ 👍" : h.why));
        }

        // 3) images très semblables aux 👍 / 🏷 mais absentes des résultats : ajoutées
        if (!pos.isEmpty()) {
            for (MediaItem m : all) {
                if (shown.contains(m.path) || ex.neg.contains(m.path) || m.path.contains("/.Galerie-coffre")) continue;
                Feat f = feat(m.path, idx, hum);
                if (f == null) continue;
                float sp = maxSim(f, pos);
                if (sp < POS_ADD_T) continue;
                if (maxSim(f, neg) > sp) continue;
                shown.add(m.path);
                rest.add(new SearchIndex.Hit(m, 2f + 4f * sp, "≈ 👍"));
                out.addedSimilar++;
            }
        }
        Collections.sort(rest, (a, b) -> {
            int s = Float.compare(b.score, a.score);
            return s != 0 ? s : Long.compare(b.item.date, a.item.date);
        });
        out.hits.addAll(rest);
        return out;
    }

    // ------------------------------------------------------------------ ressemblance

    private static Feat feat(String path, Map<String, SearchIndex.Entry> idx, Map<String, long[]> hum) {
        SearchIndex.Entry e = idx.get(path);
        long[] h = hum.get(path);
        if (e == null && (h == null || h.length < 4 || h[3] != 1)) return null;
        Feat f = new Feat();
        if (e != null && e.hasHash) { f.hash = e.hash; f.hasHash = true; }
        else if (h != null && h.length >= 4 && h[3] == 1) { f.hash = h[2]; f.hasHash = true; }
        if (e != null) {
            f.labels = parse(e.labels);
            f.colors = parse(e.colors);
        }
        return f;
    }

    private static Map<String, Float> parse(String s) {
        Map<String, Float> m = new HashMap<>();
        if (s == null || s.isEmpty()) return m;
        for (String part : s.split(",")) {
            int k = part.lastIndexOf(':');
            if (k <= 0) continue;
            try { m.put(part.substring(0, k).trim(), Float.parseFloat(part.substring(k + 1))); } catch (NumberFormatException ignored) { }
        }
        return m;
    }

    private static float cos(Map<String, Float> a, Map<String, Float> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0f;
        double dot = 0, na = 0, nb = 0;
        for (Map.Entry<String, Float> e : a.entrySet()) {
            na += e.getValue() * e.getValue();
            Float v = b.get(e.getKey());
            if (v != null) dot += e.getValue() * v;
        }
        for (float v : b.values()) nb += v * v;
        return na == 0 || nb == 0 ? 0f : (float) (dot / Math.sqrt(na * nb));
    }

    /** 0 à 1 : 1 = presque la même image. */
    static float sim(Feat a, Feat b) {
        float s = 0f;
        if (a.hasHash && b.hasHash) {
            int d = Long.bitCount(a.hash ^ b.hash);
            s = d <= 6 ? 1f : d <= 10 ? 0.93f : d <= 14 ? 0.85f : d <= 18 ? 0.7f : 0f;
        }
        if (a.labels != null && b.labels != null && !a.labels.isEmpty() && !b.labels.isEmpty()) {
            float content = 0.75f * cos(a.labels, b.labels) + 0.25f * cos(a.colors, b.colors);
            s = Math.max(s, content * 0.97f);
        }
        return s;
    }

    private static float maxSim(Feat f, List<Feat> refs) {
        float best = 0f;
        for (Feat r : refs) {
            float s = sim(f, r);
            if (s > best) { best = s; if (best >= 1f) break; }
        }
        return best;
    }
}
