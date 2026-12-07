package com.galerie.app;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 🧠 Mini-modèle appris pour UN mot, sur le téléphone, à partir de vos exemples :
 * 👍 (+ fichiers 🏷 du mot-clé + zones ✂) contre 👎 (+ un échantillon de la galerie).
 * Il note chaque image de 0 à 1 (vecteurs DINOv2) : au-dessus = « c'est ça », en dessous = « pas ça ».
 */
public final class Learn {
    private Learn() { }

    public static final class Out {
        public final List<SearchIndex.Hit> hits = new ArrayList<>();
        public boolean trained;
        public int nPos, nNeg, added, removed;
    }

    private static final float ADD_P = 0.85f, DROP_P = 0.15f;
    private static final int MAX_ADD = 500;

    /** Applique le mini-modèle du mot aux résultats (si assez d'exemples), sinon les rend tels quels. */
    public static Out apply(Context c, String query, List<SearchIndex.Hit> hits, List<MediaItem> all) {
        Out out = new Out();
        out.hits.addAll(hits);
        if (query == null || !DinoModel.available(c)) return out;
        Map<String, DinoIndex.Rec> di = DinoIndex.load(c);
        if (di.isEmpty()) return out;
        ClipFeedback.Ex ex = ClipFeedback.get(c, query);

        // exemples positifs : 👍, fichiers du mot-clé, zones cadrées
        List<float[]> pos = new ArrayList<>(), neg = new ArrayList<>();
        List<Float> negW = new ArrayList<>();
        Set<String> posPaths = new HashSet<>(ex.pos);
        String q = SearchIndex.norm(query.trim());
        List<String> known = KeywordRename.words(c);
        String kw = null;
        for (String k : known) if (SearchIndex.norm(k).equals(q)) { kw = k; break; }
        if (kw != null) for (MediaItem m : all) {
            if (posPaths.size() > 400) break;
            if (KeywordRename.wordsIn(new File(m.path).getName(), known).contains(kw)) posPaths.add(m.path);
        }
        for (String p : posPaths) { DinoIndex.Rec r = di.get(p); if (r != null) pos.add(DinoModel.toFloat(r.v)); }
        for (RegionRefs.Ref rr : RegionRefs.get(c, query)) if (rr.dino != null) { float[] z = DinoModel.toFloat(rr.dino); pos.add(z); pos.add(z); }
        for (String p : ex.neg) { DinoIndex.Rec r = di.get(p); if (r != null) { neg.add(DinoModel.toFloat(r.v)); negW.add(1f); } }
        out.nPos = pos.size();
        out.nNeg = neg.size();
        if (pos.size() < 2) return out;   // pas assez d'exemples : rien n'est appris

        // fond : images au hasard (faiblement « pas ça »), pour apprendre ce qui distingue vos 👍 du reste
        List<String> keys = new ArrayList<>(di.keySet());
        Random rnd = new Random(q.hashCode());
        Set<String> exclude = new HashSet<>(posPaths);
        int want = Math.min(400, Math.max(100, pos.size() * 8));
        for (int i = 0; i < want * 3 && neg.size() < out.nNeg + want && !keys.isEmpty(); i++) {
            String k = keys.get(rnd.nextInt(keys.size()));
            if (exclude.contains(k)) continue;
            neg.add(DinoModel.toFloat(di.get(k).v));
            negW.add(0.35f);
        }
        if (neg.isEmpty()) return out;

        float[] w = train(pos, neg, negW);
        out.trained = true;

        // note de chaque image
        Map<String, MediaItem> byPath = new HashMap<>();
        for (MediaItem m : all) byPath.put(m.path, m);
        Map<String, Float> p = new HashMap<>();
        for (Map.Entry<String, DinoIndex.Rec> e : di.entrySet()) {
            if (!byPath.containsKey(e.getKey())) continue;
            p.put(e.getKey(), score(w, e.getValue().v));
        }

        // 1) exemples explicites en tête, tels quels
        List<SearchIndex.Hit> top = new ArrayList<>(), rest = new ArrayList<>();
        Set<String> in = new HashSet<>();
        boolean strongNeg = out.nNeg >= 2;
        for (SearchIndex.Hit h : hits) {
            in.add(h.item.path);
            if (h.score >= 900f) { top.add(h); continue; }               // 👍 / 🏷
            Float s = p.get(h.item.path);
            if (s == null) { rest.add(h); continue; }                  // pas de vecteur : on garde
            if (strongNeg && s < DROP_P) { out.removed++; continue; } // le modèle dit « pas ça »
            rest.add(new SearchIndex.Hit(h.item, h.score * 0.3f + 10f * s, s >= ADD_P ? "🧠 " + Math.round(s * 100) + " %" : h.why));
        }
        // 2) ce que le modèle reconnaît mais que la recherche n'avait pas trouvé
        List<SearchIndex.Hit> extra = new ArrayList<>();
        for (Map.Entry<String, Float> e : p.entrySet()) {
            if (e.getValue() < ADD_P || in.contains(e.getKey()) || ex.neg.contains(e.getKey())) continue;
            MediaItem m = byPath.get(e.getKey());
            if (m == null || m.path.contains("/.Galerie-coffre")) continue;
            extra.add(new SearchIndex.Hit(m, 10f * e.getValue(), "🧠 " + Math.round(e.getValue() * 100) + " %"));
        }
        Collections.sort(extra, (a, b) -> Float.compare(b.score, a.score));
        if (extra.size() > MAX_ADD) extra = new ArrayList<>(extra.subList(0, MAX_ADD));
        out.added = extra.size();
        rest.addAll(extra);
        Collections.sort(rest, (a, b) -> {
            int s = Float.compare(b.score, a.score);
            return s != 0 ? s : Long.compare(b.item.date, a.item.date);
        });
        out.hits.clear();
        out.hits.addAll(top);
        out.hits.addAll(rest);
        return out;
    }

