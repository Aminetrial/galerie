package com.galerie.app;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Coffre-fort : les éléments masqués sont déplacés dans un dossier caché (« .Galerie-coffre », avec .nomedia),
 * invisible pour cette galerie et pour les autres. Ils restent sur le téléphone (rien n'est perdu si l'appli est
 * désinstallée). Un index garde l'emplacement d'origine pour « Remettre à sa place ».
 */
public final class Vault {
    private Vault() { }

    private static final String INDEX = "index.tsv";

    public static File dir() {
        File d = new File(Environment.getExternalStorageDirectory(), ".Galerie-coffre");
        if (!d.isDirectory()) d.mkdirs();
        File nm = new File(d, ".nomedia");
        if (!nm.exists()) {
            try { nm.createNewFile(); } catch (IOException ignored) { }
        }
        return d;
    }

    /** Intention de déverrouillage (code, schéma ou mot de passe du téléphone), ou null si aucun verrouillage n'est configuré. */
    @SuppressWarnings("deprecation")
    public static Intent unlockIntent(Activity a) {
        KeyguardManager km = (KeyguardManager) a.getSystemService(Context.KEYGUARD_SERVICE);
        if (km == null || !km.isDeviceSecure()) return null;
        return km.createConfirmDeviceCredentialIntent("Coffre-fort", "Déverrouillez pour voir vos éléments masqués");
    }

    /** Masque un fichier : il va dans le coffre, dans un sous-dossier portant le nom de son dossier d'origine. */
    public static synchronized File hide(File src) {
        if (!src.isFile()) return null;
        File parent = src.getParentFile();
        String folder = parent != null ? parent.getName() : "Divers";
        if (folder.isEmpty() || folder.startsWith(".")) folder = "Divers";
        File d = new File(dir(), folder);
        if (!d.isDirectory() && !d.mkdirs()) return null;
        File dst = FileUtil.uniqueFile(d, src.getName());
        if (!(src.renameTo(dst) || FileUtil.copyThenDelete(src, dst))) return null;
        try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dir(), INDEX), true), StandardCharsets.UTF_8)) {
            w.write(dst.getAbsolutePath() + "\t" + src.getAbsolutePath() + "\n");
        } catch (IOException e) {
            // sans index on ne saurait plus où le remettre : on annule
            if (!dst.renameTo(src)) FileUtil.copyThenDelete(dst, src);
            return null;
        }
        return dst;
    }

    private static Map<String, String> loadIndex() {
        Map<String, String> m = new LinkedHashMap<>();
        File f = new File(dir(), INDEX);
        if (!f.isFile()) return m;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                int t = line.indexOf('\t');
                if (t > 0) m.put(line.substring(0, t), line.substring(t + 1));
            }
        } catch (IOException ignored) { }
        return m;
    }

    private static void saveIndex(Map<String, String> m) {
        File f = new File(dir(), INDEX);
        File tmp = new File(dir(), INDEX + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : m.entrySet()) w.write(e.getKey() + "\t" + e.getValue() + "\n");
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(f)) {
            f.delete();
            tmp.renameTo(f);
        }
    }

    /** Contenu du coffre, regroupé par dossier (le plus récent d'abord). */
    public static synchronized Map<String, List<File>> list() {
        Map<String, List<File>> out = new LinkedHashMap<>();
        File[] dirs = dir().listFiles();
        if (dirs == null) return out;
        List<File> ds = new ArrayList<>();
        for (File d : dirs) if (d.isDirectory()) ds.add(d);
        Collections.sort(ds, (a, b) -> FileUtil.naturalCompare(a.getName(), b.getName()));
        for (File d : ds) {
            File[] fs = d.listFiles();
            if (fs == null) continue;
            List<File> l = new ArrayList<>();
            for (File f : fs) if (f.isFile() && FileUtil.isMedia(f)) l.add(f);
            if (l.isEmpty()) { d.delete(); continue; }
            Collections.sort(l, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            out.put(d.getName(), l);
        }
        return out;
    }

    public static synchronized int count() {
        int n = 0;
        for (List<File> l : list().values()) n += l.size();
        return n;
    }

    /** Remet chaque fichier à son emplacement d'origine. Renvoie les nouveaux chemins (dans le même ordre ; null si échec). */
    public static synchronized List<String> restore(List<File> files) {
        Map<String, String> idx = loadIndex();
        List<String> out = new ArrayList<>();
        File fallback = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Restaurés");
        for (File f : files) {
            String orig = idx.get(f.getAbsolutePath());
            File target = orig != null ? new File(orig) : new File(fallback, f.getName());
            File parent = target.getParentFile();
            if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) { out.add(null); continue; }
            File dst = FileUtil.uniqueFile(parent, target.getName());
            if (f.renameTo(dst) || FileUtil.copyThenDelete(f, dst)) {
                idx.remove(f.getAbsolutePath());
                out.add(dst.getAbsolutePath());
            } else out.add(null);
            File d = f.getParentFile();
            if (d != null) FolderMerge.deleteIfEmpty(d);
        }
        saveIndex(idx);
        return out;
    }

    /** Oublie l'entrée d'index d'un fichier sorti du coffre autrement (corbeille…). */
    public static synchronized void forget(List<File> files) {
        Map<String, String> idx = loadIndex();
        for (File f : files) idx.remove(f.getAbsolutePath());
        saveIndex(idx);
    }

    /** Dossier d'origine affiché pour un fichier du coffre. */
    public static synchronized String originOf(File f) {
        String o = loadIndex().get(f.getAbsolutePath());
        if (o == null) return null;
        File p = new File(o).getParentFile();
        return p != null ? p.getAbsolutePath() : null;
    }
}
