package com.galerie.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Parcourir une vidéo image par image : une grande image, et dessous une pellicule à faire défiler.
 * Deux vues : une image par seconde, ou toutes les images de la vidéo.
 */
public class FramesActivity extends Activity {
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_POS = "pos";

    private static final long SECOND_US = 1_000_000L;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Grabber thumbs = new Grabber();
    private final Grabber large = new Grabber();
    private final ExecutorService scan = Executors.newSingleThreadExecutor();
    private volatile boolean closed = false;

    private File src;
    private ImageView preview;
    private TextView label, secTab, allTab, saveBtn;
    private boolean saving = false;
    private RecyclerView strip;
    private LinearLayoutManager lm;
    private final LinearSnapHelper snap = new LinearSnapHelper();
    private final FrameAdapter adapter = new FrameAdapter();
    private LruCache<Long, Bitmap> cache;

    private int seconds = 0;          // nombre d'images dans la vue « 1 par seconde »
    private long[] times;             // instant exact (µs) de chaque image ; null tant que la vidéo n'est pas parcourue
    private boolean scanFailed = false;
    private boolean allFrames = false;
    private int current = -1;
    private volatile long wanted = -1; // instant de la grande image demandée
    private long sharp = -1;           // instant de la grande image nette affichée
    private int largeSize;

    private int dp(int v) { return Ui.dp(this, v); }

