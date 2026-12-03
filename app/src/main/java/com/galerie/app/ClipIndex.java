package com.galerie.app;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Vecteurs « mode » des images (512 octets chacun). Fichier en ajout : chaque analyse ajoute des lignes,
 * la plus récente l'emporte ; le fichier est recompacté quand il contient trop de doublons.
 */
public final class ClipIndex {
    private ClipIndex() { }

    public static final class Rec {
        public long mtime;
        public byte[] v;
    }

    private static final String FILE = "clip_index.bin";
    private static volatile Map<String, Rec> cache;
    private static final List<Object[]> pending = new ArrayList<>();

    public static synchronized Map<String, Rec> load(Context c) {
        if (cache != null) return cache;
        Map<String, Rec> m = new ConcurrentHashMap<>();
        int lines = 0;
        File f = new File(c.getFilesDir(), FILE);
        if (f.isFile()) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 1 << 16))) {
                while (true) {
                    String path;
                    try { path = in.readUTF(); } catch (EOFException eof) { break; }
                    Rec r = new Rec();
                    r.mtime = in.readLong();
                    int n = in.readUnsignedShort();
                    r.v = new byte[n];
                    in.readFully(r.v);
                    lines++;
                    if (n == 0) m.remove(path); else m.put(path, r);
                }
            } catch (IOException ignored) { }
        }
        cache = m;
        if (lines > m.size() * 3 / 2 + 100) compact(c);
        return m;
    }

    /** Vecteur à jour, avec l'information « personne » (513 octets). */
    public static boolean has(Map<String, Rec> idx, MediaItem m) {
        Rec r = idx.get(m.path);
        return r != null && r.v.length == ClipModel.DIM + 1 && r.mtime == new File(m.path).lastModified();
    }

    /** Une personne a été trouvée sur l'image (analyse Mode IA). */
    public static boolean person(Rec r) { return r.v.length > ClipModel.DIM && r.v[ClipModel.DIM] == 1; }

    public static synchronized void put(Context c, String path, long mtime, byte[] v) {
        Rec r = new Rec();
        r.mtime = mtime;
        r.v = v;
        load(c).put(path, r);
        pending.add(new Object[]{path, mtime, v});
    }

    /** Écrit les nouveaux vecteurs à la fin du fichier. */
    public static synchronized void flush(Context c) {
        if (pending.isEmpty()) return;
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(new File(c.getFilesDir(), FILE), true)))) {
            for (Object[] p : pending) write(out, (String) p[0], (Long) p[1], (byte[]) p[2]);
            pending.clear();
        } catch (IOException ignored) { }
    }

    private static void write(DataOutputStream out, String path, long mtime, byte[] v) throws IOException {
        out.writeUTF(path);
        out.writeLong(mtime);
        out.writeShort(v.length);
        out.write(v);
    }

    /** Après un renommage : le vecteur suit le fichier. */
    public static synchronized void moved(Context c, String oldPath, String newPath) {
        Map<String, Rec> m = load(c);
        Rec r = m.remove(oldPath);
        if (r == null) return;
        m.put(newPath, r);
        pending.add(new Object[]{oldPath, 0L, new byte[0]});   // suppression
        pending.add(new Object[]{newPath, r.mtime, r.v});
        File f = new File(newPath);
        if (f.exists()) r.mtime = f.lastModified();
    }

    private static synchronized void compact(Context c) {
        File f = new File(c.getFilesDir(), FILE), tmp = new File(c.getFilesDir(), FILE + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
            for (Map.Entry<String, Rec> e : cache.entrySet()) write(out, e.getKey(), e.getValue().mtime, e.getValue().v);
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
    }
}
