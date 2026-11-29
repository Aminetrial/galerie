package com.galerie.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognizer;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Tri automatique des captures d'écran : lit le texte de l'image (hors ligne), devine quel mot est le pseudo
 * (celui qui est tout en haut, ou en bas pour les vidéos), puis regroupe les pseudos identiques ou très proches.
 */
public final class ScreenSort {
    private ScreenSort() { }

    /** Pseudo deviné pour une image. */
    public static final class Detection {
        public final String pseudo;   // tel que lu ; vide = rien trouvé
        public final float score;

        public Detection(String pseudo, float score) {
            this.pseudo = pseudo;
            this.score = score;
        }
    }

    /** Un groupe de captures qui ont (à peu près) le même pseudo. */
    public static final class Group {
        public final String name;                       // nom du dossier proposé
        public final List<MediaItem> items = new ArrayList<>();

        Group(String name) {
            this.name = name;
        }
    }

    private static final Pattern TOKEN = Pattern.compile("^[A-Za-z0-9._]{3,30}$");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s•·|,;:()\\[\\]{}\"“”«»<>]+");
    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "instagram", "facebook", "twitter", "snapchat", "tiktok", "youtube", "whatsapp", "messenger", "threads",
            "suivre", "suivi", "suivis", "abonne", "abonnes", "abonnement", "abonnements", "follow", "following", "followers",
            "reels", "reel", "story", "stories", "storys", "repondre", "reply", "envoyer", "message", "messages",
            "commentaires", "commentaire", "comments", "voir", "plus", "more", "traduire", "traduction", "sponsorise",
            "sponsored", "publicite", "accueil", "home", "recherche", "search", "profil", "profile", "publication",
            "publications", "posts", "post", "modifier", "partager", "share", "enregistrer", "save", "like", "likes",
            "aime", "vues", "vue", "views", "jaime", "http", "https", "www", "com", "audio", "original", "musique",
            "photo", "photos", "video", "videos", "live", "direct", "vous", "pour", "avec", "dans", "tout", "tous",
            "merci", "bonjour", "salut", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche",
            "hier", "demain", "aujourd", "minutes", "heures", "jours", "min", "std", "wifi", "lte", "orange", "free",
            "sfr", "bouygues", "android", "xiaomi", "iphone", "ajouter", "creer", "nouveau", "nouvelle"));

    // ------------------------------------------------------------------ texte

    /** Minuscules, sans accents ; 0=o ; 1, i, |, ! = l (confusions fréquentes de la lecture de texte). */
    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        n = n.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (ch == '0') ch = 'o';
            else if (ch == '1' || ch == 'i' || ch == '|' || ch == '!') ch = 'l';
            sb.append(ch);
        }
        return sb.toString();
    }

    private static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) n++;
        return n;
    }

    /**
     * Cherche le pseudo dans le texte lu. Le haut de l'image (sous la barre d'état) est privilégié, puis le bas
     * (vidéos / reels). Un mot avec « _ », « . » ou un chiffre ressemble plus à un pseudo qu'un mot courant.
     */
    public static Detection detect(Text text, int w, int h) {
        String best = "";
        float bestScore = 0f;
        if (text == null || w <= 0 || h <= 0) return new Detection("", 0f);
        for (Text.TextBlock block : text.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                Rect r = line.getBoundingBox();
                if (r == null) continue;
                float cy = (r.top + r.bottom) / 2f / h;
                float cx = r.left / (float) w;
                float zone;
                if (cy < 0.045f || cy > 0.96f) continue;           // barre d'état / barre de navigation
                if (cy <= 0.22f) zone = 3f - cy / 0.22f;            // haut : 3 (tout en haut) -> 2
                else if (cy >= 0.72f) zone = 1.6f + (cy - 0.72f);   // bas (reels, vidéos)
                else continue;
                String[] toks = SEPARATORS.split(line.getText());
                for (String raw : toks) {
                    String t = raw;
                    if (t.startsWith("@")) t = t.substring(1);
                    while (t.endsWith(".") || t.endsWith("-")) t = t.substring(0, t.length() - 1);
                    if (!TOKEN.matcher(t).matches()) continue;
                    if (letters(t) < 2 || t.contains("..") || t.startsWith(".")) continue;
                    String f = fold(t);
                    if (STOP.contains(f) || t.toLowerCase(Locale.ROOT).contains(".com") || t.toLowerCase(Locale.ROOT).startsWith("www")) continue;
                    float score = zone;
                    if (cx < 0.5f) score += 1f;
                    if (t.indexOf('_') >= 0 || t.indexOf('.') >= 0) score += 1.2f;
                    else if (hasDigit(t)) score += 0.7f;
                    if (t.length() >= 5) score += 0.3f;
                    if (score > bestScore) { bestScore = score; best = t; }
                }
            }
        }
        if (bestScore < 2.6f) return new Detection("", bestScore);
        return new Detection(best, bestScore);
    }

    private static boolean hasDigit(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isDigit(s.charAt(i))) return true;
        return false;
    }

    // ------------------------------------------------------------------ lecture (ML Kit, sur l'appareil)

    /** Lit l'image (réduite) et devine le pseudo. À appeler hors du fil principal. */
    public static Detection read(TextRecognizer rec, File f) throws Exception {
        Bitmap bm = null;
        try {
            bm = FileUtil.decodeSampled(f, 1000, 1000);
            if (bm == null) return null;
            int mx = Math.max(bm.getWidth(), bm.getHeight());
            if (mx > 1700) {
                float k = 1700f / mx;
                Bitmap sc = Bitmap.createScaledBitmap(bm, Math.max(1, Math.round(bm.getWidth() * k)),
                        Math.max(1, Math.round(bm.getHeight() * k)), true);
                if (sc != bm) { bm.recycle(); bm = sc; }
            }
            Text t = Tasks.await(rec.process(InputImage.fromBitmap(bm, 0)), 60, TimeUnit.SECONDS);
            return detect(t, bm.getWidth(), bm.getHeight());
        } finally {
            if (bm != null) bm.recycle();
        }
    }

    // ------------------------------------------------------------------ regroupement

    static int distance(String a, String b) {
        int n = a.length(), m = b.length();
        int[] prev = new int[m + 1], cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[m];
    }

    /** Pseudos écrits pareil, ou à une lettre près (lettre mal lue), sont regroupés ; le plus fréquent donne son nom au dossier. */
    public static List<Group> group(Map<MediaItem, String> pseudoByItem) {
        // 1) par pseudo exact (après fold)
        Map<String, List<MediaItem>> byKey = new HashMap<>();
        Map<String, Map<String, Integer>> spellings = new HashMap<>();
        for (Map.Entry<MediaItem, String> e : pseudoByItem.entrySet()) {
            String p = e.getValue();
            String key = fold(p);
            List<MediaItem> l = byKey.get(key);
            if (l == null) { l = new ArrayList<>(); byKey.put(key, l); spellings.put(key, new HashMap<>()); }
            l.add(e.getKey());
            Map<String, Integer> sp = spellings.get(key);
            Integer c = sp.get(p);
            sp.put(p, c == null ? 1 : c + 1);
        }
        // 2) fusion des clés proches, les plus fréquentes d'abord
        List<String> keys = new ArrayList<>(byKey.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int d = byKey.get(b).size() - byKey.get(a).size();
                return d != 0 ? d : a.compareTo(b);
            }
        });
        List<String> reps = new ArrayList<>();
        Map<String, List<MediaItem>> merged = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> mergedSp = new HashMap<>();
        for (String k : keys) {
            String target = null;
            for (String r : reps) {
                int len = Math.min(r.length(), k.length());
                int maxD = len >= 10 ? 2 : len >= 6 ? 1 : 0;
                if (maxD > 0 && Math.abs(r.length() - k.length()) <= maxD && distance(r, k) <= maxD) { target = r; break; }
            }
            if (target == null) {
                reps.add(k);
                merged.put(k, new ArrayList<>(byKey.get(k)));
                mergedSp.put(k, new HashMap<>(spellings.get(k)));
            } else {
                merged.get(target).addAll(byKey.get(k));
                Map<String, Integer> sp = mergedSp.get(target);
                for (Map.Entry<String, Integer> e : spellings.get(k).entrySet()) {
                    Integer c = sp.get(e.getKey());
                    sp.put(e.getKey(), (c == null ? 0 : c) + e.getValue());
                }
            }
        }
        // 3) nom du dossier = écriture la plus fréquente
        List<Group> out = new ArrayList<>();
        for (Map.Entry<String, List<MediaItem>> e : merged.entrySet()) {
            String best = null;
            int bc = -1;
            for (Map.Entry<String, Integer> s : mergedSp.get(e.getKey()).entrySet()) {
                if (s.getValue() > bc || (s.getValue() == bc && s.getKey().compareTo(best) < 0)) { best = s.getKey(); bc = s.getValue(); }
            }
            Group g = new Group(folderName(best));
            g.items.addAll(e.getValue());
            out.add(g);
        }
        Collections.sort(out, (a, b) -> b.items.size() - a.items.size());
        return out;
    }

    private static String folderName(String pseudo) {
        String n = pseudo.replaceAll("[\\\\/:*?\"<>|\\u0000]", "_");
        while (n.startsWith(".")) n = n.substring(1);
        if (n.isEmpty()) n = "pseudo";
        return n;
    }

    // ------------------------------------------------------------------ mémoire des lectures

    private static File cacheFile(Context c) { return new File(c.getFilesDir(), "pseudo_cache.tsv"); }

    /** chemin -> {date de modification, pseudo ("" = rien), score} */
    public static synchronized Map<String, String[]> loadCache(Context c) {
        Map<String, String[]> m = new HashMap<>();
        File f = cacheFile(c);
        if (!f.isFile()) return m;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length == 4) m.put(p[0], new String[]{p[1], p[2], p[3]});
            }
        } catch (IOException ignored) { }
        return m;
    }

    public static synchronized void saveCache(Context c, Map<String, String[]> m) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(cacheFile(c)), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String[]> e : m.entrySet()) {
                String[] v = e.getValue();
                w.write(e.getKey().replace('\t', ' ') + "\t" + v[0] + "\t" + v[1].replace('\t', ' ') + "\t" + v[2] + "\n");
            }
        } catch (IOException ignored) { }
    }

    /** Après un déplacement : la mémoire suit les fichiers (pas de nouvelle lecture). */
    public static synchronized void renameInCache(Context c, List<String> oldPaths, List<String> newPaths) {
        Map<String, String[]> m = loadCache(c);
        for (int i = 0; i < oldPaths.size(); i++) {
            String[] v = m.remove(oldPaths.get(i));
            if (v != null) {
                File nf = new File(newPaths.get(i));
                v[0] = Long.toString(nf.lastModified());
                m.put(newPaths.get(i), v);
            }
        }
        saveCache(c, m);
    }
}
