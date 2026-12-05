package com.galerie.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mémoire des regroupements « dossiers à 1 seul média » :
 * pour chaque média regroupé, son chemin actuel → son dossier d'origine.
 * Sert à tout remettre en dossiers plus tard.
 */
public final class Regroup {
    private Regroup() { }

    private static File file(Context c) { return new File(c.getFilesDir(), "regroup_history.tsv"); }

    /** chemin actuel → dossier d'origine */
    static synchronized Map<String, String> load(Context c) {
        Map<String, String> m = new LinkedHashMap<>();
        File f = file(c);
        if (!f.exists()) return m;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                int t = line.indexOf('\t');
                if (t > 0) m.put(line.substring(0, t), line.substring(t + 1));
            }
        } catch (Exception ignored) { }
        return m;
    }

    private static void save(Context c, Map<String, String> m) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file(c)), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : m.entrySet()) w.write(e.getKey() + "\t" + e.getValue() + "\n");
        } catch (Exception ignored) { }
    }

    /** Enregistre les déplacements [ancien chemin, nouveau chemin] d'un regroupement. */
    public static synchronized void record(Context c, List<String[]> moved) {
        Map<String, String> m = load(c);
        for (String[] p : moved) {
            File parent = new File(p[0]).getParentFile();
            if (parent == null) continue;
            String orig = m.remove(p[0]);          // déjà regroupé avant : garder le tout premier dossier
            m.put(p[1], orig != null ? orig : parent.getAbsolutePath());
        }
        save(c, m);
    }

    /** Suit les fichiers déplacés / renommés ailleurs dans l'appli. */
    public static synchronized void renamed(Context c, List<String> olds, List<String> news) {
        if (!file(c).exists() || olds == null || news == null) return;
        Map<String, String> m = load(c);
        boolean changed = false;
        for (int i = 0; i < olds.size() && i < news.size(); i++) {
            String orig = m.remove(olds.get(i));
            if (orig != null) { m.put(news.get(i), orig); changed = true; }
        }
        if (changed) save(c, m);
    }

    /** Nombre de médias qui peuvent encore retourner dans leur dossier. */
    public static int pending(Context c) {
        int n = 0;
        for (String p : load(c).keySet()) if (new File(p).exists()) n++;
        return n;
    }

    /** Remet les médias dans leurs dossiers d'origine (fil de fond). Renvoie [ancien, nouveau] pour chaque retour. */
    public static synchronized List<String[]> restore(Context c, java.util.function.IntConsumer tick) {
        Map<String, String> m = load(c);
        List<String[]> back = new ArrayList<>();
        Map<String, String> left = new LinkedHashMap<>();
        int i = 0;
        for (Map.Entry<String, String> e : m.entrySet()) {
            File src = new File(e.getKey());
            i++;
            if (tick != null && i % 5 == 0) tick.accept(i);
            if (!src.exists()) continue;                       // supprimé entre-temps : on oublie
            File dir = new File(e.getValue());
            if (!dir.isDirectory() && !dir.mkdirs()) { left.put(e.getKey(), e.getValue()); continue; }
            File dst = FileUtil.uniqueFile(dir, src.getName());
            if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst)) back.add(new String[]{src.getAbsolutePath(), dst.getAbsolutePath()});
            else left.put(e.getKey(), e.getValue());
        }
        // les dossiers de regroupement vidés disparaissent
        for (String[] p : back) {
            File d = new File(p[0]).getParentFile();
            if (d != null) FolderMerge.deleteIfEmpty(d);
        }
        save(c, left);
        if (tick != null) tick.accept(i);
        return back;
    }
}
