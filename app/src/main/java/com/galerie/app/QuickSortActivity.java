package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.ThumbnailUtils;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tri rapide « outfit » : toute la galerie, un média à la fois.
 * Double tap à droite = 👗 outfit (le mot « outfit » est ajouté au nom du fichier) ; double tap à gauche = pas outfit.
 * Chaque média trié est noté « déjà vu » et ne revient plus. 👗 Collection = tous les fichiers « outfit ».
 */
public class QuickSortActivity extends Activity {

    static final String WORD = "outfit";
    /** Mot ajouté au nom (« outfit » ou « favori »), type (0 photos+vidéos, 1 photos, 2 vidéos), ordre au hasard ou récent d'abord. */
    private String word = WORD, emoji = "👗", label = "outfit";
    private int kind = 0;
    private boolean rnd = true;
    private String cfg = WORD;
    private String SEEN_FILE = "quicksort_seen.txt";
    private String QUEUE_FILE = "quicksort_queue.txt";   // ordre restant, pour reprendre même après fermeture de l'appli

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService dec = Executors.newSingleThreadExecutor();

    private final List<MediaItem> queue = new ArrayList<>();
    private int pos = 0;
    private final Set<String> seen = new HashSet<>();
    private final ArrayDeque<String[]> undo = new ArrayDeque<>();   // {ancien chemin, nouveau chemin ou "" , index}
    private int sorted = 0, outfits = 0;

    // gardé en mémoire entre deux ouvertures : on reprend où on s'était arrêté, sans « préparation »
    private static List<MediaItem> sQueue;
    private static Set<String> sSeen;
    private static int sPos, sOutfits, sVersion = -1;
    private static String sCfg;

    private ImageView image;
    private android.widget.VideoView video;     // les vidéos se lisent directement ici (en boucle)
    private String playing;
    private TextView counter, badge, flash, hint, empty;
    private FrameLayout stage;
    private int token = 0;
    private final java.util.Map<String, Bitmap> pre = new java.util.HashMap<>();

