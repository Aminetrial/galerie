package com.galerie.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * Modèle « image + texte » spécialisé mode (Marqo-FashionCLIP, ONNX), sur le téléphone, sans Internet.
 * Image → vecteur de 512 nombres ; texte → vecteur de 512 nombres ; plus ils se ressemblent, plus ça correspond.
 */
public final class ClipModel {
    private ClipModel() { }

    public static final int DIM = 512, SIZE = 224;
    private static final String DIR = "clip/";
    private static final float[] MEAN = {0.48145466f, 0.4578275f, 0.40821073f};
    private static final float[] STD = {0.26862954f, 0.26130258f, 0.27577711f};

    private static volatile Boolean available;
    private static OrtEnvironment env;
    private static OrtSession vision, text;
    private static ClipTokenizer tokenizer;
    private static volatile String lastError;

    public static String lastError() { return lastError; }

    /** Moteur choisi : 0 = rapide (sans le modèle mode), 1 = mode (IA). Par défaut : rapide. */
    public static int engine(Context c) {
        return c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getInt("search_engine", 0);
    }

    public static void setEngine(Context c, int e) {
        c.getSharedPreferences("galerie", Context.MODE_PRIVATE).edit().putInt("search_engine", e).apply();
    }

    /** Le modèle mode est présent ET choisi. */
    public static boolean use(Context c) { return engine(c) == 1 && available(c); }

    /** Le modèle est-il dans l'appli ? */
    public static boolean available(Context c) {
        if (available == null) {
            boolean ok;
            try {
                String[] list = c.getAssets().list("clip");
                ok = false;
                if (list != null) for (String s : list) if (s.startsWith("vision_model")) ok = true;
            } catch (Exception e) {
                ok = false;
            }
            available = ok;
        }
        return available;
    }

