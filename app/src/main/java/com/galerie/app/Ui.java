package com.galerie.app;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;

/** Petits outils d'interface partagés. */
public final class Ui {
    // couleurs du thème (modifiées par load() selon le réglage « Thème »)
    public static int BG = 0xFF0F1115;
    public static int BAR = 0xFF171A21;
    public static int CARD = 0xFF1B1F27;
    public static int ACCENT = 0xFF5B9CFF;
    public static final int TEXT = 0xFFFFFFFF;
    public static final int MUTED = 0xFF8A8F98;

    /** Fonds : sombre, noir (AMOLED), bleu nuit, gris. {fond, barre, carte} */
    public static final String[] BG_NAMES = {"Sombre", "Noir (AMOLED)", "Bleu nuit", "Gris anthracite", "Violet nuit"};
    private static final int[][] BGS = {
            {0xFF0F1115, 0xFF171A21, 0xFF1B1F27},
            {0xFF000000, 0xFF0A0A0A, 0xFF151515},
            {0xFF0B1220, 0xFF111A2E, 0xFF17223A},
            {0xFF1C1C1E, 0xFF242426, 0xFF2C2C2E},
            {0xFF120E1A, 0xFF1A1426, 0xFF221A31},
    };
    /** Couleurs d'accent (assez claires pour du texte sombre dessus). */
    public static final String[] ACCENT_NAMES = {"Bleu", "Violet", "Vert", "Orange", "Rose", "Rouge", "Cyan", "Jaune"};
    public static final int[] ACCENTS = {0xFF5B9CFF, 0xFFA58BFF, 0xFF4CD08A, 0xFFFFA24C, 0xFFFF7EB6, 0xFFFF6B6B, 0xFF3FD3E0, 0xFFFFD54F};

    private Ui() { }

    /** Charge le thème choisi (à appeler avant de construire l'écran). */
    public static void load(Context c) {
        android.content.SharedPreferences sp = c.getSharedPreferences("galerie", Context.MODE_PRIVATE);
        int b = sp.getInt("theme_bg", 0), a = sp.getInt("theme_accent", 0);
        if (b < 0 || b >= BGS.length) b = 0;
        if (a < 0 || a >= ACCENTS.length) a = 0;
        BG = BGS[b][0];
        BAR = BGS[b][1];
        CARD = BGS[b][2];
        ACCENT = ACCENTS[a];
    }

    public static void save(Context c, int bg, int accent) {
        c.getSharedPreferences("galerie", Context.MODE_PRIVATE).edit().putInt("theme_bg", bg).putInt("theme_accent", accent).apply();
        load(c);
    }

    public static int themeBg(Context c) { return c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getInt("theme_bg", 0); }

    public static int themeAccent(Context c) { return c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getInt("theme_accent", 0); }

    /** Couleur d'accent avec transparence (alpha 0..255). */
    public static int accentA(int alpha) { return (ACCENT & 0x00FFFFFF) | (alpha << 24); }

    public static int dp(Context c, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable rect(Context c, int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static Drawable ripple(Context c) {
        TypedArray a = c.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackgroundBorderless});
        Drawable d = a.getDrawable(0);
        a.recycle();
        return d;
    }

    /** Bouton-icône 48 dp. */
    public static ImageButton iconButton(Context c, int res, View.OnClickListener l) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(res);
        b.setColorFilter(TEXT);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12));
        b.setBackground(ripple(c));
        b.setOnClickListener(l);
        return b;
    }
}
