package com.galerie.app;

import android.content.Context;
import android.graphics.Bitmap;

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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Tri des captures d'écran : lit le texte de l'image (hors ligne), cherche un pseudo en mot entier, donne le dossier. */
public final class ScreenSort {
    private ScreenSort() { }

    public static final class Rule {
        public final String pseudo;
        public final String dir;
        public final String folded;

        public Rule(String pseudo, String dir) {
            this.pseudo = pseudo;
            this.dir = dir;
            this.folded = fold(pseudo);
        }
    }

    private static File rulesFile(Context c) { return new File(c.getFilesDir(), "pseudos.tsv"); }
    private static File cacheFile(Context c) { return new File(c.getFilesDir(), "ocr_cache.tsv"); }

    // ------------------------------------------------------------------ règles

    public static synchronized List<Rule> loadRules(Context c) {
        List<Rule> l = new ArrayList<>();
        File f = rulesFile(c);
        if (!f.isFile()) return l;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", 2);
                if (p.length == 2 && !p[0].isEmpty() && !p[1].isEmpty()) l.add(new Rule(p[0], p[1]));
            }
        } catch (IOException ignored) { }
        return l;
    }

    public static synchronized void saveRules(Context c, List<Rule> rules) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(rulesFile(c)), StandardCharsets.UTF_8)) {
            for (Rule r : rules) w.write(r.pseudo.replace('\t', ' ').replace('\n', ' ') + "\t" + r.dir + "\n");
        } catch (IOException ignored) { }
    }

    // ------------------------------------------------------------------ texte

    /**
     * Met le texte sous une forme comparable : minuscules, sans accents, espaces simplifiés,
     * et les confusions fréquentes de la lecture de texte sont écrasées (0=o ; 1, i, |, ! = l).
     */
    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        n = n.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(n.length());
        boolean space = true;
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (Character.isWhitespace(ch)) {
                if (!space) sb.append(' ');
                space = true;
                continue;
            }
            space = false;
            if (ch == '0') ch = 'o';
            else if (ch == '1' || ch == 'i' || ch == '|' || ch == '!') ch = 'l';
            sb.append(ch);
        }
        return sb.toString().trim();
    }

    private static boolean alnum(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    /** Le pseudo apparaît-il en entier (pas au milieu d'un mot plus long) ? Les deux textes sont déjà passés par fold(). */
    public static boolean containsWhole(String text, String pseudo) {
        if (pseudo.length() < 2) return false;
        int from = 0;
        while (true) {
            int i = text.indexOf(pseudo, from);
            if (i < 0) return false;
            int e = i + pseudo.length();
            boolean okBefore = true, okAfter = true;
            if (i > 0) {
                char b = text.charAt(i - 1);
                if (alnum(b)) okBefore = false;
                else if ((b == '.' || b == '-') && i > 1 && alnum(text.charAt(i - 2))) okBefore = false;
            }
            if (e < text.length()) {
                char a = text.charAt(e);
                if (alnum(a)) okAfter = false;
                else if ((a == '.' || a == '-') && e + 1 < text.length() && alnum(text.charAt(e + 1))) okAfter = false;
            }
            if (okBefore && okAfter) return true;
            from = i + 1;
        }
    }

    /** Règle qui correspond au texte, ou null. ambiguous[0] = true si deux dossiers différents correspondent. */
    public static Rule match(String foldedText, List<Rule> rules, boolean[] ambiguous) {
        Rule best = null;
        for (Rule r : rules) {
            if (!containsWhole(foldedText, r.folded)) continue;
            if (best == null) { best = r; continue; }
            if (best.dir.equals(r.dir)) continue;
            if (best.folded.contains(r.folded)) continue;           // « anna belle » l'emporte sur « anna »
            if (r.folded.contains(best.folded)) { best = r; continue; }
            if (ambiguous != null) ambiguous[0] = true;
            return null;
        }
        return best;
    }

    /** Dossiers qui contiennent des captures d'écran : nom avec « screenshot » ou « capture ». */
    public static boolean isScreenshot(MediaItem m) {
        if (m.video) return false;
        File p = new File(m.path).getParentFile();
        if (p == null) return false;
        String n = p.getName().toLowerCase(Locale.ROOT);
        return n.contains("screenshot") || n.contains("capture");
    }

    // ------------------------------------------------------------------ cache de lecture

    /** chemin -> {date de modification, texte déjà passé par fold()} */
    public static synchronized Map<String, String[]> loadCache(Context c) {
        Map<String, String[]> m = new HashMap<>();
        File f = cacheFile(c);
        if (!f.isFile()) return m;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", 3);
                if (p.length == 3) m.put(p[0], new String[]{p[1], p[2]});
            }
        } catch (IOException ignored) { }
        return m;
    }

    public static synchronized void saveCache(Context c, Map<String, String[]> m) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(cacheFile(c)), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String[]> e : m.entrySet()) {
                String t = e.getValue()[1];
                if (t.length() > 4000) t = t.substring(0, 4000);
                w.write(e.getKey().replace('\t', ' ') + "\t" + e.getValue()[0] + "\t" + t.replace('\t', ' ').replace('\n', ' ') + "\n");
            }
        } catch (IOException ignored) { }
    }

    // ------------------------------------------------------------------ lecture du texte (ML Kit, sur l'appareil)

    /** Texte brut de l'image, ou null si elle est illisible. À appeler hors du fil principal. */
    public static String ocr(TextRecognizer rec, File f) throws Exception {
        Bitmap bm = null;
        try {
            bm = FileUtil.decodeSampled(f, 1400, 1400);
            if (bm == null) return null;
            InputImage img = InputImage.fromBitmap(bm, 0);
            Text t = Tasks.await(rec.process(img), 60, TimeUnit.SECONDS);
            return t.getText();
        } finally {
            if (bm != null) bm.recycle();
        }
    }
}
