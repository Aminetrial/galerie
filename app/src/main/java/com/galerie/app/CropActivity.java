package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.ExifInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Rogner une photo : cadre déplaçable, formats prédéfinis, copie ou remplacement de l'original. */
public class CropActivity extends Activity {
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_NEW_PATH = "new_path";
    public static final String EXTRA_REPLACED = "replaced";

    private static final long MAX_PIXELS = 24_000_000L;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private File src;
    private CropView cv;
    private TextView sizeLabel, saveBtn;
    private FrameLayout busyView;
    private final List<TextView> chips = new ArrayList<>();
    private int fullW, fullH;     // dimensions de l'image affichée (EXIF appliqué)
    private boolean busy = false;

    private int dp(int v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashLog.start(this);
        String p = getIntent().getStringExtra(EXTRA_PATH);
        if (p == null) { finish(); return; }
        src = new File(p);
        getWindow().setStatusBarColor(Ui.BAR);
        getWindow().setNavigationBarColor(Ui.BG);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Ui.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        // --- barre du haut
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Ui.BAR);
        top.addView(Ui.iconButton(this, R.drawable.ic_back, v -> onBackPressed()), new LinearLayout.LayoutParams(dp(48), dp(56)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setTextColor(Ui.TEXT);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setText("Rogner");
        col.addView(title);
        sizeLabel = new TextView(this);
        sizeLabel.setTextColor(Ui.MUTED);
        sizeLabel.setTextSize(12);
        sizeLabel.setText(src.getName());
        sizeLabel.setSingleLine(true);
        col.addView(sizeLabel);
        top.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        saveBtn = new TextView(this);
        saveBtn.setText("Enregistrer");
        saveBtn.setTextColor(0xFF0F1115);
        saveBtn.setTextSize(15);
        saveBtn.setTypeface(null, Typeface.BOLD);
        saveBtn.setGravity(Gravity.CENTER);
        saveBtn.setPadding(dp(16), 0, dp(16), 0);
        saveBtn.setBackground(Ui.rect(this, Ui.ACCENT, 20));
        saveBtn.setOnClickListener(v -> askSave());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, dp(38));
        sp.setMargins(0, 0, dp(12), 0);
        top.addView(saveBtn, sp);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        // --- zone de rognage
        cv = new CropView(this);
        cv.setListener(this::updateLabel);
        root.addView(cv, new LinearLayout.LayoutParams(-1, 0, 1));

        // --- formats
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setBackgroundColor(Ui.BAR);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        addChip(row, "Libre", 0f, 0);
        addChip(row, "Original", -1f, 1);
        addChip(row, "1:1", 1f, 2);
        addChip(row, "4:3", 4f / 3f, 3);
        addChip(row, "3:4", 3f / 4f, 4);
        addChip(row, "16:9", 16f / 9f, 5);
        addChip(row, "9:16", 9f / 16f, 6);
        hs.addView(row);
        root.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        selectChip(0);

        frame.addView(root, new FrameLayout.LayoutParams(-1, -1));

        // --- voile « enregistrement »
        busyView = new FrameLayout(this);
        busyView.setBackgroundColor(0xCC000000);
        busyView.setClickable(true);
        busyView.setVisibility(View.GONE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(28), dp(24), dp(28), dp(24));
        box.setBackground(Ui.rect(this, Ui.CARD, 16));
        box.addView(new ProgressBar(this));
        TextView bt = new TextView(this);
        bt.setText("Enregistrement…");
        bt.setTextColor(Ui.TEXT);
        bt.setTextSize(15);
        bt.setPadding(0, dp(12), 0, 0);
        box.addView(bt);
        busyView.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        frame.addView(busyView, new FrameLayout.LayoutParams(-1, -1));

        setContentView(frame);
        load();
    }

