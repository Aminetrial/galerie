package com.galerie.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.FloatBuffer;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * DINOv2-small (ONNX) : vecteur d'image fait pour la ressemblance image ↔ image
 * (même sac, même tenue, même motif, même scène). Sur le téléphone, sans Internet.
 */
public final class DinoModel {
    private DinoModel() { }

    public static final int DIM = 384, SIZE = 224;
    private static final String DIR = "dino/";
    private static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    private static final float[] STD = {0.229f, 0.224f, 0.225f};

    private static volatile Boolean available;
    private static OrtEnvironment env;
    private static OrtSession session;

    public static boolean available(Context c) {
        if (available == null) {
            boolean ok = false;
            try {
                String[] list = c.getAssets().list("dino");
                if (list != null) for (String s : list) if (s.endsWith(".onnx")) ok = true;
            } catch (Exception ignored) { }
            available = ok;
        }
        return available;
    }

    private static File extract(Context c, String name) throws Exception {
        File out = new File(c.getFilesDir(), "dino_" + name);
        AssetManager am = c.getAssets();
        long expected = -1;
        try { expected = am.openFd(DIR + name).getLength(); } catch (Exception ignored) { }
        if (out.isFile() && (expected < 0 ? out.length() > 0 : out.length() == expected)) return out;
        File tmp = new File(c.getFilesDir(), "dino_" + name + ".tmp");
        try (InputStream in = am.open(DIR + name); OutputStream os = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        if (!tmp.renameTo(out)) throw new Exception("copie du modèle impossible");
        return out;
    }

    private static synchronized OrtSession session(Context c) throws Exception {
        if (session == null) {
            if (env == null) env = OrtEnvironment.getEnvironment();
            String name = null;
            String[] list = c.getAssets().list("dino");
            if (list != null) for (String s : list) if (s.endsWith(".onnx")) name = s;
            if (name == null) throw new Exception("modèle DINO absent");
            OrtSession.SessionOptions o = new OrtSession.SessionOptions();
            o.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
            session = env.createSession(extract(c, name).getAbsolutePath(), o);
        }
        return session;
    }

    /** Vecteur normalisé (384) : côté court 224, recadrage central, normalisation ImageNet. */
    public static float[] embed(Context c, Bitmap src) {
        try {
            OrtSession s = session(c);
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
                return normalize(pick(r));
            }
        } catch (Throwable e) {
            CrashLog.note("DINO image : " + e);
            return null;
        }
    }

    /** « pooler_output » [1,384] si présent, sinon le jeton CLS de « last_hidden_state » [1,N,384]. */
    private static float[] pick(OrtSession.Result r) throws Exception {
        float[] cls = null;
        for (Map.Entry<String, OnnxValue> e : r) {
            Object v = e.getValue().getValue();
            if (v instanceof float[][] && ((float[][]) v)[0].length == DIM) return ((float[][]) v)[0];
            if (v instanceof float[][][] && cls == null) {
                float[][] seq = ((float[][][]) v)[0];
                if (seq.length > 0 && seq[0].length == DIM) cls = seq[0];
            }
        }
        if (cls == null) throw new Exception("sortie DINO introuvable");
        return cls;
    }

    private static float[] normalize(float[] v) {
        double s = 0;
        for (float x : v) s += x * x;
        float n = (float) Math.sqrt(Math.max(s, 1e-12));
        float[] o = new float[v.length];
        for (int i = 0; i < v.length; i++) o[i] = v[i] / n;
        return o;
    }

    /** 384 octets (×127×4, comme le mode IA). */
    public static byte[] quantize(float[] v) { return ClipModel.quantize(v); }

    public static float dot(float[] q, byte[] b) { return ClipModel.dot(q, b); }

    public static float dotBytes(byte[] a, byte[] b) {
        float s = 0;
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) s += a[i] * b[i];
        return s / (127f * 4f * 127f * 4f);
    }

    public static float[] toFloat(byte[] b) {
        float[] f = new float[b.length];
        for (int i = 0; i < b.length; i++) f[i] = b[i] / (127f * 4f);
        return f;
    }
}
