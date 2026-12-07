package com.galerie.app;

import android.graphics.Bitmap;
import android.graphics.Color;

/**
 * Couleurs d'une image en 11 parts (rouge, orange, jaune, vert, bleu, violet, rose, marron, noir, blanc, gris),
 * mesurées SUR LA PERSONNE quand il y en a une (ses vêtements), sinon au centre. Le décor ne compte pas.
 */
public final class ColorHist {
    private ColorHist() { }

    public static final int N = 11;

    /** Parts de couleurs (somme = 255) : sur la silhouette si une personne est trouvée, sinon zone centrale. */
    public static byte[] ofImage(Bitmap src) {
        float[] mask = null;
        int mw = 0, mh = 0;
        Bitmap s = scaled(src, 160);
        try {
            float[][] mm = SearchIndexService.personMask(s);
            if (mm != null) { mask = mm[0]; mw = (int) mm[1][0]; mh = (int) mm[1][1]; }
        } catch (Throwable ignored) { }
        int w = s.getWidth(), h = s.getHeight();
        float[] cnt = new float[N];
        float[] hsv = new float[3];
        float tot = 0;
        int fg = 0;
        if (mask != null) {
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                float a = mask[Math.min(mh - 1, y * mh / h) * mw + Math.min(mw - 1, x * mw / w)];
                if (a > 0.6f) fg++;
            }
        }
        boolean onPerson = mask != null && fg >= w * h * 0.04f;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float wgt;
                if (onPerson) {
                    float a = mask[Math.min(mh - 1, y * mh / h) * mw + Math.min(mw - 1, x * mw / w)];
                    if (a <= 0.6f) continue;
                    // le haut de la silhouette (visage, cheveux) compte moins que les vêtements
                    wgt = y < h * 0.18f ? 0.3f : 1f;
                } else {
                    if (x < w * 0.2f || x > w * 0.8f || y < h * 0.15f || y > h * 0.9f) continue;
                    wgt = 1f;
                }
                Color.colorToHSV(s.getPixel(x, y), hsv);
                cnt[SearchIndex.colorIndexOf(hsv[0], hsv[1], hsv[2])] += wgt;
                tot += wgt;
            }
        }
        if (s != src) s.recycle();
        return pack(cnt, tot);
    }

    /** Parts de couleurs d'une zone cadrée (tout le cadre, un peu moins les bords). */
    public static byte[] ofRegion(Bitmap src) {
        Bitmap s = scaled(src, 128);
        int w = s.getWidth(), h = s.getHeight();
        float[] cnt = new float[N];
        float[] hsv = new float[3];
        float tot = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            boolean edge = x < w * 0.1f || x > w * 0.9f || y < h * 0.1f || y > h * 0.9f;
            float wgt = edge ? 0.4f : 1f;
            Color.colorToHSV(s.getPixel(x, y), hsv);
            cnt[SearchIndex.colorIndexOf(hsv[0], hsv[1], hsv[2])] += wgt;
            tot += wgt;
        }
        if (s != src) s.recycle();
        return pack(cnt, tot);
    }

    private static Bitmap scaled(Bitmap src, int side) {
        float k = Math.min(1f, (float) side / Math.max(src.getWidth(), src.getHeight()));
        if (k >= 1f) return src;
        return Bitmap.createScaledBitmap(src, Math.max(1, Math.round(src.getWidth() * k)), Math.max(1, Math.round(src.getHeight() * k)), true);
    }

    private static byte[] pack(float[] cnt, float tot) {
        byte[] b = new byte[N];
        if (tot <= 0) return b;
        for (int i = 0; i < N; i++) b[i] = (byte) Math.round(Math.min(255f, 255f * cnt[i] / tot));
        return b;
    }

    public static float part(byte[] h, int i) { return h == null || i < 0 || i >= h.length ? 0f : (h[i] & 0xFF) / 255f; }

    /** 0 à 1 : mêmes couleurs dans les mêmes proportions (intersection d'histogrammes). */
    public static float sim(byte[] a, byte[] b) {
        if (a == null || b == null) return 0.5f;   // inconnu : neutre
        float s = 0;
        for (int i = 0; i < N && i < a.length && i < b.length; i++) s += Math.min(a[i] & 0xFF, b[i] & 0xFF);
        return s / 255f;
    }

    /** Part d'une couleur nommée (« rouge »…) ; -1 si le nom n'est pas une couleur. */
    public static float share(byte[] h, String colorName) {
        for (int i = 0; i < SearchIndex.COLOR_NAMES.length; i++) if (SearchIndex.COLOR_NAMES[i].equals(colorName)) return part(h, i);
        return -1f;
    }

    public static float[] toFloat(byte[] h) {
        float[] f = new float[N];
        for (int i = 0; i < N; i++) f[i] = part(h, i);
        return f;
    }
}