    private void addChip(LinearLayout row, String text, final float ratio, final int idx) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setOnClickListener(v -> {
            selectChip(idx);
            if (!cv.hasBitmap()) return;
            cv.setRatio(ratio < 0f ? cv.imageRatio() : ratio);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
        lp.setMargins(0, 0, dp(8), 0);
        row.addView(t, lp);
        chips.add(t);
    }

    private void selectChip(int idx) {
        for (int i = 0; i < chips.size(); i++) {
            TextView t = chips.get(i);
            boolean on = i == idx;
            t.setTextColor(on ? 0xFF0F1115 : Ui.TEXT);
            t.setBackground(Ui.rect(this, on ? Ui.ACCENT : Ui.CARD, 18));
        }
    }

    private void updateLabel() {
        if (fullW <= 0 || !cv.hasBitmap()) return;
        RectF n = cv.normalized();
        int w = Math.max(1, Math.round((n.right - n.left) * fullW));
        int hh = Math.max(1, Math.round((n.bottom - n.top) * fullH));
        sizeLabel.setText(w + " × " + hh + " px  ·  " + src.getName());
    }

    // ------------------------------------------------------------------ chargement

    private void load() {
        bg.execute(() -> {
            Bitmap bm = null;
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(src.getAbsolutePath(), o);
                int deg = exifDegrees(src);
                final int fw = deg == 90 || deg == 270 ? o.outHeight : o.outWidth;
                final int fh = deg == 90 || deg == 270 ? o.outWidth : o.outHeight;
                try {
                    bm = FileUtil.decodeSampled(src, 1600, 1600);
                } catch (OutOfMemoryError oom) {
                    bm = FileUtil.decodeSampled(src, 800, 800);
                }
                final Bitmap res = bm;
                h.post(() -> {
                    if (isFinishing()) return;
                    if (res == null) {
                        Toast.makeText(this, "Impossible d'ouvrir cette image", Toast.LENGTH_LONG).show();
                        finish();
                        return;
                    }
                    fullW = fw > 0 ? fw : res.getWidth();
                    fullH = fh > 0 ? fh : res.getHeight();
                    cv.setBitmap(res);
                });
            } catch (Throwable t) {
                h.post(() -> {
                    Toast.makeText(this, "Impossible d'ouvrir cette image", Toast.LENGTH_LONG).show();
                    finish();
                });
            }
        });
    }

    // ------------------------------------------------------------------ enregistrement