    private final Runnable loadLarge = () -> {
        final long t = wanted;
        large.exec.execute(() -> {
            if (closed || t != wanted) return;
            final Bitmap b = large.grab(t, largeSize);
            h.post(() -> {
                if (closed || b == null || t != wanted) return;
                sharp = t;
                preview.setImageBitmap(b);
            });
        });
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashLog.start(this);
        String p = getIntent().getStringExtra(EXTRA_PATH);
        if (p == null) { finish(); return; }
        src = new File(p);
        getWindow().setStatusBarColor(Ui.BAR);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        largeSize = Math.min(1920, Math.max(dm.widthPixels, dm.heightPixels));
        cache = new LruCache<Long, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 8 / 1024)) {
            @Override
            protected int sizeOf(Long k, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
        };
        buildUi();
        open(Math.max(0, getIntent().getIntExtra(EXTRA_POS, 0)));
    }

    // ------------------------------------------------------------------ interface

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);

        // --- barre du haut
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Ui.BAR);
        View back = Ui.iconButton(this, R.drawable.ic_back, v -> finish());
        back.setContentDescription("Retour");
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(56)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setTextColor(Ui.TEXT);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setText("Image par image");
        col.addView(title);
        TextView sub = new TextView(this);
        sub.setTextColor(Ui.MUTED);
        sub.setTextSize(12);
        sub.setSingleLine(true);
        sub.setText(src.getName());
        col.addView(sub);
        top.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        saveBtn = new TextView(this);
        saveBtn.setText("Enregistrer");
        saveBtn.setContentDescription("Enregistrer une copie de cette image");
        saveBtn.setTextColor(0xFF0F1115);
        saveBtn.setTextSize(15);
        saveBtn.setTypeface(null, Typeface.BOLD);
        saveBtn.setGravity(Gravity.CENTER);
        saveBtn.setPadding(dp(16), 0, dp(16), 0);
        saveBtn.setBackground(Ui.rect(this, Ui.ACCENT, 20));
        saveBtn.setOnClickListener(v -> saveFrame());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, dp(38));
        sp.setMargins(dp(8), 0, dp(12), 0);
        top.addView(saveBtn, sp);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        // --- grande image
        preview = new ImageView(this);
        preview.setBackgroundColor(0xFF000000);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.VERTICAL);
        ctl.setBackgroundColor(Ui.BAR);
        ctl.setPadding(0, dp(8), 0, dp(10));

        // --- ‹ instant · numéro ›
        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(dp(12), 0, dp(12), 0);
        Button before = chip("‹", v -> step(-1));
        before.setTextSize(22);
        before.setContentDescription("Image précédente");
        Button after = chip("›", v -> step(1));
        after.setTextSize(22);
        after.setContentDescription("Image suivante");
        label = new TextView(this);
        label.setTextColor(Ui.TEXT);
        label.setTextSize(15);
        label.setGravity(Gravity.CENTER);
        nav.addView(before, new LinearLayout.LayoutParams(dp(64), dp(44)));
        nav.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(after, new LinearLayout.LayoutParams(dp(64), dp(44)));
        ctl.addView(nav, new LinearLayout.LayoutParams(-1, -2));

        // --- pellicule : l'image au centre (cadre) est celle affichée en grand
        FrameLayout sf = new FrameLayout(this);
        strip = new RecyclerView(this) {
            @Override
            protected void onSizeChanged(int w, int hh, int ow, int oh) {
                super.onSizeChanged(w, hh, ow, oh);
                // demi-écran vide de chaque côté : la première et la dernière image peuvent venir au centre
                int side = Math.max(0, (w - dp(72)) / 2);
                setPadding(side, 0, side, 0);
                if (current >= 0) lm.scrollToPositionWithOffset(current, 0);
            }
        };
        lm = new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false);
        strip.setLayoutManager(lm);
        strip.setClipToPadding(false);
        strip.setItemAnimator(null);
        strip.setAdapter(adapter);
        snap.attachToRecyclerView(strip);
        strip.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                View c = snap.findSnapView(lm);
                int pos = c == null ? -1 : rv.getChildAdapterPosition(c);
                if (pos >= 0 && pos != current) select(pos);
            }
        });
        sf.addView(strip, new FrameLayout.LayoutParams(-1, -1));
        View mark = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setStroke(dp(3), Ui.ACCENT);
        g.setCornerRadius(dp(4));
        mark.setBackground(g);
        sf.addView(mark, new FrameLayout.LayoutParams(dp(72), dp(96), Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(116));
        sl.setMargins(0, dp(8), 0, dp(8));
        ctl.addView(sf, sl);

        // --- choix de la vue
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(12), 0, dp(12), 0);
        secTab = chip("1 par seconde", v -> setMode(false));
        allTab = chip("Toutes les images", v -> setMode(true));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, dp(44), 1);
        tl.rightMargin = dp(8);
        tabs.addView(secTab, tl);
        tabs.addView(allTab, new LinearLayout.LayoutParams(0, dp(44), 1));
        ctl.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        root.addView(ctl, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        styleTabs();
    }

    private Button chip(String text, View.OnClickListener l) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Ui.TEXT);
        b.setTextSize(14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(Ui.rect(this, Ui.CARD, 22));
        b.setOnClickListener(l);
        return b;
    }

    private void styleTabs() {
        styleTab(secTab, !allFrames);
        styleTab(allTab, allFrames);
        allTab.setAlpha(times == null ? 0.5f : 1f);
    }

    private void styleTab(TextView t, boolean on) {
        t.setBackground(Ui.rect(this, on ? Ui.ACCENT : Ui.CARD, 22));
        t.setTextColor(on ? 0xFF0F1115 : Ui.TEXT);
        t.setSelected(on);
    }

    // ------------------------------------------------------------------ ouverture

    private void open(final int startMs) {
        label.setText("Ouverture…");
        thumbs.exec.execute(() -> {
            final long dur = thumbs.duration();
            h.post(() -> {
                if (closed) return;
                if (dur <= 0) {
                    Toast.makeText(this, "Impossible de lire cette vidéo", Toast.LENGTH_LONG).show();
                    finish();
                    return;
                }
                if (times == null) seconds = (int) ((dur - 1) / 1000) + 1;
                adapter.notifyDataSetChanged();
                goTo(startMs / 1000);
            });
        });
        scan.execute(() -> {
            final long[] t = readTimes();
            h.post(() -> {
                if (closed) return;
                if (t.length == 0) { scanFailed = true; return; }
                times = t;
                // la bande-son peut être plus longue que l'image : on s'arrête à la dernière vraie image
                seconds = (int) (t[t.length - 1] / SECOND_US) + 1;
                adapter.notifyDataSetChanged();
                if (current >= seconds) goTo(seconds - 1);
                else if (current >= 0) showLabel();
                styleTabs();
            });
        });
    }

    /** Instant exact de chaque image, sans rien décoder (la cadence d'un téléphone n'est pas régulière). */
    private long[] readTimes() {
        MediaExtractor ex = new MediaExtractor();
        long[] a = new long[4096];
        int n = 0;
        try {
            ex.setDataSource(src.getAbsolutePath());
            int track = -1;
            for (int i = 0; i < ex.getTrackCount() && track < 0; i++) {
                String mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) track = i;
            }
            if (track < 0) return new long[0];
            ex.selectTrack(track);
            long t;
            while (!closed && (t = ex.getSampleTime()) >= 0) {
                if (n == a.length) a = Arrays.copyOf(a, n * 2);
                a[n++] = t;
                if (!ex.advance()) break;
            }
        } catch (Throwable e) {
            return new long[0];
        } finally {
            ex.release();
        }
        a = Arrays.copyOf(a, n);
        Arrays.sort(a); // les images sont rangées dans l'ordre de décodage, pas d'affichage
        return a;
    }

    // ------------------------------------------------------------------ navigation

    private int count() { return allFrames ? times.length : seconds; }

    private long timeAt(int pos) { return allFrames ? times[pos] : pos * SECOND_US; }

    private void step(int d) {
        if (current < 0) return;
        strip.stopScroll();
        goTo(current + d);
    }

    /** Amène l'image au centre de la pellicule et l'affiche en grand. */
    private void goTo(int pos) {
        if (count() == 0) return;
        pos = Math.max(0, Math.min(count() - 1, pos));
        lm.scrollToPositionWithOffset(pos, 0);
        select(pos);
    }

    private void select(int pos) {
        current = pos;
        long t = timeAt(pos);
        showLabel();
        if (t == wanted) return;
        wanted = t;
        sharp = -1;
        Bitmap small = cache.get(t);
        if (small != null) preview.setImageBitmap(small); // aperçu immédiat, l'image nette suit
        h.removeCallbacks(loadLarge);
        h.postDelayed(loadLarge, 100);
    }

    private void showLabel() {
        label.setText(stamp(timeAt(current)) + "  ·  " + (allFrames ? "image " : "seconde ")
                + (allFrames ? (current + 1) + " / " + times.length : current + " / " + (seconds - 1)));
    }

    private void setMode(boolean all) {
        if (all == allFrames || current < 0) return;
        if (all && times == null) {
            Toast.makeText(this, scanFailed ? "Vue indisponible pour ce format vidéo"
                    : "Repérage des images en cours, réessayez dans un instant", Toast.LENGTH_SHORT).show();
            return;
        }
        strip.stopScroll();
        long t = timeAt(current);
        allFrames = all;
        adapter.notifyDataSetChanged();
        styleTabs();
        goTo(all ? nearest(times, t) : (int) (t / SECOND_US));
    }

    static int nearest(long[] a, long t) {
        int i = Arrays.binarySearch(a, t);
        if (i >= 0) return i;
        i = -i - 1;
        if (i == 0) return 0;
        if (i == a.length) return a.length - 1;
        return t - a[i - 1] <= a[i] - t ? i - 1 : i;
    }

    /** « 0:12 » dans la vue par seconde, « 0:12,233 » (millièmes) dans la vue complète. */
    private String stamp(long us) {
        long ms = us / 1000;
        String s = FileUtil.formatTime((int) ms);
        return allFrames ? s + String.format(java.util.Locale.ROOT, ",%03d", ms % 1000) : s;
    }

    // ------------------------------------------------------------------ enregistrement

    /** Copie JPEG de l'image affichée, à la taille d'origine de la vidéo et dans le même dossier. */
    private void saveFrame() {
        if (saving || current < 0) return;
        saving = true;
        saveBtn.setAlpha(0.5f);
        strip.stopScroll();
        final long t = timeAt(current);
        large.exec.execute(() -> {
            File tmp = MediaEdit.tempFor(src, "jpg");
            File dst = null;
            try {
                Bitmap b = large.full(t);
                if (b == null) throw new IOException("image illisible");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    if (!b.compress(Bitmap.CompressFormat.JPEG, 95, out)) throw new IOException("jpeg");
                }
                long ms = t / 1000;
                dst = MediaEdit.finish(this, tmp, src, "jpg", String.format(java.util.Locale.ROOT,
                        "_image_%dm%02ds%03d", ms / 60000, ms / 1000 % 60, ms % 1000), false);
            } catch (Throwable e) {
                tmp.delete();
            }
            final File done = dst;
            h.post(() -> {
                saving = false;
                saveBtn.setAlpha(1f);
                Toast.makeText(getApplicationContext(), done != null ? "Image enregistrée : " + done.getName()
                        : "Impossible d'enregistrer cette image", Toast.LENGTH_LONG).show();
            });
        });
    }

    // ------------------------------------------------------------------ pellicule

    private static final class Cell extends RecyclerView.ViewHolder {
        final ImageView img;
        final TextView txt;
        volatile long time = -1;

        Cell(View v, ImageView img, TextView txt) {
            super(v);
            this.img = img;
            this.txt = txt;
        }
    }

    private final class FrameAdapter extends RecyclerView.Adapter<Cell> {
        @Override
        public int getItemCount() { return count(); }

        @Override
        public Cell onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout box = new LinearLayout(FramesActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setLayoutParams(new RecyclerView.LayoutParams(dp(72), -1));
            ImageView img = new ImageView(FramesActivity.this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundColor(Ui.CARD);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(-1, dp(96));
            il.setMargins(dp(1), 0, dp(1), 0);
            box.addView(img, il);
            TextView txt = new TextView(FramesActivity.this);
            txt.setTextColor(Ui.MUTED);
            txt.setTextSize(11);
            txt.setSingleLine(true);
            txt.setGravity(Gravity.CENTER);
            box.addView(txt, new LinearLayout.LayoutParams(-1, -1));
            final Cell c = new Cell(box, img, txt);
            box.setOnClickListener(v -> {
                int pos = c.getBindingAdapterPosition();
                if (pos >= 0) goTo(pos);
            });
            return c;
        }

        @Override
        public void onBindViewHolder(final Cell c, int pos) {
            final long t = timeAt(pos);
            c.time = t;
            c.txt.setText(stamp(t));
            Bitmap b = cache.get(t);
            c.img.setImageBitmap(b);
            if (b != null) return;
            thumbs.exec.execute(() -> {
                if (closed || c.time != t) return; // case déjà sortie de l'écran
                Bitmap known = cache.get(t);
                final Bitmap got = known != null ? known : thumbs.grab(t, dp(128));
                if (got == null) return;
                cache.put(t, got);
                h.post(() -> {
                    if (closed) return;
                    if (c.time == t) c.img.setImageBitmap(got);
                    if (t == wanted && sharp != t) preview.setImageBitmap(got);
                });
            });
        }

        @Override
        public void onViewRecycled(Cell c) {
            c.time = -1;
            c.img.setImageBitmap(null);
        }
    }

    /** Extrait des images de la vidéo ; tout se passe sur son propre fil. */
    private final class Grabber {
        final ExecutorService exec = Executors.newSingleThreadExecutor();
        private MediaMetadataRetriever r;

        private MediaMetadataRetriever get() {
            if (r == null) {
                MediaMetadataRetriever x = new MediaMetadataRetriever();
                x.setDataSource(src.getAbsolutePath());
                r = x;
            }
            return r;
        }

        /** Durée en ms, 0 si la vidéo est illisible. */
        long duration() {
            try {
                return Long.parseLong(get().extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            } catch (Throwable e) {
                return 0;
            }
        }

        /** Image affichée à cet instant précis, réduite pour tenir dans size × size. */
        Bitmap grab(long us, int size) {
            try {
                if (Build.VERSION.SDK_INT >= 27)
                    return get().getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, size, size);
                Bitmap b = get().getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST);
                if (b == null) return null;
                float k = Math.min(1f, size / (float) Math.max(b.getWidth(), b.getHeight()));
                return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)),
                        Math.max(1, Math.round(b.getHeight() * k)), true);
            } catch (Throwable e) {
                return null;
            }
        }

        /** Image à la taille d'origine de la vidéo. */
        Bitmap full(long us) {
            return get().getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST);
        }

        void close() {
            exec.execute(() -> {
                try { if (r != null) r.release(); } catch (Throwable ignored) { }
            });
            exec.shutdown();
        }
    }

    @Override
    protected void onDestroy() {
        closed = true;
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        thumbs.close();
        large.close();
        scan.shutdown();
    }
}
