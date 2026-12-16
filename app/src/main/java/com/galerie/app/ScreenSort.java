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
        /** pseudos (forme simplifiée) réunis dans ce groupe */
        public final Set<String> keys = new HashSet<>();

        Group(String name) {
            this.name = name;
        }
    }

    private static final Pattern TOKEN = Pattern.compile("^[A-Za-z0-9._]{3,30}$");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s•·|,;:()\\[\\]{}\"“”«»<>/!?]+");
    /** « 9min », « 3h », « 2sem », « 12s », « 5j »… : des durées, pas des pseudos */
    private static final Pattern TIME = Pattern.compile("^\\d+(s|sec|secs|min|mins|mn|m|h|hr|hrs|j|d|w|sem|mo|mois|an|ans|y|yr|yrs)$", Pattern.CASE_INSENSITIVE);
    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "instagram", "facebook", "twitter", "snapchat", "tiktok", "youtube", "whatsapp", "messenger", "threads",
            "suivre", "suivl", "suivls", "abonne", "abonnes", "abonnement", "abonnements", "follow", "followlng", "followers",
            "reels", "reel", "story", "storles", "storys", "repondre", "reply", "envoyer", "message", "messages",
            "commentalres", "commentalre", "comments", "volr", "plus", "more", "tradulre", "traductlon", "sponsorlse",
            "sponsored", "publlclte", "accuell", "home", "recherche", "search", "proflle", "proflls", "publlcatlon",
            "publlcatlons", "posts", "post", "modlfler", "partager", "share", "enreglstrer", "save", "llke", "llkes",
            "alme", "vues", "vue", "vlews", "jalme", "http", "https", "www", "com", "audlo", "orlglnal", "muslque",
            "photo", "photos", "vldeo", "vldeos", "llve", "dlrect", "vous", "pour", "avec", "dans", "tout", "tous",
            "mercl", "bonjour", "salut", "lundl", "mardl", "mercredl", "jeudl", "vendredl", "samedl", "dlmanche",
            "hler", "demaln", "aujourd", "mlnutes", "mlnute", "heures", "heure", "jours", "jour", "semalne", "semalnes",
            "mln", "sec", "secondes", "wlfl", "lte", "orange", "free", "sfr", "bouygues", "androld", "xlaoml", "lphone",
            "ajouter", "creer", "nouveau", "nouvelle", "maintenant", "now", "enllgne", "online", "actlf", "actlve",
            "envoye", "seen", "vu", "lu", "sulvant", "sulvante", "suggestlons", "suggere", "amls", "frlends", "notes"));

    // ------------------------------------------------------------------ texte

    /** Minuscules, sans accents ; 0=o ; 1, i, |, ! = l (confusions fréquentes de la lecture de texte). */
    /** Comparaison exacte (noms de fichiers) : seulement les majuscules et le @ du début ignorés (amine1 ≠ aminel). */
    public static String strictKey(String s) {
        if (s == null) return "";
        return s.replaceAll("^@+", "").trim().toLowerCase(Locale.ROOT);
    }

    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        n = n.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (ch == '@') continue;          // « @amine » = « amine »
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

    private static boolean hasDigit(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isDigit(s.charAt(i))) return true;
        return false;
    }

    /** Garde le meilleur candidat parmi plusieurs lectures (bandes haut / bas, passe contrastée). */
    static final class Collector {
        String best = "";
        float bestScore = 0f;
        final int w, h;

        Collector(int w, int h) { this.w = w; this.h = h; }

        /** text lu sur une bande commençant à offsetY (pixels de l'image), agrandie d'un facteur scale. */
        void add(Text text, int offsetY, float scale) {
            if (text == null) return;
            for (Text.TextBlock block : text.getTextBlocks()) {
                for (Text.Line line : block.getLines()) {
                    Rect r = line.getBoundingBox();
                    if (r == null) continue;
                    float cy = (offsetY + (r.top + r.bottom) / 2f / scale) / h;
                    float cx = r.left / scale / w;
                    float lineH = (r.bottom - r.top) / scale / h;
                    float zone;
                    if (cy < 0.035f || cy > 0.965f) continue;            // barre d'état / navigation
                    if (cy <= 0.25f) zone = 3f - cy / 0.25f;              // haut : 3 (tout en haut) -> 2
                    else if (cy >= 0.68f) zone = 1.6f + (cy - 0.68f);     // bas (reels, vidéos)
                    else continue;
                    for (String raw : SEPARATORS.split(line.getText())) {
                        String t = raw;
                        if (t.startsWith("@")) t = t.substring(1);
                        while (t.endsWith(".") || t.endsWith("-")) t = t.substring(0, t.length() - 1);
                        if (!TOKEN.matcher(t).matches()) continue;
                        if (TIME.matcher(t).matches()) continue;
                        if (letters(t) < 2 || t.contains("..") || t.startsWith(".")) continue;
                        String lower = t.toLowerCase(Locale.ROOT);
                        if (lower.contains(".com") || lower.startsWith("www") || lower.endsWith(".fr")) continue;
                        if (STOP.contains(fold(t))) continue;
                        float score = zone;
                        if (cx < 0.5f) score += 1f;
                        if (t.indexOf('_') >= 0 || t.indexOf('.') >= 0) score += 1.2f;
                        else if (hasDigit(t)) score += 0.5f;
                        if (t.length() >= 5) score += 0.3f;
                        if (lineH > 0.045f) score -= 0.8f;                // très gros texte : plutôt un titre
                        if (score > bestScore) { bestScore = score; best = t; }
                    }
                }
            }
        }

        Detection result() {
            if (bestScore < 2.6f) return new Detection("", bestScore);
            return new Detection(best, bestScore);
        }
    }

    // ------------------------------------------------------------------ lecture (ML Kit, sur l'appareil)

    private static Text ocr(TextRecognizer rec, Bitmap b) throws Exception {
        return Tasks.await(rec.process(InputImage.fromBitmap(b, 0)), 60, TimeUnit.SECONDS);
    }

    /** Bande [y0, y1) de l'image, agrandie si besoin pour que le petit texte soit bien lu ; contraste renforcé si demandé. */
    private static Bitmap band(Bitmap src, int y0, int y1, float scale, boolean contrast) {
        int h = Math.max(1, y1 - y0);
        int ow = Math.max(1, Math.round(src.getWidth() * scale)), oh = Math.max(1, Math.round(h * scale));
        Bitmap out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(out);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        if (contrast) {
            // gris + contraste fort : aide sur les captures pâles (plein jour) ou floues
            android.graphics.ColorMatrix gray = new android.graphics.ColorMatrix();
            gray.setSaturation(0f);
            float k = 1.9f, t = (-0.5f * k + 0.5f) * 255f;
            android.graphics.ColorMatrix con = new android.graphics.ColorMatrix(new float[]{
                    k, 0, 0, 0, t, 0, k, 0, 0, t, 0, 0, k, 0, t, 0, 0, 0, 1, 0});
            gray.postConcat(con);
            p.setColorFilter(new android.graphics.ColorMatrixColorFilter(gray));
        }
        c.drawBitmap(src, new Rect(0, y0, src.getWidth(), y0 + h), new Rect(0, 0, ow, oh), p);
        return out;
    }

    /**
     * Vidéo (TikTok…) : lit le filigrane « @pseudo » sur quelques images de la vidéo (début, milieu, fin, écran final).
     * Le « @pseudo » vu le plus souvent gagne. À appeler hors du fil principal.
     */
    public static Detection readVideo(TextRecognizer rec, File f) throws Exception {
        android.media.MediaMetadataRetriever mr = new android.media.MediaMetadataRetriever();
        try {
            mr.setDataSource(f.getAbsolutePath());
            long dur = 0;
            try { dur = Long.parseLong(mr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)); } catch (Throwable ignored) { }
            long[] at = dur > 3000
                    ? new long[]{1000, dur / 4, dur / 2, dur * 3 / 4, Math.max(0, dur - 1500)}
                    : new long[]{Math.max(0, dur / 2)};
            Map<String, Integer> votes = new HashMap<>();
            Map<String, String> shown = new HashMap<>();
            for (long ms : at) {
                Bitmap fr = null;
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 27)
                        fr = mr.getScaledFrameAtTime(ms * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 1280);
                    else fr = mr.getFrameAtTime(ms * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                } catch (Throwable ignored) { }
                if (fr == null) continue;
                Text t;
                try { t = ocr(rec, fr); } finally { fr.recycle(); }
                if (t == null) continue;
                boolean afterLogo = false;
                for (Text.TextBlock block : t.getTextBlocks()) {
                    for (Text.Line line : block.getLines()) {
                        String lt = line.getText();
                        boolean logo = lt.toLowerCase(Locale.ROOT).replace(" ", "").contains("tiktok");
                        boolean under = afterLogo;           // ligne juste sous le logo « TikTok »
                        afterLogo = logo;
                        if (logo) continue;
                        for (String raw : SEPARATORS.split(lt)) {
                            String w;
                            if (raw.startsWith("@") || raw.startsWith("©") || raw.startsWith("®")) w = raw.substring(1);   // « @pseudo » (le @ parfois lu © ou ®)
                            else if (under) w = raw;          // sous le logo, même si le @ n'a pas été lu
                            else continue;
                            under = false;
                            while (w.endsWith(".") || w.endsWith("-")) w = w.substring(0, w.length() - 1);
                            if (!TOKEN.matcher(w).matches() || letters(w) < 2) continue;
                            String k = w.toLowerCase(Locale.ROOT);
                            Integer v = votes.get(k);
                            votes.put(k, v == null ? 1 : v + 1);
                            if (!shown.containsKey(k)) shown.put(k, w);
                        }
                    }
                }
            }
            String best = "";
            int bv = 0;
            for (Map.Entry<String, Integer> e : votes.entrySet()) if (e.getValue() > bv) { bv = e.getValue(); best = shown.get(e.getKey()); }
            return bv == 0 ? new Detection("", 0f) : new Detection(best, 2.6f + bv);
        } finally {
            try { mr.release(); } catch (Throwable ignored) { }
        }
    }

    /** Lit l'image et devine le pseudo. À appeler hors du fil principal. */
    public static Detection read(TextRecognizer rec, File f) throws Exception {
        Bitmap bm = null;
        try {
            bm = FileUtil.decodeSampled(f, 1080, 1080);
            if (bm == null) return null;
            if (bm.getWidth() > 1440) {
                float k = 1440f / bm.getWidth();
                Bitmap sc = Bitmap.createScaledBitmap(bm, 1440, Math.max(1, Math.round(bm.getHeight() * k)), true);
                if (sc != bm) { bm.recycle(); bm = sc; }
            }
            final int W = bm.getWidth(), H = bm.getHeight();
            final float scale = Math.min(2f, Math.max(1f, 1400f / W));
            Collector col = new Collector(W, H);
            int t0 = Math.round(H * 0.035f), t1 = Math.round(H * 0.25f);
            int b0 = Math.round(H * 0.68f), b1 = Math.round(H * 0.965f);
            Bitmap top = band(bm, t0, t1, scale, false);
            try { col.add(ocr(rec, top), t0, scale); } finally { top.recycle(); }
            if (col.bestScore < 4f) {
                Bitmap bot = band(bm, b0, b1, scale, false);
                try { col.add(ocr(rec, bot), b0, scale); } finally { bot.recycle(); }
            }
            if (col.bestScore < 3.2f) {
                Bitmap topC = band(bm, t0, t1, scale, true);
                try { col.add(ocr(rec, topC), t0, scale); } finally { topC.recycle(); }
            }
            return col.result();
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
    private static final java.util.Set<String> GENERIC_NAMES = new java.util.HashSet<>(java.util.Arrays.asList(
            "vid", "video", "videos", "img", "image", "mov", "movie", "clip", "film", "pxl", "dsc", "dcim", "camera",
            "screenrecorder", "screenrecord", "screen", "recording", "record", "enregistrement", "capture", "screenshot",
            "snapchat", "snap", "tiktok", "snaptik", "ssstik", "musicaldown", "instagram", "insta", "reel", "reels",
            "whatsapp", "wa", "telegram", "facebook", "fb", "twitter", "x", "download", "telechargement", "savefrom",
            "y2mate", "inshot", "capcut", "trim", "edit", "export", "output", "temp", "tmp", "new", "copie", "copy",
            "received", "photo", "photos", "pic", "pics", "picture", "wallpaper", "file", "fichier", "document", "doc", "scan",
            "mms", "signal", "messenger", "viber", "skype", "discord", "pinterest", "imgur", "gif", "sticker", "thumb",
            "thumbnail", "cover", "avatar", "profile", "story", "stories", "status", "camera", "cam", "burst", "portrait",
            "panorama", "pano", "selfie", "lmc", "gcam", "mvimg", "picsart", "snapseed", "lightroom", "canva", "remini",
            "faceapp", "beautycam", "meitu", "b612", "vsco", "photoroom", "collage", "edited", "untitled", "sans titre"));

    /**
     * Pseudo lu dans le nom d'une vidéo : amine_72847282.mp4 → amine ; amine_plage_2.mp4 → amine.
     * null si le nom n'a pas de pseudo (VID_20240101_1234.mp4, Snapchat-12345.mp4, 98765.mp4…).
     */
    /** Préfixes ajoutés par des applis de téléchargement devant le vrai pseudo. */
    static final String[] APP_PREFIXES = { "ahatik" };

    /** « ahatik_lea_plage » → « lea_plage » ; le nom sans préfixe reste tel quel. */
    public static String stripAppPrefix(String base) {
        String b = base;
        boolean again = true;
        while (again) {
            again = false;
            for (String pre : APP_PREFIXES) {
                if (b.length() >= pre.length() && b.regionMatches(true, 0, pre, 0, pre.length())
                        && (b.length() == pre.length() || "_-. @".indexOf(b.charAt(pre.length())) >= 0)) {
                    b = b.substring(pre.length());
                    if (!b.isEmpty() && "_-. ".indexOf(b.charAt(0)) >= 0) b = b.substring(1);   // ahatik__amine → _amine
                    b = b.replaceAll("^@+", "");
                    again = true;
                }
            }
        }
        return b;
    }

    // motifs compilés une seule fois (lecture des pseudos de milliers de fichiers)
    private static final java.util.regex.Pattern ID_SEP = java.util.regex.Pattern.compile("_(?=\\d{4,}(?![\\p{L}\\d]))");
    private static final java.util.regex.Pattern P0 = java.util.regex.Pattern.compile("^[_.]+");
    private static final java.util.regex.Pattern P1 = java.util.regex.Pattern.compile("[^\\p{L}].*$");
    private static final java.util.regex.Pattern P2 = java.util.regex.Pattern.compile("\\D");
    private static final java.util.regex.Pattern P3 = java.util.regex.Pattern.compile("\\D+");
    private static final java.util.regex.Pattern P4 = java.util.regex.Pattern.compile("[^\\p{L}\\d]");
    private static final java.util.regex.Pattern P5 = java.util.regex.Pattern.compile("\\s*[(\\[]\\d+[)\\]]");
    private static final java.util.regex.Pattern P6 = java.util.regex.Pattern.compile("(?i)[\\s_-]*(-\\s*)?(copie|copy)(\\s*\\d+)?$");
    private static final java.util.regex.Pattern P7 = java.util.regex.Pattern.compile("^[@\\s]+");
    private static final java.util.regex.Pattern P8 = java.util.regex.Pattern.compile("[_\\-. ]\\d+$");
    private static final java.util.regex.Pattern P9 = java.util.regex.Pattern.compile("[\\s\\-]+$");
    private static final java.util.regex.Pattern P10 = java.util.regex.Pattern.compile(".*\\p{L}.*");
    private static final java.util.regex.Pattern P11 = java.util.regex.Pattern.compile(".*(19|20)\\d\\d(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01]).*");
    private static final java.util.regex.Pattern P12 = java.util.regex.Pattern.compile("^[_.@]*\\p{L}.*");

    public static String pseudoFromName(String path, List<String> knownWords) {
        String name = new File(path).getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String p = cleanPseudo(base, knownWords);
        if (p.length() < 2) return null;
        String core = P0.matcher(p).replaceAll("");
        if (core.length() < 2) return null;
        String first = core.split("[_\\-. ]+")[0].toLowerCase(Locale.ROOT);
        if (GENERIC_NAMES.contains(first)) return null;
        String lead = P1.matcher(first).replaceAll("");        // VID20240101123456 → vid
        if (GENERIC_NAMES.contains(lead) && P2.matcher(first).replaceAll("").length() >= 6) return null;
        if (!P10.matcher(p).matches()) return null;            // que des chiffres
        if (P11.matcher(p).matches() && !P12.matcher(p).matches()) return null;   // une date (20240101) : pas un pseudo
        String digits = P3.matcher(p).replaceAll("");
        // code aléatoire (a8f3k2931b : lettres et chiffres mélangés) ; « amine272727 » (lettres puis chiffres) reste un pseudo
        int switches = 0;
        String alnum = P4.matcher(p).replaceAll("");
        for (int i = 1; i < alnum.length(); i++) if (Character.isDigit(alnum.charAt(i)) != Character.isDigit(alnum.charAt(i - 1))) switches++;
        if (digits.length() >= 5 && digits.length() * 2 >= alnum.length() && switches >= 3) return null;
        return p;
    }

    /**
     * Pseudo tiré d'un nom (sans extension). Le pseudo garde ses « _ » / « . » / chiffres du début ou de la fin
     * (_amine, amine_, 1amine, amine.) ; on enlève : @ devant, préfixe d'appli « ahatik_ » (un seul « _ »),
     * « (00001) », copie, mots-clés connus à la fin, et le numéro d'identifiant final
     * après UN séparateur (amine_27732 → amine, amine__27732 → amine_). Les chiffres collés font partie du pseudo (amine272727).
     * « » si rien ne reste.
     */
    public static String cleanPseudo(String base, List<String> knownWords) {
        List<String> known = knownWords == null ? new ArrayList<>() : knownWords;
        String b = P5.matcher(base).replaceAll("");   // « lea (00001) », « lea [3] »
        b = P6.matcher(b).replaceAll("");
        b = P7.matcher(b).replaceAll("");
        String before = b;
        b = stripAppPrefix(b);
        b = P7.matcher(b).replaceAll("");
        // « pseudo_727382848383… » : le « _ » juste avant le numéro (4 chiffres ou plus) sépare ; tout ce qui est avant = pseudo
        // (0amine_727382848383_n → 0amine ; 0amine__727382848383 → 0amine_ ; amine_2024abc : pas un numéro, gardé)
        java.util.regex.Matcher idm = ID_SEP.matcher(b);
        while (idm.find()) {
            String head = b.substring(0, idm.start());
            if (P10.matcher(head).matches()) { b = head; break; }
        }
        final boolean fromApp = !b.equals(P7.matcher(before).replaceAll(""));   // « ahatik_… » : tout ce qui suit est le pseudo
        boolean changed = true;
        while (changed && !b.isEmpty()) {
            changed = false;
            String n = P8.matcher(b).replaceAll("");          // _27732, .123, -5 (un seul séparateur) ; chiffres collés = pseudo (amine272727)
            if (!fromApp && !n.equals(b) && P10.matcher(n).matches()) { b = n; changed = true; continue; }
            for (String k : known) {
                if (k.isEmpty()) continue;
                int cut = b.length() - k.length() - 1;
                if (cut > 0 && b.regionMatches(true, cut + 1, k, 0, k.length()) && "_- .".indexOf(b.charAt(cut)) >= 0
                        && P10.matcher(b.substring(0, cut)).matches()) {
                    b = b.substring(0, cut);
                    changed = true;
                    break;
                }
            }
        }
        return P9.matcher(b).replaceAll("").replaceAll("^[\\s\\-]+", "");
    }

    /**
     * « ahatik_lea » → « ahatik » quand « ahatik » est déjà un pseudo connu (autre fichier, dossier existant) :
     * le reste du nom n'est qu'un ajout. roots = pseudos connus (repliés avec fold).
     */
    public static String rootPseudo(String p, java.util.Set<String> roots) {
        String[] parts = p.split("(?<=[_\\-. ])");
        if (parts.length < 2) return p;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            sb.append(parts[i]);
            String cand = sb.toString().replaceAll("[_\\-. ]+$", "");
            if (cand.length() >= 2 && roots.contains(fold(cand))) return cand;
        }
        return p;
    }

    public static List<Group> group(Map<MediaItem, String> pseudoByItem) { return group(pseudoByItem, true); }

    private static String digitsOf(String s) { return s.replaceAll("\\D+", ""); }

    /** fuzzy = réunir les écritures presque pareilles (erreurs de lecture) ; false = noms exacts (nom des fichiers). */
    public static List<Group> group(Map<MediaItem, String> pseudoByItem, boolean fuzzy) {
        // 1) par pseudo exact (après fold)
        Map<String, List<MediaItem>> byKey = new HashMap<>();
        Map<String, Map<String, Integer>> spellings = new HashMap<>();
        for (Map.Entry<MediaItem, String> e : pseudoByItem.entrySet()) {
            String p = e.getValue();
            String key = fuzzy ? fold(p) : strictKey(p);   // nom des fichiers : pseudo exact à 100 %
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
                if (!fuzzy) break;
                if (!digitsOf(r).equals(digitsOf(k))) continue;   // amine93 ≠ amine94 : chiffres différents = pseudos différents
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
            for (MediaItem m : e.getValue()) {
                String ps = pseudoByItem.get(m);
                if (ps != null) g.keys.add(fold(ps));
            }
            out.add(g);
        }
        Collections.sort(out, (a, b) -> b.items.size() - a.items.size());
        return out;
    }

    private static String folderName(String pseudo) {
        String n = pseudo.replaceAll("[\\\\/:*?\"<>|\\u0000]", "_");
        n = n.replaceAll("^[@\\s]+", "");   // pas de @ devant le nom du dossier
        n = n.replaceAll("\\s*[(\\[]\\d+[)\\]]", "").trim();   // jamais de « (1) » dans un nom de dossier
        while (n.startsWith(".")) n = n.substring(1);
        if (n.isEmpty()) n = "pseudo";
        return n;
    }

    // ------------------------------------------------------------------ destinations choisies (renommer, dossier existant, fusion)

    private static File destFile(Context c) { return new File(c.getFilesDir(), "pseudo_dest.tsv"); }

    /** pseudo simplifié -> dossier choisi par l'utilisateur ; s'applique aussi aux analyses suivantes. */
    public static synchronized Map<String, String> loadDest(Context c) {
        Map<String, String> m = new HashMap<>();
        File f = destFile(c);
        if (!f.isFile()) return m;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", 2);
                if (p.length == 2) m.put(p[0], p[1]);
            }
        } catch (IOException ignored) { }
        return m;
    }

    public static synchronized void saveDest(Context c, Map<String, String> m) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(destFile(c)), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : m.entrySet()) w.write(e.getKey() + "\t" + e.getValue() + "\n");
        } catch (IOException ignored) { }
    }

    // ------------------------------------------------------------------ pseudos ignorés, dernier rangement

    private static File ignoreFile(Context c) { return new File(c.getFilesDir(), "pseudo_ignore.txt"); }
    private static File lastMoveFile(Context c) { return new File(c.getFilesDir(), "last_move.tsv"); }

    public static synchronized Set<String> loadIgnore(Context c) {
        Set<String> out = new HashSet<>();
        File f = ignoreFile(c);
        if (!f.isFile()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) if (!line.isEmpty()) out.add(line);
        } catch (IOException ignored) { }
        return out;
    }

    public static synchronized void addIgnore(Context c, Set<String> keys) {
        Set<String> all = loadIgnore(c);
        all.addAll(keys);
        try (Writer w = new OutputStreamWriter(new FileOutputStream(ignoreFile(c)), StandardCharsets.UTF_8)) {
            for (String k : all) w.write(k + "\n");
        } catch (IOException ignored) { }
    }

    /** Mémorise le dernier rangement (ancien chemin, nouveau chemin) pour pouvoir l'annuler. */
    // ------------------------------------------------------------------ historique complet (tout remettre comme avant)

    private static File journalFile(Context c) { return new File(c.getFilesDir(), "move_journal.tsv"); }

    /** chemin actuel → chemin d'origine (avant le tout premier rangement) */
    public static synchronized Map<String, String> loadJournal(Context c) {
        Map<String, String> m = new LinkedHashMap<>();
        File f = journalFile(c);
        if (!f.isFile()) return m;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", 2);
                if (p.length == 2 && !p[0].equals(p[1])) m.put(p[0], p[1]);
            }
        } catch (IOException ignored) { }
        return m;
    }

    private static void saveJournal(Context c, Map<String, String> m) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(journalFile(c)), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : m.entrySet()) {
                if (e.getKey().equals(e.getValue())) continue;
                w.write(e.getKey().replace('\t', ' ') + "\t" + e.getValue().replace('\t', ' ') + "\n");
            }
        } catch (IOException ignored) { }
    }

    /** Après un rangement : on retient d'où vient chaque fichier (le tout premier endroit). */
    private static void journalRecord(Context c, List<String> olds, List<String> news) {
        Map<String, String> m = loadJournal(c);
        for (int i = 0; i < olds.size() && i < news.size(); i++) {
            if (m.containsKey(news.get(i))) continue;          // déjà suivi (rangé avant) : on garde l'origine
            m.put(news.get(i), olds.get(i));
        }
        saveJournal(c, m);
    }

    /** Renommage / déplacement ailleurs : le suivi suit le fichier. */
    private static void journalRenamed(Context c, List<String> olds, List<String> news) {
        if (!journalFile(c).isFile()) return;
        Map<String, String> m = loadJournal(c);
        boolean changed = false;
        for (int i = 0; i < olds.size() && i < news.size(); i++) {
            String orig = m.remove(olds.get(i));
            if (orig != null) { m.put(news.get(i), orig); changed = true; }
        }
        if (changed) saveJournal(c, m);
    }

    public static synchronized int journalCount(Context c) { return loadJournal(c).size(); }

    public static synchronized void clearJournal(Context c) { journalFile(c).delete(); }

    public static synchronized void saveLastMove(Context c, List<String> oldPaths, List<String> newPaths) {
        journalRecord(c, oldPaths, newPaths);
        try (Writer w = new OutputStreamWriter(new FileOutputStream(lastMoveFile(c)), StandardCharsets.UTF_8)) {
            for (int i = 0; i < oldPaths.size(); i++) {
                w.write(oldPaths.get(i).replace('\t', ' ') + "\t" + newPaths.get(i).replace('\t', ' ') + "\n");
            }
        } catch (IOException ignored) { }
    }

    public static synchronized List<String[]> loadLastMove(Context c) {
        List<String[]> out = new ArrayList<>();
        File f = lastMoveFile(c);
        if (!f.isFile()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", 2);
                if (p.length == 2) out.add(p);
            }
        } catch (IOException ignored) { }
        return out;
    }

    public static synchronized boolean hasLastMove(Context c) {
        return !loadLastMove(c).isEmpty();
    }

    public static synchronized void clearLastMove(Context c) {
        //noinspection ResultOfMethodCallIgnored
        lastMoveFile(c).delete();
    }

    // ------------------------------------------------------------------ mémoire des lectures

    private static File cacheFile(Context c) { return new File(c.getFilesDir(), "pseudo_cache2.tsv"); }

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
        Regroup.renamed(c, oldPaths, newPaths);
        journalRenamed(c, oldPaths, newPaths);
        SearchIndex.movedAll(c, oldPaths, newPaths);   // recherche dans les images : l'analyse suit le fichier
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