    private void askSave() {
        if (busy || !cv.hasBitmap()) return;
        int mode = MediaEdit.saveMode(this);
        if (mode != 0) { save(mode == 2); return; }
        new AlertDialog.Builder(this)
                .setTitle("Enregistrer le rognage")
                .setItems(new String[]{
                        "Enregistrer une copie",
                        "Remplacer l'original"
                }, (d, which) -> save(which == 1))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void save(final boolean replace) {
        if (busy) return;
        busy = true;
        busyView.setVisibility(View.VISIBLE);
        final RectF n = cv.normalized();
        bg.execute(() -> {
            File tmp = null;
            try {
                String ext = outExt(src);
                tmp = MediaEdit.tempFor(src, ext);
                writeCrop(src, n, tmp, ext);
                final File dst = MediaEdit.finish(this, tmp, src, ext, "_rogne", replace);
                if (dst == null) throw new IOException("rangement");
                h.post(() -> {
                    Intent r = new Intent();
                    r.putExtra(EXTRA_NEW_PATH, dst.getAbsolutePath());
                    r.putExtra(EXTRA_REPLACED, replace);
                    r.putExtra(EXTRA_PATH, src.getAbsolutePath());
                    setResult(RESULT_OK, r);
                    Toast.makeText(this, replace ? "Original remplacé (l'ancien est dans la corbeille)" : "Copie enregistrée : " + dst.getName(),
                            Toast.LENGTH_LONG).show();
                    finish();
                });
            } catch (Throwable t) {
                if (tmp != null) tmp.delete();
                final boolean oom = t instanceof OutOfMemoryError;
                h.post(() -> {
                    busy = false;
                    busyView.setVisibility(View.GONE);
                    Toast.makeText(this, oom ? "Image trop grande pour la mémoire" : "Échec de l'enregistrement", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /** Extension du résultat : on garde jpg/jpeg/png/webp, tout le reste devient jpg. */
    static String outExt(File f) {
        String e = FileUtil.ext(f).toLowerCase(Locale.ROOT);
        if (e.startsWith(".")) e = e.substring(1);
        if (e.equals("jpg") || e.equals("jpeg") || e.equals("png") || e.equals("webp")) return e;
        return "jpg";
    }

    static int exifDegrees(File f) {
        try {
            ExifInterface exif = new ExifInterface(f.getAbsolutePath());
            int or = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (or == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (or == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (or == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Throwable ignored) { }
        return 0;
    }

    private static int clampI(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Découpe la zone dans le fichier d'origine en pleine résolution (pas dans l'aperçu). */
    private static void writeCrop(File src, RectF n, File out, String ext) throws IOException {
        final String path = src.getAbsolutePath();
        BitmapFactory.Options b = new BitmapFactory.Options();
        b.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, b);
        final int rw = b.outWidth, rh = b.outHeight;
        if (rw <= 0 || rh <= 0) throw new IOException("lecture");
        final int deg = exifDegrees(src);

        // zone vue à l'écran (orientation affichée) -> zone dans le fichier brut (non tourné)
        float l, t, r, bt;
        switch (deg) {
            case 90:  l = n.top;        r = n.bottom;      t = 1f - n.right;  bt = 1f - n.left;  break;
            case 180: l = 1f - n.right; r = 1f - n.left;   t = 1f - n.bottom; bt = 1f - n.top;   break;
            case 270: l = 1f - n.bottom; r = 1f - n.top;   t = n.left;        bt = n.right;      break;
            default:  l = n.left;       r = n.right;       t = n.top;         bt = n.bottom;     break;
        }
        int left = clampI(Math.round(l * rw), 0, rw - 1);
        int top = clampI(Math.round(t * rh), 0, rh - 1);
        int right = clampI(Math.round(r * rw), left + 1, rw);
        int bottom = clampI(Math.round(bt * rh), top + 1, rh);
        Rect region = new Rect(left, top, right, bottom);
        int w = region.width(), hh = region.height();

        int sample = 1;
        while ((long) (w / sample) * (hh / sample) > MAX_PIXELS) sample *= 2;

        Bitmap bm = null;
        for (int attempt = 0; attempt < 3 && bm == null; attempt++) {
            BitmapRegionDecoder d = null;
            try {
                d = BitmapRegionDecoder.newInstance(path, false);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = sample << attempt;
                bm = d.decodeRegion(region, o);
            } catch (OutOfMemoryError oom) {
                bm = null;
            } catch (Throwable ex) {
                bm = null;
                break; // format non pris en charge par le décodeur de zones : on tente la méthode complète
            } finally {
                if (d != null) d.recycle();
            }
        }
        if (bm == null) {
            // méthode de secours : décodage complet (réduit si besoin) puis découpe
            int s = 1;
            while ((long) (rw / s) * (rh / s) > MAX_PIXELS) s *= 2;
            Bitmap full = null;
            for (int attempt = 0; attempt < 3 && full == null; attempt++) {
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = s << attempt;
                    full = BitmapFactory.decodeFile(path, o);
                    s = s << attempt;
                    break;
                } catch (OutOfMemoryError oom) {
                    full = null;
                }
            }
            if (full == null) throw new IOException("decodage");
            int cl = clampI(left / s, 0, full.getWidth() - 1);
            int ct = clampI(top / s, 0, full.getHeight() - 1);
            int cw = clampI(w / s, 1, full.getWidth() - cl);
            int ch = clampI(hh / s, 1, full.getHeight() - ct);
            Bitmap c = Bitmap.createBitmap(full, cl, ct, cw, ch);
            if (c != full) full.recycle();
            bm = c;
        }
        if (bm == null) throw new IOException("decodage");

        if (deg != 0) {
            Matrix m = new Matrix();
            m.postRotate(deg);
            Bitmap rot = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            if (rot != bm) bm.recycle();
            bm = rot;
        }

        Bitmap.CompressFormat fmt = Bitmap.CompressFormat.JPEG;
        int q = 95;
        if (ext.equals("png")) { fmt = Bitmap.CompressFormat.PNG; q = 100; }
        else if (ext.equals("webp")) { fmt = Bitmap.CompressFormat.WEBP; q = 95; }
        boolean ok;
        try (FileOutputStream fos = new FileOutputStream(out)) {
            ok = bm.compress(fmt, q, fos);
            fos.flush();
        } finally {
            bm.recycle();
        }
        if (!ok) throw new IOException("compression");
        if (fmt == Bitmap.CompressFormat.JPEG) copyExif(src, out);
    }

    /** Garde date de prise de vue, appareil et position GPS (l'orientation, elle, est déjà appliquée). */
    private static void copyExif(File from, File to) {
        final String[] tags = {
                ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
                ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
                ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
                ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_TIMESTAMP
        };
        try {
            ExifInterface a = new ExifInterface(from.getAbsolutePath());
            ExifInterface b = new ExifInterface(to.getAbsolutePath());
            for (String tag : tags) {
                String v = a.getAttribute(tag);
                if (v != null) b.setAttribute(tag, v);
            }
            b.saveAttributes();
        } catch (Throwable ignored) { }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        bg.shutdown();
    }

    @Override
    public void onBackPressed() {
        if (busy) return;
        super.onBackPressed();
    }
}