    /** Régression logistique (poids + biais), classes équilibrées, petite régularisation. */
    static float[] train(List<float[]> pos, List<float[]> neg, List<Float> negW) {
        int d = pos.get(0).length;
        float[] w = new float[d + 1];
        float wp = 1f, sumNeg = 0;
        for (float x : negW) sumNeg += x;
        float wn = sumNeg > 0 ? pos.size() / sumNeg : 1f;   // équilibre : autant de poids « oui » que « non »
        float lr = 2f, reg = 1e-3f;
        for (int epoch = 0; epoch < 200; epoch++) {
            float[] g = new float[d + 1];
            float tot = 0;
            for (float[] x : pos) { float e = sig(dotf(w, x)) - 1f; acc(g, x, e * wp); tot += wp; }
            for (int i = 0; i < neg.size(); i++) {
                float k = wn * negW.get(i);
                float e = sig(dotf(w, neg.get(i)));
                acc(g, neg.get(i), e * k);
                tot += k;
            }
            for (int j = 0; j < d; j++) w[j] -= lr * (g[j] / tot + reg * w[j]);
            w[d] -= lr * g[d] / tot;
        }
        return w;
    }

    private static float dotf(float[] w, float[] x) {
        float s = w[x.length];
        for (int i = 0; i < x.length; i++) s += w[i] * x[i];
        return s;
    }

    private static void acc(float[] g, float[] x, float e) {
        for (int i = 0; i < x.length; i++) g[i] += e * x[i];
        g[x.length] += e;
    }

    private static float sig(float z) { return (float) (1.0 / (1.0 + Math.exp(-Math.max(-30f, Math.min(30f, z))))); }

    static float score(float[] w, byte[] v) {
        int d = w.length - 1;
        float s = w[d];
        for (int i = 0; i < d && i < v.length; i++) s += w[i] * (v[i] / (127f * 4f));
        return sig(s);
    }
}
