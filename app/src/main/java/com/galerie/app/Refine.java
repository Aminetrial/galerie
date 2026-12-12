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
        public int hiddenSimilar, addedSimilar, keywordFiles, moreSimilar, regions;   // moreSimilar = semblables en attente (au-delà de 60)
        public final List<MediaItem> hidden = new ArrayList<>();   // semblables à un 👎, masqués
        public String keyword;
    }

    /** Ce qu'on sait d'une image pour la comparer. */
    private static final class Feat {
        long hash;
        boolean hasHash;
        Map<String, Float> labels;   // contenu (anglais) → confiance
        Map<String, Float> colors;   // couleur → part
        boolean region;              // zone cadrée associée au mot : « l'image contient-elle ça ? »
    }

    private static final float NEG_T = 0.84f, POS_ADD_T = 0.90f;
    private static final int MAX_REFS = 150, MAX_ADDED = 300;

    /** Étiquettes trop vagues pour dire que deux images se ressemblent (presque toutes les captures les ont). */
    private static final Set<String> VAGUE = new HashSet<>(java.util.Arrays.asList(
            "text", "font", "poster", "screenshot", "document", "paper", "pattern", "rectangle", "circle", "line",
            "material", "event", "fun", "room", "darkness", "night", "light", "lighting", "space", "design", "art",
            "brand", "logo", "number", "symbol", "graphics", "illustration", "cool", "musical instrument", "web page"));

    public static Out apply(Context c, String query, List<SearchIndex.Hit> base, List<MediaItem> all) {
        Out out = new Out();
        ClipFeedback.Ex ex = ClipFeedback.get(c, query);
        Map<String, SearchIndex.Entry> idx = SearchIndex.load(c);
        Map<String, long[]> hum = HumanIndex.load(c);
        Map<String, MediaItem> byPath = new HashMap<>();
        for (MediaItem m : all) byPath.put(m.path, m);

        // 🏷 mot-clé : « plage » cherché et des fichiers nommés « …_plage »
        // n'importe quel mot écrit dans le nom des fichiers (après le pseudo) compte, liste de mots-clés ou pas
        List<MediaItem> kwItems = TagMatch.files(query, all);
        if (!kwItems.isEmpty()) {
            out.keyword = query.trim();
            out.keywordFiles = kwItems.size();
        }

        // exemples
        Set<String> posPaths = new LinkedHashSet<>(ex.pos);
        for (MediaItem m : kwItems) posPaths.add(m.path);
        List<Feat> pos = new ArrayList<>(), neg = new ArrayList<>();
        for (String p : posPaths) { Feat f = feat(p, idx, hum); if (f != null && pos.size() < MAX_REFS) pos.add(f); }
        for (String p : ex.neg) { Feat f = feat(p, idx, hum); if (f != null && neg.size() < MAX_REFS) neg.add(f); }
        // ✂ zones cadrées associées à ce mot : exemples forts
        for (RegionRefs.Ref rr : RegionRefs.get(c, query)) {
            Feat f = new Feat();
            f.labels = parse(rr.labels);
            f.colors = parse(rr.colors);
            f.region = true;
            if (!f.labels.isEmpty()) { pos.add(0, f); out.regions++; }
        }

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

        // 3) images très semblables aux 👍 / 🏷 mais absentes des résultats : les 300 PLUS ressemblantes sont ajoutées
        //    (balayage de toute la galerie : avec les 40 exemples les plus récents, pour rester rapide)
        if (pos.size() > 40) pos = new ArrayList<>(pos.subList(0, 40));
        //    (dès que vous en marquez, les suivantes prennent leur place à la recherche d'après)
        if (!pos.isEmpty()) {
            List<SearchIndex.Hit> cand = new ArrayList<>();
            for (MediaItem m : all) {
                if (shown.contains(m.path) || ex.neg.contains(m.path) || m.path.contains("/.Galerie-coffre")) continue;
                Feat f = feat(m.path, idx, hum);
                if (f == null) continue;
                float sp = maxSim(f, pos);
                if (sp < POS_ADD_T) continue;
                if (maxSim(f, neg) > sp) continue;
                cand.add(new SearchIndex.Hit(m, 2f + 4f * sp, "≈ 👍"));
            }
            Collections.sort(cand, (x, y) -> {
                int c0 = Float.compare(y.score, x.score);
                return c0 != 0 ? c0 : Long.compare(y.item.date, x.item.date);
            });
            for (int i = 0; i < cand.size() && i < MAX_ADDED; i++) {
                rest.add(cand.get(i));
                shown.add(cand.get(i).item.path);
                out.addedSimilar++;
            }
            out.moreSimilar = Math.max(0, cand.size() - MAX_ADDED);
        }
        Collections.sort(rest, (a, b) -> {
            int s = Float.compare(b.score, a.score);
            return s != 0 ? s : Long.compare(b.item.date, a.item.date);
        });
        out.hits.addAll(rest);
        return out;
    }

    // ------------------------------------------------------------------ ressemblance

    /** Caractéristiques déjà lues (recalculées seulement si l'analyse de l'image a changé). */
    private static final Map<String, Object[]> FEAT_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    private static Feat feat(String path, Map<String, SearchIndex.Entry> idx, Map<String, long[]> hum) {
        SearchIndex.Entry e = idx.get(path);
        long[] h = hum.get(path);
        Object[] c = FEAT_CACHE.get(path);
        if (c != null && c[0] == e && c[1] == h) return (Feat) c[2];
        Feat f = featNow(e, h);
        if (FEAT_CACHE.size() > 200000) FEAT_CACHE.clear();
        FEAT_CACHE.put(path, new Object[]{e, h, f});
        return f;
    }

    private static Feat featNow(SearchIndex.Entry e, long[] h) {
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
            String name = part.substring(0, k).trim();
            if (VAGUE.contains(name)) continue;
            try { m.put(name, Float.parseFloat(part.substring(k + 1))); } catch (NumberFormatException ignored) { }
        }
        return m;
    }

    private static int shared(Map<String, Float> a, Map<String, Float> b) {
        int n = 0;
        for (String k : a.keySet()) if (b.containsKey(k)) n++;
        return n;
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

    /** Zone cadrée : part du contenu de la zone qu'on retrouve dans l'image (+ un peu les couleurs). */
    private static float contains(Feat img, Feat zone) {
        if (img.labels == null || img.labels.isEmpty() || zone.labels.isEmpty()) return 0f;
        float tot = 0, got = 0;
        for (Map.Entry<String, Float> e : zone.labels.entrySet()) {
            tot += e.getValue();
            Float v = img.labels.get(e.getKey());
            if (v != null) got += Math.min(v, e.getValue());
        }
        if (tot == 0) return 0f;
        return 0.97f * (0.85f * (got / tot) + 0.15f * cos(img.colors, zone.colors));
    }

    /** 0 à 1 : 1 = presque la même image. */
    static float sim(Feat a, Feat b) {
        if (b.region) return contains(a, b);
        if (a.region) return contains(b, a);
        float s = 0f;
        if (a.hasHash && b.hasHash) {   // presque la même image / même scène
            int d = Long.bitCount(a.hash ^ b.hash);
            s = d <= 6 ? 1f : d <= 10 ? 0.93f : d <= 14 ? 0.8f : 0f;
        }
        // même contenu : seulement avec assez d'étiquettes précises en commun (pas « texte », « écran »…)
        if (a.labels != null && b.labels != null && a.labels.size() >= 2 && b.labels.size() >= 2 && shared(a.labels, b.labels) >= 2) {
            float content = 0.75f * cos(a.labels, b.labels) + 0.25f * cos(a.colors, b.colors);
            s = Math.max(s, content * 0.95f);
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
