package com.galerie.app;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Noms au format « pseudo (00001).jpg », « pseudo (00002).mp4 »…
 * Les fichiers déjà à ce format gardent leur numéro ; les autres prennent les suivants
 * (du plus ancien au plus récent), sans jamais écraser un nom existant.
 */
public final class PseudoRename {
    private PseudoRename() { }

    static String fmt(int n) { return String.format(Locale.ROOT, "%05d", n); }

    static String ext(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot) : "";
    }

    static String base(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static Pattern pattern(String pseudo) {
        // « amine (00001) » ou « amine (00001)_plage_soiree » (mots-clés après le numéro)
        return Pattern.compile("^" + Pattern.quote(pseudo) + " \\((\\d+)\\)(_.*)?$", Pattern.CASE_INSENSITIVE);
    }

    /** Plus grand numéro « pseudo (N) » déjà présent dans le dossier (0 s'il n'y en a pas). */
    public static int maxNumber(File dir, String pseudo) {
        int max = 0;
        File[] fs = dir.listFiles();
        if (fs == null) return 0;
        Pattern p = pattern(pseudo);
        for (File f : fs) {
            Matcher m = p.matcher(base(f.getName()));
            if (m.matches()) {
                try { max = Math.max(max, Integer.parseInt(m.group(1))); } catch (NumberFormatException ignored) { }
            }
        }
        return max;
    }

    /** « _plage_soiree » : les mots-clés du nom actuel, à garder après le numéro (vide s'il n'y en a pas). */
    public static String keywordSuffix(String fileName, List<String> known) {
        if (known == null || known.isEmpty()) return "";
        List<String> w = KeywordRename.wordsIn(fileName, known);
        StringBuilder sb = new StringBuilder();
        for (String x : w) sb.append('_').append(x);
        return sb.toString();
    }

    /** Déjà au format « pseudo (N)[_mots] » ? */
    public static boolean isFormatted(String fileName, String pseudo) {
        return pattern(pseudo).matcher(base(fileName)).matches();
    }

    /** Nom libre « pseudo (N)_mots.ext » à partir de next[0] (qui avance). */
    public static File nextFree(File dir, String pseudo, String suffix, String ext, int[] next) {
        while (true) {
            next[0]++;
            File f = new File(dir, pseudo + " (" + fmt(next[0]) + ")" + suffix + ext);
            if (!f.exists()) return f;
        }
    }

    public static File nextFree(File dir, String pseudo, String ext, int[] next) { return nextFree(dir, pseudo, "", ext, next); }

    /** Plan [ancien, nouveau] pour renommer les médias d'un dossier au format « pseudo (00001) ». */
    public static List<String[]> planFolder(File dir, String pseudo, List<MediaItem> items, List<String> known) {
        List<String[]> plan = new ArrayList<>();
        if (pseudo == null || pseudo.trim().isEmpty()) return plan;
        Pattern p = pattern(pseudo);
        List<MediaItem> todo = new ArrayList<>();
        for (MediaItem m : items) {
            File f = new File(m.path);
            if (!dir.equals(f.getParentFile())) continue;
            if (!p.matcher(base(f.getName())).matches()) todo.add(m);    // déjà au bon format : on n'y touche pas
        }
        Collections.sort(todo, (a, b) -> Long.compare(a.date, b.date)); // le plus ancien = le plus petit numéro
        int[] next = { maxNumber(dir, pseudo) };
        Set<String> taken = new HashSet<>();
        for (MediaItem m : todo) {
            File src = new File(m.path);
            File dst;
            String suf = keywordSuffix(src.getName(), known);   // amine_plage_soiree.jpg → amine (00004)_plage_soiree.jpg
            do { dst = nextFree(dir, pseudo, suf, ext(src.getName()), next); } while (taken.contains(dst.getName().toLowerCase(Locale.ROOT)));
            taken.add(dst.getName().toLowerCase(Locale.ROOT));
            plan.add(new String[]{src.getAbsolutePath(), dst.getAbsolutePath()});
        }
        return plan;
    }

    /** Applique le plan (fil de fond). Renvoie ce qui a vraiment été renommé. */
    public static List<String[]> apply(List<String[]> plan, java.util.function.IntConsumer tick) {
        List<String[]> done = new ArrayList<>();
        int i = 0;
        for (String[] p : plan) {
            File src = new File(p[0]), dst = new File(p[1]);
            if (src.exists() && !dst.exists() && src.renameTo(dst)) done.add(p);
            i++;
            if (tick != null && i % 20 == 0) tick.accept(i);
        }
        return done;
    }

    // ------------------------------------------------------------------ annuler le dernier renommage

    private static File lastFile(Context c) { return new File(c.getFilesDir(), "last_numbered_rename.tsv"); }

    public static void saveLast(Context c, List<String[]> done) {
        try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(lastFile(c)), java.nio.charset.StandardCharsets.UTF_8)) {
            for (String[] p : done) w.write(p[0] + "\t" + p[1] + "\n");
        } catch (Exception ignored) { }
    }

    /** [ancien, nouveau] du dernier renommage encore annulable (fichiers toujours là). */
    public static List<String[]> loadLast(Context c) {
        List<String[]> out = new ArrayList<>();
        File f = lastFile(c);
        if (!f.exists()) return out;
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                int t = line.indexOf('\t');
                if (t > 0 && new File(line.substring(t + 1)).exists()) out.add(new String[]{line.substring(0, t), line.substring(t + 1)});
            }
        } catch (Exception ignored) { }
        return out;
    }

    public static void clearLast(Context c) { lastFile(c).delete(); }
}