    private ThumbLoader thumbs;
    private FrameLayout gridLayer;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        thumbs = new ThumbLoader(this);
        String w0 = getIntent().getStringExtra("word");
        if (w0 != null && !w0.trim().isEmpty() && !w0.equalsIgnoreCase(WORD)) {
            word = w0.trim().toLowerCase(java.util.Locale.ROOT);
            emoji = "⭐";
            label = word;
            kind = getIntent().getIntExtra("kind", 0);
            rnd = getIntent().getBooleanExtra("rnd", true);
            cfg = word + "_" + kind + "_" + (rnd ? "r" : "d");
            SEEN_FILE = "quicksort_seen_" + word + ".txt";          // chaque mot a son propre « déjà vu »
            QUEUE_FILE = "quicksort_queue_" + cfg + ".txt";
        }
        if (sCfg != null && !sCfg.equals(cfg)) sQueue = null;      // autre tri (outfit ↔ favori…) : liste propre

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        stage = new FrameLayout(this);
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        video = new android.widget.VideoView(this);
        video.setVisibility(View.GONE);
        stage.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        stage.addView(image, new FrameLayout.LayoutParams(-1, -1));
        badge = new TextView(this);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(13);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        badge.setBackground(Ui.rect(this, 0x99000000, 12));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        bl.setMargins(dp(12), dp(64), 0, 0);
        stage.addView(badge, bl);
        flash = new TextView(this);
        flash.setTextSize(44);
        flash.setTypeface(null, Typeface.BOLD);
        flash.setTextColor(Color.WHITE);
        flash.setGravity(Gravity.CENTER);
        flash.setAlpha(0f);
        stage.addView(flash, new FrameLayout.LayoutParams(-1, -1));
        empty = new TextView(this);
        empty.setTextColor(0xFFBBBBBB);
        empty.setTextSize(16);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(32), 0, dp(32), 0);
        empty.setVisibility(View.GONE);
        stage.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        final View touch = new View(this);        // couche des gestes au-dessus de l'image / de la vidéo
        stage.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, new FrameLayout.LayoutParams(-1, -1));

        // barre du haut : retour · compteur · ↩ · 👗
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(6), dp(8));
        top.setBackgroundColor(0x66000000);
        TextView back = topBtn("←");
        back.setOnClickListener(v -> finish());
        top.addView(back);
        counter = new TextView(this);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(14);
        counter.setSingleLine(true);
        top.addView(counter, new LinearLayout.LayoutParams(0, -2, 1));
        TextView undoB = topBtn("↩");
        undoB.setOnClickListener(v -> undoLast());
        top.addView(undoB);
        TextView coll = topBtn(emoji + " Collection");
        coll.setOnClickListener(v -> showCollection());
        top.addView(coll);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        hint = new TextView(this);
        hint.setText("⬅ double tap : pas " + label + "          double tap : " + emoji + " " + label + " ➡\nglisser = passer · vidéo : toucher = pause · appui long = ouvrir");
        hint.setTextColor(0xCCFFFFFF);
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(8), dp(8), dp(8), dp(14));
        hint.setBackgroundColor(0x66000000);
        root.addView(hint, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (e.getX() > stage.getWidth() / 2f) markOutfit(); else markNo();
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                MediaItem c = current();
                if (c != null && c.video && playing != null) {        // vidéo : toucher = pause / lecture
                    if (video.isPlaying()) video.pause(); else video.start();
                    return true;
                }
                openCurrent();
                return true;
            }
            @Override public void onLongPress(MotionEvent e) { openCurrent(); }   // appui long = ouvrir en grand
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null) return false;
                float dx = e2.getX() - e1.getX();
                if (Math.abs(dx) > dp(60) && Math.abs(dx) > Math.abs(e2.getY() - e1.getY())) {
                    if (dx < 0) skip(); else back();
                    return true;
                }
                return false;
            }
        });
        touch.setOnTouchListener((v, e) -> gd.onTouchEvent(e));

        setContentView(root);
        counter.setText("Préparation…");
        load();
    }

    private TextView topBtn(String t) {
        TextView b = new TextView(this);
        b.setText(t);
        b.setTextColor(Color.WHITE);
        b.setTextSize(t.length() > 2 ? 14 : 20);
        b.setTypeface(null, Typeface.BOLD);
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        return b;
    }

    // ------------------------------------------------------------------ données

    static boolean hasWord(String path, String w) {
        // sans le mot dans le chemin, inutile de découper le nom (94 000 fichiers)
        if (path.toLowerCase(java.util.Locale.ROOT).indexOf(w) < 0) return false;
        return TagMatch.matches(path, new String[]{w});
    }

    static boolean isOutfit(String path) { return hasWord(path, WORD); }

    private boolean isTagged(String path) { return hasWord(path, word); }

    private boolean wanted(MediaItem m) {
        if (!eligible(m)) return false;
        return kind == 0 || (kind == 1 ? !m.video : m.video);
    }

    /** Ordre : outfit = photos d'abord ; sinon au hasard, ou du plus récent au plus ancien. */
    private void order(List<MediaItem> q, int from) {
        if (!rnd) {
            List<MediaItem> sub = new ArrayList<>(q.subList(Math.max(0, from), q.size()));
            Collections.sort(sub, (a, b) -> Long.compare(b.date, a.date));
            for (int i = 0; i < sub.size(); i++) q.set(from + i, sub.get(i));
        } else if (word.equals(WORD)) photosFirst(q, from);
    }

    private static boolean eligible(MediaItem m) {
        return !m.path.contains("/.Galerie-coffre") && !ScreenSortActivity.isCaptureFolder(m.path);
    }

    private void load() {
        if (!MediaRepo.get().loaded) {                 // appli rouverte directement ici : on attend la galerie
            counter.setText("  La galerie se charge…");
            h.postDelayed(this::load, 400);
            return;
        }
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        final Context app = getApplicationContext();
        if (sQueue == null && new File(getFilesDir(), QUEUE_FILE).exists()) {
            // appli fermée depuis : on relit l'ordre enregistré (rapide), les nouveautés sont ajoutées ensuite
            new Thread(() -> {
                Set<String> sn = readSeen(app, SEEN_FILE);
                java.util.Map<String, MediaItem> byPath = new java.util.HashMap<>();
                for (MediaItem m : all) byPath.put(m.path, m);
                List<MediaItem> q = new ArrayList<>();
                Set<String> inQ = new HashSet<>();
                try (BufferedReader r = new BufferedReader(new FileReader(new File(app.getFilesDir(), QUEUE_FILE)))) {
                    String l;
                    while ((l = r.readLine()) != null) {
                        MediaItem m = byPath.get(l);
                        if (m != null && !sn.contains(l) && inQ.add(l)) q.add(m);
                    }
                } catch (Throwable ignored) { }
                List<MediaItem> add = new ArrayList<>();
                for (MediaItem m : all) if (!inQ.contains(m.path) && !sn.contains(m.path) && wanted(m) && !isTagged(m.path)) add.add(m);
                Collections.shuffle(add, new Random());
                q.addAll(add);
                order(q, 0);
                h.post(() -> {
                    if (isFinishing()) return;
                    seen.addAll(sn);
                    queue.clear();
                    queue.addAll(q);
                    pos = 0;
                    sVersion = MediaRepo.get().version;
                    save();
                    show();
                });
            }, "tri-rapide-reprise").start();
            return;
        }
        if (sQueue != null) {
            queue.addAll(sQueue);
            seen.addAll(sSeen);
            pos = Math.min(sPos, queue.size());
            outfits = sOutfits;
            order(queue, pos);
            show();
            final int ver = MediaRepo.get().version;
            if (ver != sVersion) {                     // nouveaux médias depuis : ajoutés à la suite, en arrière-plan
                final Set<String> known = new HashSet<>(seen);
                for (MediaItem m : queue) known.add(m.path);
                new Thread(() -> {
                    List<MediaItem> add = new ArrayList<>();
                    for (MediaItem m : all) if (wanted(m) && !known.contains(m.path) && !isTagged(m.path)) add.add(m);
                    Collections.shuffle(add, new Random());
                    h.post(() -> {
                        if (isFinishing()) return;
                        boolean wasEnd = current() == null;
                        queue.addAll(add);
                        order(queue, Math.min(queue.size(), pos + 1));   // le média affiché ne change pas
                        sVersion = ver;
                        save();
                        if (wasEnd || !add.isEmpty()) show();
                    });
                }, "tri-rapide+").start();
            }
            return;
        }
        new Thread(() -> {
            Set<String> s = readSeen(app, SEEN_FILE);
            List<MediaItem> q = new ArrayList<>();
            int done = 0;
            for (MediaItem m : all) {
                if (!wanted(m)) continue;
                if (s.contains(m.path) || isTagged(m.path)) { done++; continue; }
                q.add(m);
            }
            Collections.shuffle(q, new Random());
            order(q, 0);
            final int fDone = done;
            h.post(() -> {
                if (isFinishing()) return;
                seen.addAll(s);
                queue.clear();
                queue.addAll(q);
                pos = 0;
                sorted = fDone;
                sVersion = MediaRepo.get().version;
                save();
                show();
            });
        }, "tri-rapide").start();
    }

    private static Set<String> readSeen(Context c, String file) {
        Set<String> s = new HashSet<>();
        File f = new File(c.getFilesDir(), file);
        if (!f.exists()) return s;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("-")) s.remove(l.substring(1));
                else if (!l.isEmpty()) s.add(l);
            }
        } catch (Throwable ignored) { }
        return s;
    }

    private void appendSeen(final String line) {
        final File f = new File(getFilesDir(), SEEN_FILE);
        io.execute(() -> {
            try (FileWriter w = new FileWriter(f, true)) { w.write(line + "\n"); } catch (Throwable ignored) { }
        });
    }

    // ------------------------------------------------------------------ affichage

    private MediaItem current() { return pos >= 0 && pos < queue.size() ? queue.get(pos) : null; }

    /** Photos d'abord, vidéos ensuite (l'ordre au hasard est gardé à l'intérieur de chaque groupe). */
    static void photosFirst(List<MediaItem> q, int from) {
        if (from >= q.size()) return;
        List<MediaItem> photos = new ArrayList<>(), videos = new ArrayList<>();
        for (int i = Math.max(0, from); i < q.size(); i++) (q.get(i).video ? videos : photos).add(q.get(i));
        int k = Math.max(0, from);
        for (MediaItem m : photos) q.set(k++, m);
        for (MediaItem m : videos) q.set(k++, m);
    }

    private void save() {
        sQueue = new ArrayList<>(queue);
        sSeen = new HashSet<>(seen);
        sPos = pos;
        sOutfits = outfits;
        sCfg = cfg;
    }

    private int savedPos = -1, savedSize = -1;

    @Override
    protected void onPause() {
        super.onPause();
        if (video != null && video.isPlaying()) video.pause();
        if (!queue.isEmpty() || sQueue != null) save();
        if (queue.isEmpty() || (pos == savedPos && queue.size() == savedSize)) return;
        savedPos = pos;
        savedSize = queue.size();
        // ordre restant écrit sur le téléphone : même si Android ferme l'appli, on reprend ici sans préparation
        final List<String> rest = new ArrayList<>();
        for (int i = Math.max(0, pos); i < queue.size(); i++) rest.add(queue.get(i).path);
        final File f = new File(getFilesDir(), QUEUE_FILE), tmp = new File(getFilesDir(), QUEUE_FILE + ".tmp");
        io.execute(() -> {
            try (java.io.BufferedWriter w = new java.io.BufferedWriter(new FileWriter(tmp))) {
                for (String p0 : rest) { w.write(p0); w.write('\n'); }
            } catch (Throwable t) { return; }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
        });
    }

    private void show() {
        // déjà trié ailleurs (ou renommé « outfit ») depuis : on saute
        while (current() != null && (seen.contains(current().path) || isTagged(current().path))) pos++;
        int left = Math.max(0, queue.size() - pos), vids = 0;
        for (int i = Math.max(0, pos); i < queue.size(); i++) if (queue.get(i).video) vids++;
        int phot = left - vids;
        counter.setText("  " + (phot > 0 ? phot + " photos" + (vids > 0 ? " puis " + vids + " vidéos" : "") : vids + " vidéos")
                + " · " + outfits + " " + emoji);
        final MediaItem m = current();
        if (m == null) {
            stopVideo();
            image.setImageDrawable(null);
            badge.setVisibility(View.GONE);
            empty.setVisibility(View.VISIBLE);
            empty.setText(queue.isEmpty() ? "Tout a déjà été trié 🎉\n\nLes nouveaux médias apparaîtront ici.\n« " + emoji + " Collection » pour revoir « " + label + " »."
                    : "Fin de la liste 🎉\n\n« " + emoji + " Collection » pour revoir « " + label + " ».");
            return;
        }
        empty.setVisibility(View.GONE);
        File f = new File(m.path);
        File p = f.getParentFile();
        badge.setVisibility(View.VISIBLE);
        badge.setText((m.video ? "▶ " : "") + (p != null ? p.getName() : ""));
        final int t = ++token;
        image.setVisibility(View.VISIBLE);
        playVideo(m, t);
        Bitmap ready = pre.remove(m.path);
        if (ready != null) image.setImageBitmap(ready);
        else {
            image.setImageDrawable(null);
            thumbs.load(m, image);   // aperçu tout de suite, puis la grande image
            dec.execute(() -> {
                final Bitmap bm = decode(m);
                h.post(() -> { if (t == token && bm != null) image.setImageBitmap(bm); });
            });
        }
        preloadNext();
    }

    /** Vidéo : lecture directe en boucle (l'aperçu reste affiché jusqu'au démarrage). Photo : lecture arrêtée. */
    private void playVideo(final MediaItem m, final int t) {
        if (m == null || !m.video) { stopVideo(); return; }
        if (m.path.equals(playing) && video.getVisibility() == View.VISIBLE) return;
        stopVideo();
        playing = m.path;
        video.setVisibility(View.VISIBLE);
        video.setOnPreparedListener(mp -> {
            if (t != token) return;
            mp.setLooping(true);
            video.start();
            image.setVisibility(View.INVISIBLE);
        });
        video.setOnErrorListener((mp, what, extra) -> { image.setVisibility(View.VISIBLE); return true; });
        try { video.setVideoPath(m.path); } catch (Throwable e) { image.setVisibility(View.VISIBLE); }
    }

    private void stopVideo() {
        playing = null;
        try { video.stopPlayback(); } catch (Throwable ignored) { }
        video.setVisibility(View.GONE);
    }

    private void preloadNext() {
        for (int k = 1; k <= 2; k++) {
            final int i = pos + k;
            if (i >= queue.size()) break;
            final MediaItem n = queue.get(i);
            if (pre.containsKey(n.path)) continue;
            dec.execute(() -> {
                final Bitmap bm = decode(n);
                h.post(() -> {
                    if (bm == null) return;
                    if (pre.size() > 4) pre.clear();
                    pre.put(n.path, bm);
                });
            });
        }
    }

    private Bitmap decode(MediaItem m) {
        int w = getResources().getDisplayMetrics().widthPixels, hh = getResources().getDisplayMetrics().heightPixels;
        try {
            File f = new File(m.path);
            if (m.video) {
                if (Build.VERSION.SDK_INT >= 29) return ThumbnailUtils.createVideoThumbnail(f, new Size(w, hh), null);
                return ThumbnailUtils.createVideoThumbnail(m.path, android.provider.MediaStore.Images.Thumbnails.FULL_SCREEN_KIND);
            }
            Bitmap bm = FileUtil.decodeSampled(f, w, hh);
            return rotateExif(f, bm);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap rotateExif(File f, Bitmap bm) {
        if (bm == null) return null;
        try {
            android.media.ExifInterface ex = new android.media.ExifInterface(f.getAbsolutePath());
            int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL);
            int deg = o == android.media.ExifInterface.ORIENTATION_ROTATE_90 ? 90 : o == android.media.ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : o == android.media.ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            if (deg == 0) return bm;
            android.graphics.Matrix mx = new android.graphics.Matrix();
            mx.postRotate(deg);
            return Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), mx, true);
        } catch (Throwable t) {
            return bm;
        }
    }

    private void flash(String s, int color) {
        flash.setText(s);
        flash.setTextColor(color);
        flash.animate().cancel();
        flash.setAlpha(1f);
        flash.setScaleX(0.8f);
        flash.setScaleY(0.8f);
        flash.animate().alpha(0f).scaleX(1.2f).scaleY(1.2f).setDuration(450).start();
    }

    // ------------------------------------------------------------------ actions

    private void markNo() {
        MediaItem m = current();
        if (m == null) return;
        seen.add(m.path);
        appendSeen(m.path);
        undo.push(new String[]{m.path, "", String.valueOf(pos)});
        sorted++;
        flash("✕", 0xFFFF8A80);
        stage.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        pos++;
        show();
    }

    private void markOutfit() {
        final MediaItem m = current();
        if (m == null) return;
        final String old = m.path;
        List<String> known = KeywordRename.words(this);
        boolean has = false;
        for (String k : known) if (k.equalsIgnoreCase(word)) { has = true; break; }
        if (!has && known.size() < KeywordRename.MAX_WORDS) { known.add(word); KeywordRename.saveWords(this, known); }
        List<String[]> plan = KeywordRename.planAppend(Collections.singletonList(m), Collections.singletonList(word), known);
        String np = old;
        if (!plan.isEmpty()) {
            File src = new File(plan.get(0)[0]), dst = new File(plan.get(0)[1]);
            if (dst.exists() || !src.renameTo(dst)) { toast("Impossible de renommer ce fichier"); return; }
            np = dst.getAbsolutePath();
            afterRename(m, old, np);
        }
        seen.add(np);
        appendSeen(np);
        undo.push(new String[]{old, np, String.valueOf(pos)});
        sorted++;
        outfits++;
        flash(emoji, Color.WHITE);
        stage.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        pos++;
        show();
    }

    private void afterRename(MediaItem m, final String old, final String np) {
        MediaRepo repo = MediaRepo.get();
        repo.moved(m, np);
        Favorites.rename(old, np);
        repo.dirty = true;
        thumbs.forget(old);
        final Context app = getApplicationContext();
        io.execute(() -> {
            try {
                SearchIndex.moved(app, old, np);
                List<String> o = new ArrayList<>(), n = new ArrayList<>();
                o.add(old);
                n.add(np);
                ScreenSort.renameInCache(app, o, n);
                List<String> touched = new ArrayList<>(o);
                touched.add(np);
                MediaRepo.scan(app, touched);
            } catch (Throwable ignored) { }
        });
    }

    private void skip() {
        if (current() == null) return;
        pos++;
        show();
    }

    private void back() {
        if (pos <= 0) return;
        pos--;
        show();
    }

    private void undoLast() {
        String[] u = undo.poll();
        if (u == null) { toast("Rien à annuler"); return; }
        String old = u[0], np = u[1];
        int at = Integer.parseInt(u[2]);
        if (!np.isEmpty() && !np.equals(old)) {
            MediaItem m = null;
            for (MediaItem x : queue) if (x.path.equals(np)) { m = x; break; }
            File src = new File(np), dst = new File(old);
            if (m != null && src.exists() && !dst.exists() && src.renameTo(dst)) afterRename(m, np, old);
            else { toast("Impossible de remettre le nom"); return; }
            outfits = Math.max(0, outfits - 1);
        }
        String key = np.isEmpty() ? old : np;
        seen.remove(key);
        appendSeen("-" + key);
        sorted = Math.max(0, sorted - 1);
        pos = Math.max(0, Math.min(at, queue.size()));
        toast("Annulé");
        show();
    }

    private void openCurrent() {
        MediaItem m = current();
        if (m == null) return;
        ArrayList<String> ps = new ArrayList<>();
        ps.add(m.path);
        ViewerActivity.sPaths = ps;
        Intent it = new Intent(this, ViewerActivity.class);
        it.putExtra("index", 0);
        it.putExtra("random", false);
        startActivity(it);
    }

    // ------------------------------------------------------------------ collection

    private void showCollection() {
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        new Thread(() -> {                                  // recherche hors de l'écran (plus de blocage)
            final List<MediaItem> list = new ArrayList<>();
            for (MediaItem m : all) if (isTagged(m.path)) list.add(m);
            Collections.sort(list, (a, b) -> Long.compare(b.date, a.date));
            h.post(() -> {
                if (isFinishing()) return;
                if (list.isEmpty()) { toast("Aucun « " + label + " » pour l'instant"); return; }
                showCollection(list);
            });
        }, "collection").start();
    }

    private void showCollection(final List<MediaItem> list) {
        final ArrayList<String> paths = new ArrayList<>();
        for (MediaItem m : list) paths.add(m.path);

        final android.app.Dialog d = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(8), dp(6), dp(8));
        TextView close = topBtn("←");
        close.setOnClickListener(v -> d.dismiss());
        bar.addView(close);
        TextView title = new TextView(this);
        title.setText(emoji + " " + label.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + label.substring(1) + " · " + list.size());
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView rnd = topBtn("🔀");
        rnd.setOnClickListener(v -> {
            ViewerActivity.sPaths = paths;
            Intent it = new Intent(this, ViewerActivity.class);
            it.putExtra("index", new Random().nextInt(paths.size()));
            it.putExtra("random", true);
            startActivity(it);
        });
        bar.addView(rnd);
        box.addView(bar);

        final int cell = getResources().getDisplayMetrics().widthPixels / 3;
        androidx.recyclerview.widget.RecyclerView rv = new androidx.recyclerview.widget.RecyclerView(this);
        rv.setLayoutManager(new androidx.recyclerview.widget.GridLayoutManager(this, 3));
        rv.setAdapter(new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            @Override public int getItemCount() { return list.size(); }
            @Override public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                ImageView iv = new ImageView(QuickSortActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setPadding(dp(1), dp(1), dp(1), dp(1));
                iv.setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, cell));
                return new androidx.recyclerview.widget.RecyclerView.ViewHolder(iv) { };
            }
            @Override public void onBindViewHolder(androidx.recyclerview.widget.RecyclerView.ViewHolder hd, int p) {
                ImageView iv = (ImageView) hd.itemView;
                iv.setImageDrawable(null);
                thumbs.load(list.get(p), iv);
                iv.setOnClickListener(v -> {
                    ViewerActivity.sPaths = paths;
                    Intent it = new Intent(QuickSortActivity.this, ViewerActivity.class);
                    it.putExtra("index", hd.getAdapterPosition());
                    it.putExtra("random", false);
                    startActivity(it);
                });
            }
        });
        box.addView(rv, new LinearLayout.LayoutParams(-1, 0, 1));
        d.setContentView(box);
        d.show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (video != null && playing != null && video.getVisibility() == View.VISIBLE) video.start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopVideo();
        io.shutdown();
        dec.shutdownNow();
        thumbs.shutdown();
    }
}