    /** Copie l'asset vers le stockage de l'appli (une fois), pour que le moteur le lise directement. */
    private static File extract(Context c, String name) throws Exception {
        File out = new File(c.getFilesDir(), "clip_" + name);
        AssetManager am = c.getAssets();
        long expected = -1;
        try { expected = am.openFd(DIR + name).getLength(); } catch (Exception ignored) { } // fichier non compressé
        if (out.isFile() && (expected < 0 ? out.length() > 0 : out.length() == expected)) return out;
        File tmp = new File(c.getFilesDir(), "clip_" + name + ".tmp");
        try (InputStream in = am.open(DIR + name); OutputStream os = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        if (!tmp.renameTo(out)) throw new Exception("copie du modèle impossible");
        return out;
    }

    private static String findAsset(Context c, String prefix) throws Exception {
        String[] list = c.getAssets().list("clip");
        if (list != null) for (String s : list) if (s.startsWith(prefix) && s.endsWith(".onnx")) return s;
        throw new Exception("modèle " + prefix + " absent");
    }

    private static OrtSession.SessionOptions options() throws Exception {
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
        return o;
    }

    private static synchronized OrtSession vision(Context c) throws Exception {
        if (vision == null) {
            if (env == null) env = OrtEnvironment.getEnvironment();
            vision = env.createSession(extract(c, findAsset(c, "vision_model")).getAbsolutePath(), options());
        }
        return vision;
    }

    private static synchronized OrtSession text(Context c) throws Exception {
        if (text == null) {
            if (env == null) env = OrtEnvironment.getEnvironment();
            text = env.createSession(extract(c, findAsset(c, "text_model")).getAbsolutePath(), options());
            if (tokenizer == null) {
                try (InputStream v = c.getAssets().open(DIR + "vocab.json"); InputStream m = c.getAssets().open(DIR + "merges.txt")) {
                    tokenizer = new ClipTokenizer(v, m);
                }
            }
        }
        return text;
    }

    /** Vecteur (normalisé) d'une image : redimensionnée côté court 224, recadrée au centre, normalisée. */
    public static float[] embedImage(Context c, Bitmap src) {
        try {
            OrtSession s = vision(c);
            int w = src.getWidth(), h = src.getHeight();
            float k = (float) SIZE / Math.min(w, h);
            int nw = Math.max(SIZE, Math.round(w * k)), nh = Math.max(SIZE, Math.round(h * k));
            Bitmap scaled = Bitmap.createScaledBitmap(src, nw, nh, true);
            int x0 = (nw - SIZE) / 2, y0 = (nh - SIZE) / 2;
            int[] px = new int[SIZE * SIZE];
            scaled.getPixels(px, 0, SIZE, x0, y0, SIZE, SIZE);
            if (scaled != src) scaled.recycle();
            float[] data = new float[3 * SIZE * SIZE];
            int plane = SIZE * SIZE;
            for (int i = 0; i < plane; i++) {
                int p = px[i];
                data[i] = (((p >> 16) & 0xFF) / 255f - MEAN[0]) / STD[0];
                data[plane + i] = (((p >> 8) & 0xFF) / 255f - MEAN[1]) / STD[1];
                data[2 * plane + i] = ((p & 0xFF) / 255f - MEAN[2]) / STD[2];
            }
            String in = s.getInputNames().iterator().next();
            try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), new long[]{1, 3, SIZE, SIZE});
                 OrtSession.Result r = s.run(java.util.Collections.singletonMap(in, t))) {
                return normalize(pick(r, "image_embeds"));
            }
        } catch (Throwable e) {
            lastError = e.toString();
            CrashLog.note("CLIP image : " + e);
            return null;
        }
    }

    /** Vecteur (normalisé) d'un texte (en anglais de préférence). */
    public static float[] embedText(Context c, String q) {
        try {
            OrtSession s = text(c);
            long[] ids = tokenizer.encode(q);
            try {
                return runText(s, ids, false);
            } catch (Throwable first) {
                return runText(s, ids, true); // modèle à longueur fixe (77) : on complète
            }
        } catch (Throwable e) {
            lastError = e.toString();
            CrashLog.note("CLIP texte : " + e);
            return null;
        }
    }

    private static float[] runText(OrtSession s, long[] ids, boolean pad) throws Exception {
        int n = pad ? ClipTokenizer.CONTEXT : ids.length;
        long[] in = new long[n], mask = new long[n];
        for (int i = 0; i < n; i++) {
            in[i] = i < ids.length ? ids[i] : 0;
            mask[i] = i < ids.length ? 1 : 0;
        }
        Map<String, OnnxTensor> feed = new HashMap<>();
        try {
            for (String name : s.getInputNames()) {
                long[] arr = name.contains("mask") ? mask : in;
                feed.put(name, OnnxTensor.createTensor(env, LongBuffer.wrap(arr), new long[]{1, n}));
            }
            try (OrtSession.Result r = s.run(feed)) {
                return normalize(pick(r, "text_embeds"));
            }
        } finally {
            for (OnnxTensor t : feed.values()) t.close();
        }
    }

    /** Sortie « …_embeds » si elle existe, sinon la première sortie à 2 dimensions [1, 512]. */
    private static float[] pick(OrtSession.Result r, String preferred) throws Exception {
        float[] fallback = null;
        for (Map.Entry<String, OnnxValue> e : r) {
            Object v = e.getValue().getValue();
            if (v instanceof float[][]) {
                float[] row = ((float[][]) v)[0];
                if (e.getKey().contains(preferred) || e.getKey().contains("embeds")) return row;
                if (fallback == null && row.length == DIM) fallback = row;
            }
        }
        if (fallback == null) throw new Exception("sortie du modèle introuvable");
        return fallback;
    }

    private static float[] normalize(float[] v) {
        double s = 0;
        for (float x : v) s += x * x;
        float n = (float) Math.sqrt(Math.max(s, 1e-12));
        float[] o = new float[v.length];
        for (int i = 0; i < v.length; i++) o[i] = v[i] / n;
        return o;
    }

    /** Vecteur → 512 octets (pour stocker 50 000 images sans prendre trop de place). */
    public static byte[] quantize(float[] v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) Math.max(-127, Math.min(127, Math.round(v[i] * 127f * 4f)));
        return b;
    }

    /** Ressemblance (cosinus approché) entre un vecteur et un vecteur stocké. */
    public static float dot(float[] q, byte[] b) {
        float s = 0;
        for (int i = 0; i < b.length && i < q.length; i++) s += q[i] * b[i];
        return s / (127f * 4f);
    }
}
