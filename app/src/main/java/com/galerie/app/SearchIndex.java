package com.galerie.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;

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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Index de recherche (tout reste sur le téléphone) : pour chaque image, le texte lu dessus, les étiquettes de contenu
 * (plage, chien, voiture… données par le modèle intégré) et une empreinte visuelle (64 bits) pour trouver les images
 * qui se ressemblent.
 */
public final class SearchIndex {
    private SearchIndex() { }

    public static final class Entry {
        public String path;
        public long mtime;
        public String labels = "";   // "beach:0.93,sky:0.81" (anglais, minuscules)
        public long hash;
        public boolean hasHash;
        public String text = "";     // texte lu, normalisé (minuscules, sans accents)
        public String colors;        // "rouge:0.42,noir:0.30" ; null = ancienne analyse sans couleurs
    }

    private static final String FILE = "search_index.tsv";
    private static volatile Map<String, Entry> cache;

    // ------------------------------------------------------------------ stockage

    public static synchronized Map<String, Entry> load(Context c) {
        if (cache != null) return cache;
        Map<String, Entry> m = new ConcurrentHashMap<>();
        File f = new File(c.getFilesDir(), FILE);
        if (f.isFile()) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\t", -1);
                    if (p.length < 5) continue;
                    Entry e = new Entry();
                    e.path = p[0];
                    try { e.mtime = Long.parseLong(p[1]); } catch (NumberFormatException ex) { continue; }
                    e.labels = p[2];
                    if (!p[3].isEmpty()) {
                        try { e.hash = Long.parseLong(p[3]); e.hasHash = true; } catch (NumberFormatException ignored) { }
                    }
                    e.text = p[4];
                    e.colors = p.length >= 6 ? p[5] : null;
                    m.put(e.path, e);
                }
            } catch (IOException ignored) { }
        }
        cache = m;
        return m;
    }

    public static synchronized void save(Context c) {
        Map<String, Entry> m = cache;
        if (m == null) return;
        File f = new File(c.getFilesDir(), FILE), tmp = new File(c.getFilesDir(), FILE + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Entry e : m.values()) {
                w.write(e.path + "\t" + e.mtime + "\t" + e.labels + "\t"
                        + (e.hasHash ? Long.toString(e.hash) : "") + "\t" + e.text + "\t"
                        + (e.colors == null ? "" : e.colors) + "\n");
            }
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
    }

    /** Déjà analysée (et pas modifiée depuis) ? Avec le modèle mode : il faut aussi son vecteur. */
    public static boolean isFresh(Map<String, Entry> idx, MediaItem m) {
        Entry e = idx.get(m.path);
        if (e == null || e.colors == null || e.mtime != new File(m.path).lastModified()) return false;
        Map<String, ClipIndex.Rec> ci = clipIdx;
        Map<String, DinoIndex.Rec> di = dinoIdx;
        Map<String, ColorIndex.Rec> co = colorIdx;
        return (ci == null || ClipIndex.has(ci, m)) && (di == null || DinoIndex.has(di, m)) && (co == null || ColorIndex.has(co, m));
    }

    /** Positionné par l'écran de recherche quand le modèle DINOv2 est présent. */
    static volatile Map<String, DinoIndex.Rec> dinoIdx;
    /** Positionné par l'écran de recherche : couleurs des vêtements demandées pour chaque image. */
    static volatile Map<String, ColorIndex.Rec> colorIdx;

    /** Positionné par l'écran de recherche quand le modèle mode est présent. */
    static volatile Map<String, ClipIndex.Rec> clipIdx;

    /** Plusieurs renommages / déplacements d'un coup : l'analyse (et le modèle mode) suit chaque fichier, puis on enregistre. */
    public static void movedAll(final Context c, List<String> olds, List<String> news) {
        if (olds == null || news == null || olds.isEmpty()) return;
        final List<String> o = new ArrayList<>(olds), n = new ArrayList<>(news);
        final Context app = c.getApplicationContext();
        // tout en arrière-plan : charger l'index peut prendre du temps, l'écran ne doit pas se figer
        new Thread(() -> {
            try {
                for (int i = 0; i < o.size() && i < n.size(); i++) moved(app, o.get(i), n.get(i));
                save(app);
                ClipIndex.flush(app);
                DinoIndex.flush(app);
                ColorIndex.flush(app);
                HumanIndex.save(app);
            } catch (Throwable ignored) { }
        }, "index-suivre").start();
    }

    /** Après un renommage / déplacement : l'analyse suit le fichier. */
    public static synchronized void moved(Context c, String oldPath, String newPath) {
        ClipIndex.moved(c, oldPath, newPath);
        HumanIndex.moved(c, oldPath, newPath);
        RegionRefs.moved(c, oldPath, newPath);
        DinoIndex.moved(c, oldPath, newPath);
        ColorIndex.moved(c, oldPath, newPath);
        ClipFeedback.moved(c, oldPath, newPath);
        Map<String, Entry> idx = load(c);
        Entry e = idx.remove(oldPath);
        if (e != null) { e.path = newPath; idx.put(newPath, e); }
    }

    // ------------------------------------------------------------------ texte

    /** minuscules, sans accents, seulement lettres / chiffres / espaces. */
    private static final java.util.regex.Pattern MARKS = java.util.regex.Pattern.compile("\\p{M}+");
    private static final java.util.regex.Pattern NON_ALNUM = java.util.regex.Pattern.compile("[^\\p{L}\\p{N}]+");

    public static String norm(String s) {
        if (s == null) return "";
        String n = MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
        n = NON_ALNUM.matcher(n).replaceAll(" ").trim();
        return n;
    }

    // ------------------------------------------------------------------ empreinte visuelle (dHash 64 bits)

    public static long dhash(Bitmap src) {
        Bitmap s = Bitmap.createScaledBitmap(src, 9, 8, true);
        long h = 0;
        int bit = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int a = lum(s.getPixel(x, y)), b = lum(s.getPixel(x + 1, y));
                if (a > b) h |= (1L << bit);
                bit++;
            }
        }
        if (s != src) s.recycle();
        return h;
    }

    private static int lum(int c) { return (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000; }

    // ------------------------------------------------------------------ couleurs principales

    static final String[] COLOR_NAMES = {"rouge", "orange", "jaune", "vert", "bleu", "violet", "rose", "marron", "noir", "blanc", "gris"};

    /** Couleurs qui occupent au moins 12 % de l'image (au plus 3) : "rouge:0.42,noir:0.30". */
    public static String colors(Bitmap src) {
        Bitmap s = Bitmap.createScaledBitmap(src, 32, 32, true);
        int[] count = new int[COLOR_NAMES.length];
        float[] hsv = new float[3];
        int total = 0;
        // zone centrale (largeur 25–75 %, hauteur 20–85 %) : là où se trouve en général la tenue, pas le décor
        for (int y = 6; y < 27; y++) {
            for (int x = 8; x < 24; x++) {
                Color.colorToHSV(s.getPixel(x, y), hsv);
                count[colorIndex(hsv[0], hsv[1], hsv[2])]++;
                total++;
            }
        }
        if (s != src) s.recycle();
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < 3; k++) {
            int best = -1;
            for (int i = 0; i < count.length; i++) if (count[i] > 0 && (best < 0 || count[i] > count[best])) best = i;
            if (best < 0 || count[best] < total * 0.12f) break;
            if (sb.length() > 0) sb.append(',');
            sb.append(COLOR_NAMES[best]).append(':').append(String.format(Locale.ROOT, "%.2f", (float) count[best] / total));
            count[best] = 0;
        }
        return sb.toString();
    }

    static int colorIndexOf(float h, float sat, float v) { return colorIndex(h, sat, v); }

    private static int colorIndex(float h, float sat, float v) {
        if (v < 0.18f) return 8;                       // noir
        if (sat < 0.15f) return v > 0.82f ? 9 : 10;    // blanc / gris
        if (h < 15 || h >= 345) return v < 0.45f ? 7 : 0;          // rouge (foncé → marron)
        if (h < 40) return v < 0.6f ? 7 : 1;                        // orange / marron
        if (h < 70) return 2;                                       // jaune
        if (h < 170) return 3;                                      // vert
        if (h < 255) return 4;                                      // bleu
        if (h < 290) return 5;                                      // violet
        return 6;                                                   // rose
    }

    /** « rouges », « verte », « bleue », « blanche »… → nom de couleur, ou null. */
    static String colorWord(String w) {
        switch (w) {
            case "rouge": case "rouges": case "red": return "rouge";
            case "orange": case "oranges": return "orange";
            case "jaune": case "jaunes": case "yellow": return "jaune";
            case "vert": case "verte": case "verts": case "vertes": case "green": return "vert";
            case "bleu": case "bleue": case "bleus": case "bleues": case "blue": return "bleu";
            case "violet": case "violette": case "violets": case "violettes": case "mauve": case "purple": return "violet";
            case "rose": case "roses": case "pink": return "rose";
            case "marron": case "marrons": case "brun": case "brune": case "brown": return "marron";
            case "noir": case "noire": case "noirs": case "noires": case "black": return "noir";
            case "blanc": case "blanche": case "blancs": case "blanches": case "white": return "blanc";
            case "gris": case "grise": case "grises": case "grey": case "gray": return "gris";
            default: return null;
        }
    }

    /** Ressemblance 0..100 entre deux empreintes. */
    public static int similarity(long a, long b) { return Math.round(100f * (64 - Long.bitCount(a ^ b)) / 64f); }

    // ------------------------------------------------------------------ recherche par mots

    public static final class Hit {
        public final MediaItem item;
        public final float score;
        public final String why;

        Hit(MediaItem item, float score, String why) { this.item = item; this.score = score; this.why = why; }
    }

    /** Cherche chaque mot tapé dans le texte lu et dans les étiquettes de contenu (français ou anglais). */
    public static List<Hit> search(Context c, String query, List<MediaItem> all) {
        Map<String, Entry> idx = load(c);
        String q = norm(query);
        List<Hit> out = new ArrayList<>();
        if (q.isEmpty()) return out;
        String[] words = q.split(" ");
        // mots → étiquettes anglaises possibles
        List<Set<String>> wanted = new ArrayList<>();
        for (String w : words) wanted.add(labelsFor(w));
        for (MediaItem m : all) {
            Entry e = idx.get(m.path);
            float score = 0;
            boolean allWords = true;
            String why = null;
            for (int i = 0; i < words.length; i++) {
                String w = words[i];
                float best = 0;
                String reason = null;
                // recherche DANS l'image seulement (pas dans le nom du fichier)
                if (e == null) { allWords = false; break; }
                if (w.length() >= 2 && (" " + e.text + " ").contains(" " + w)) { best = 2f; reason = "texte"; }
                String col = colorWord(w);
                if (col != null && e.colors != null && !e.colors.isEmpty()) {
                    for (String cl : e.colors.split(",")) {
                        int colon = cl.lastIndexOf(':');
                        if (colon > 0 && cl.substring(0, colon).equals(col)) {
                            float share = 0.2f;
                            try { share = Float.parseFloat(cl.substring(colon + 1)); } catch (NumberFormatException ignored) { }
                            if (1f + share > best) { best = 1f + share; reason = "couleur"; }
                        }
                    }
                }
                if (!e.labels.isEmpty()) {
                    for (String lab : e.labels.split(",")) {
                        int colon = lab.lastIndexOf(':');
                        String name = colon > 0 ? lab.substring(0, colon) : lab;
                        float conf = 0.7f;
                        if (colon > 0) { try { conf = Float.parseFloat(lab.substring(colon + 1)); } catch (NumberFormatException ignored) { } }
                        if (wanted.get(i).contains(name) || (w.length() >= 4 && name.startsWith(w))) {
                            if (1f + conf > best) { best = 1f + conf; reason = "contenu"; }
                        }
                    }
                }
                if (best == 0) { allWords = false; break; }
                score += best;
                if (why == null) why = reason;
                else if (!why.equals(reason)) why = why + " + " + reason;
            }
            if (allWords) out.add(new Hit(m, score, why));
        }
        Collections.sort(out, (a, b) -> {
            int s = Float.compare(b.score, a.score);
            return s != 0 ? s : Long.compare(b.item.date, a.item.date);
        });
        return out;
    }

    /** Images qui ressemblent : empreinte proche, puis contenu commun (étiquettes). */
    public static List<Hit> similar(Context c, long hash, boolean hasHash, String labels, String excludePath, List<MediaItem> all) {
        Map<String, Entry> idx = load(c);
        Set<String> mine = labelNames(labels);
        List<Hit> out = new ArrayList<>();
        for (MediaItem m : all) {
            if (m.path.equals(excludePath)) continue;
            Entry e = idx.get(m.path);
            if (e == null) continue;
            float score = 0;
            String why = null;
            if (hasHash && e.hasHash) {
                int d = Long.bitCount(hash ^ e.hash);
                if (d <= 12) { score = 3f + (12 - d) / 4f; why = "très ressemblante (" + similarity(hash, e.hash) + " %)"; }
            }
            if (score == 0 && mine.size() > 0) {
                Set<String> theirs = labelNames(e.labels);
                int common = 0;
                for (String l : mine) if (theirs.contains(l)) common++;
                int union = mine.size() + theirs.size() - common;
                if (common >= 2 || (common == 1 && mine.size() == 1)) {
                    float jac = union == 0 ? 0 : (float) common / union;
                    if (jac >= 0.34f) { score = 1f + jac; why = "même contenu"; }
                }
            }
            if (score > 0) out.add(new Hit(m, score, why));
        }
        Collections.sort(out, (a, b) -> {
            int s = Float.compare(b.score, a.score);
            return s != 0 ? s : Long.compare(b.item.date, a.item.date);
        });
        return out;
    }

    static Set<String> labelNames(String labels) {
        Set<String> s = new HashSet<>();
        if (labels == null || labels.isEmpty()) return s;
        for (String lab : labels.split(",")) {
            int colon = lab.lastIndexOf(':');
            s.add(colon > 0 ? lab.substring(0, colon) : lab);
        }
        return s;
    }

    // ------------------------------------------------------------------ français → étiquettes du modèle (anglais)

    private static final Map<String, String[]> FR = new HashMap<>();

    private static void fr(String fr, String... en) { FR.put(norm(fr), en); }

    static {
        fr("plage", "beach", "sand", "sea", "swimwear");
        fr("mer", "sea", "beach", "surfing", "waterfall");
        fr("ocean", "sea", "beach");
        fr("sable", "sand", "beach");
        fr("piscine", "swimming pool", "pool", "swimwear");
        fr("maillot", "swimwear");
        fr("ciel", "sky", "cloud");
        fr("nuage", "cloud", "sky");
        fr("coucher", "sunset");
        fr("soleil", "sunset", "sky");
        fr("nuit", "night", "fireworks");
        fr("feu", "bonfire", "fireworks", "flame");
        fr("feux", "fireworks");
        fr("montagne", "mountain", "cliff", "glacier");
        fr("neige", "snow", "ski", "snowboarding");
        fr("ski", "ski", "snow");
        fr("lac", "lake", "river");
        fr("riviere", "river", "lake");
        fr("foret", "forest", "tree", "jungle");
        fr("arbre", "tree", "forest");
        fr("fleur", "flower", "petal", "garden", "plant");
        fr("plante", "plant", "flower", "garden");
        fr("jardin", "garden", "plant", "flower");
        fr("herbe", "grass", "lawn");
        fr("parc", "park", "playground", "grass");
        fr("ville", "city", "building", "skyscraper", "road", "street");
        fr("rue", "street", "road", "city");
        fr("route", "road", "highway");
        fr("batiment", "building", "skyscraper", "house");
        fr("immeuble", "building", "skyscraper");
        fr("maison", "house", "building", "room");
        fr("chambre", "bedroom", "bed", "room");
        fr("lit", "bed", "bedroom");
        fr("cuisine", "kitchen", "food", "cookware");
        fr("salle", "room");
        fr("canape", "couch", "sofa");
        fr("table", "table", "desk");
        fr("bureau", "desk", "computer", "office");
        fr("ordinateur", "computer", "laptop", "keyboard");
        fr("telephone", "mobile phone", "cell phone", "smartphone");
        fr("ecran", "screenshot", "computer", "television", "monitor");
        fr("capture", "screenshot");
        fr("television", "television", "monitor");
        fr("jeu", "video game", "toy", "game");
        fr("jeux", "video game", "toy", "game");
        fr("voiture", "car", "vehicle", "wheel", "tire");
        fr("auto", "car", "vehicle");
        fr("moto", "motorcycle", "vehicle");
        fr("velo", "bicycle", "cycling");
        fr("bus", "bus", "vehicle");
        fr("train", "train", "rail");
        fr("avion", "airplane", "aircraft", "airport");
        fr("bateau", "boat", "ship", "sailboat");
        fr("chien", "dog", "pet", "puppy");
        fr("chiot", "dog", "puppy");
        fr("chat", "cat", "pet", "kitten");
        fr("animal", "dog", "cat", "pet", "bird", "horse", "fish", "animal");
        fr("oiseau", "bird", "duck");
        fr("cheval", "horse");
        fr("poisson", "fish", "aquarium");
        fr("nourriture", "food", "dish", "meal", "cuisine", "dessert");
        fr("manger", "food", "dish", "meal");
        fr("repas", "food", "meal", "dish", "lunch", "dinner");
        fr("plat", "dish", "food");
        fr("pizza", "pizza", "food");
        fr("burger", "burger", "hamburger", "food");
        fr("gateau", "cake", "dessert", "food");
        fr("dessert", "dessert", "cake", "food");
        fr("pain", "bread", "baked goods");
        fr("fruit", "fruit", "food");
        fr("boisson", "drink", "beverage", "cup", "glass");
        fr("cafe", "coffee", "cup", "drink");
        fr("verre", "glass", "drink", "wine");
        fr("vin", "wine", "glass");
        fr("biere", "beer", "drink");
        fr("bebe", "baby", "child");
        fr("enfant", "child", "baby", "toddler");
        fr("personne", "person", "people", "selfie", "smile");
        fr("gens", "people", "crowd", "person");
        fr("foule", "crowd", "people", "event");
        fr("selfie", "selfie", "smile");
        fr("sourire", "smile", "selfie");
        fr("cheveux", "hair");
        fr("barbe", "beard", "moustache");
        fr("lunettes", "glasses", "sunglasses");
        fr("vetement", "clothing", "jacket", "shirt", "jeans", "dress");
        fr("habit", "clothing", "jacket", "shirt");
        fr("veste", "jacket", "coat");
        fr("robe", "dress");
        fr("chaussure", "shoe", "sneakers", "footwear");
        fr("basket", "sneakers", "shoe", "basketball");
        fr("sac", "bag", "handbag", "backpack");
        fr("montre", "watch", "jewellery");
        fr("bijou", "jewellery", "ring", "necklace");
        fr("fete", "party", "event", "balloon", "celebration");
        fr("anniversaire", "birthday", "cake", "party", "balloon");
        fr("noel", "christmas", "christmas tree");
        fr("mariage", "wedding", "bride", "dress");
        fr("concert", "concert", "musical instrument", "stage", "crowd");
        fr("musique", "musical instrument", "guitar", "piano", "concert");
        fr("guitare", "guitar", "musical instrument");
        fr("sport", "sports", "team", "ball", "stadium");
        fr("foot", "soccer", "football", "ball", "stadium");
        fr("football", "soccer", "football", "ball");
        fr("ballon", "ball", "balloon", "soccer");
        fr("stade", "stadium", "sports");
        fr("salle de sport", "gym", "exercise");
        fr("muscu", "gym", "exercise", "muscle");
        fr("livre", "book", "text");
        fr("papier", "paper", "document", "text");
        fr("document", "document", "paper", "text", "receipt");
        fr("ticket", "receipt", "ticket", "paper");
        fr("dessin", "drawing", "art", "cartoon", "illustration");
        fr("art", "art", "painting", "drawing");
        fr("tableau", "painting", "art");
        fr("dessin anime", "cartoon", "comics");
        fr("manga", "comics", "cartoon");
        fr("drapeau", "flag");
        fr("eglise", "church", "building");
        fr("mosquee", "mosque", "building");
        fr("monument", "monument", "building", "statue");
        fr("statue", "statue", "sculpture", "monument");
        fr("pont", "bridge");
        fr("magasin", "shop", "store", "market");
        fr("marche", "market");
        fr("argent", "money", "cash");
        fr("tatouage", "tattoo");
        fr("ongles", "nail", "manicure");
        fr("maquillage", "cosmetics", "makeup", "lipstick");
    }

    /** Étiquettes anglaises que peut viser un mot français (ou le mot lui-même, s'il est déjà en anglais). */
    static Set<String> labelsFor(String w) {
        Set<String> s = new HashSet<>();
        s.add(w);
        String[] en = FR.get(w);
        if (en == null && w.endsWith("s")) en = FR.get(w.substring(0, w.length() - 1)); // pluriel
        if (en == null && w.endsWith("x")) en = FR.get(w.substring(0, w.length() - 1));
        if (en != null) Collections.addAll(s, en);
        return s;
    }
}
