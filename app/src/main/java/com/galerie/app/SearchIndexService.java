package com.galerie.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.SegmentationMask;
import com.google.mlkit.vision.segmentation.Segmenter;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Analyse des images pour la recherche (texte lu, contenu, empreinte), en arrière-plan avec une notification.
 * Tout se fait sur le téléphone, sans Internet. Une image déjà analysée n'est pas relue.
 */
public class SearchIndexService extends Service {
    private static final String CHANNEL = "index_recherche";
    private static final int NOTIF_RUN = 4301, NOTIF_DONE = 4302;

    public static final class State {
        public volatile boolean running, cancelled;
        public volatile int done, total;
    }

    public interface Listener { void onChanged(); }

    public static volatile State state;
    public static volatile List<MediaItem> pendingItems;
    public static volatile boolean pendingHumanOnly;   // Inspo : seulement « y a-t-il une personne ? » (rapide)
    public static volatile Listener listener;

    public static boolean isRunning() {
        State s = state;
        return s != null && s.running;
    }

    public static void start(Context c, List<MediaItem> items) { start(c, items, false); }

    public static void start(Context c, List<MediaItem> items, boolean humanOnly) {
        pendingItems = new ArrayList<>(items);
        pendingHumanOnly = humanOnly;
        Intent i = new Intent(c, SearchIndexService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    private static void fire() {
        Listener l = listener;
        if (l != null) l.onChanged();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (isRunning()) return START_NOT_STICKY;
        final State st = new State();
        st.running = true;
        state = st;
        createChannel();
        Notification n = build("Analyse des images…", 0, 0, true);
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTIF_RUN, n);
        fire();
        new Thread(() -> run(st), "index-recherche").start();
        return START_NOT_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Analyse pour la recherche", NotificationManager.IMPORTANCE_LOW));
            }
        }
    }

    private Notification build(String text, int done, int total, boolean ongoing) {
        Intent open = new Intent(this, SearchActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_nav_photos)
                .setContentTitle("Galerie · recherche dans les images")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true)
                .setAutoCancel(!ongoing);
        if (ongoing) b.setProgress(Math.max(total, 1), done, total == 0);
        return b.build();
    }

    private void notifyRun(String text, int done, int total) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_RUN, build(text, done, total, true));
    }

    private void run(final State st) {
        final Context ctx = getApplicationContext();
        android.os.PowerManager.WakeLock wl = null;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wl = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "galerie:index");
                wl.acquire(6 * 60 * 60 * 1000L);
            }
        } catch (Throwable ignored) { }
        final ImageLabeler[] labelers = new ImageLabeler[2];
        final TextRecognizer[] recs = new TextRecognizer[2];
        try {
            final List<MediaItem> items = new ArrayList<>();
            List<MediaItem> pre = pendingItems;
            pendingItems = null;
            final boolean humanOnly = pendingHumanOnly;
            pendingHumanOnly = false;
            if (pre != null) items.addAll(pre);
            st.total = items.size();
            fire();
            final Map<String, SearchIndex.Entry> idx = SearchIndex.load(ctx);
            final AtomicInteger next = new AtomicInteger(0), done = new AtomicInteger(0);
            Thread[] ws = new Thread[2];
            for (int w = 0; w < ws.length; w++) {
                final int wi = w;
                ws[w] = new Thread(() -> {
                    while (!st.cancelled) {
                        int i = next.getAndIncrement();
                        if (i >= items.size()) break;
                        MediaItem m = items.get(i);
                        try {
                            if (humanOnly) {   // Inspo : juste « personne ou pas »
                                Bitmap b = loadBitmap(m, 512);
                                if (b != null) {
                                    try { HumanIndex.put(ctx, m.path, new File(m.path).lastModified(), HumanIndex.detect(b), SearchIndex.dhash(b), true); }
                                    finally { b.recycle(); }
                                }
                                int dn = done.incrementAndGet();
                                st.done = dn;
                                if (dn % 5 == 0 || dn == items.size()) fire();
                                if (dn % 20 == 0) notifyRun("Inspo… " + dn + " / " + items.size(), dn, items.size());
                                if (dn % 200 == 0) HumanIndex.save(ctx);
                                continue;
                            }
                            if (labelers[wi] == null) {
                                labelers[wi] = ImageLabeling.getClient(new ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build());
                                recs[wi] = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
                            }
                            SearchIndex.Entry e = analyze(ctx, m, labelers[wi], recs[wi]);
                            if (e != null) idx.put(m.path, e);
                        } catch (Throwable t) {
                            CrashLog.note("Analyse " + m.path + " : " + t);
                        }
                        int dn = done.incrementAndGet();
                        st.done = dn;
                        if (dn % 3 == 0 || dn == items.size()) fire();
                        if (dn % 10 == 0) notifyRun("Analyse… " + dn + " / " + items.size(), dn, items.size());
                        if (dn % 50 == 0) { SearchIndex.save(ctx); ClipIndex.flush(ctx); DinoIndex.flush(ctx); ColorIndex.flush(ctx); HumanIndex.save(ctx); }
                    }
                }, "index-recherche-" + w);
                ws[w].start();
            }
            for (Thread t : ws) t.join();
            HumanIndex.save(ctx);
            DinoIndex.flush(ctx);
            ColorIndex.flush(ctx);
            SearchIndex.save(ctx);
            ClipIndex.flush(ctx);
        } catch (Throwable t) {
            CrashLog.note("Index recherche : " + t);
        } finally {
            for (ImageLabeler l : labelers) if (l != null) { try { l.close(); } catch (Throwable ignored) { } }
            for (TextRecognizer r : recs) if (r != null) { try { r.close(); } catch (Throwable ignored) { } }
            if (wl != null) { try { if (wl.isHeld()) wl.release(); } catch (Throwable ignored) { } }
            st.running = false;
            stopForeground(true);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                Notification n = build(st.cancelled ? "Analyse arrêtée : " + st.done + " / " + st.total
                        : "Analyse terminée : " + st.done + " images. Vous pouvez chercher.", 0, 0, false);
                nm.notify(NOTIF_DONE, n);
            }
            fire();
            stopSelf();
        }
    }

    /** Une image (ou une image de la vidéo) : texte, étiquettes, empreinte. */
    static SearchIndex.Entry analyze(Context ctx, MediaItem m, ImageLabeler labeler, TextRecognizer rec) throws Exception {
        File f = new File(m.path);
        // déjà analysée en rapide : on ne calcule que ce qui manque (vecteur IA, DINOv2, personne) — bien plus rapide
        SearchIndex.Entry old = SearchIndex.load(ctx).get(m.path);
        if (old != null && old.colors != null && old.mtime == f.lastModified()) {
            boolean needClip = ClipModel.use(ctx) && !ClipIndex.has(ClipIndex.load(ctx), m);
            boolean needDino = DinoModel.available(ctx) && !DinoIndex.has(DinoIndex.load(ctx), m);
            boolean needHuman = !HumanIndex.isFresh(HumanIndex.load(ctx), m);
            boolean needColor = !ColorIndex.has(ColorIndex.load(ctx), m);
            if (!needClip && !needDino && !needHuman && !needColor) return old;
            Bitmap b = loadBitmap(m, 640);
            if (b == null) return old;
            try {
                if (needClip) {
                    Bitmap person = personOnly(b);
                    float[] v = ClipModel.embedImage(ctx, person != null ? person : b);
                    if (person != null) person.recycle();
                    if (v != null) {
                        byte[] q = ClipModel.quantize(v);
                        byte[] stored = java.util.Arrays.copyOf(q, q.length + 1);
                        stored[q.length] = (byte) (person != null ? 1 : 0);
                        ClipIndex.put(ctx, m.path, old.mtime, stored);
                    }
                }
                if (needDino) {
                    float[] dv = DinoModel.embed(ctx, b);
                    if (dv != null) DinoIndex.put(ctx, m.path, old.mtime, DinoModel.quantize(dv));
                }
                if (needHuman) HumanIndex.put(ctx, m.path, old.mtime, HumanIndex.detect(b), old.hash, old.hasHash);
                if (needColor) ColorIndex.put(ctx, m.path, old.mtime, ColorHist.ofImage(b));
            } finally {
                b.recycle();
            }
            return old;
        }
        Bitmap bmp = loadBitmap(m, 1280);
        if (bmp == null) return null;
        try {
            SearchIndex.Entry e = new SearchIndex.Entry();
            e.path = m.path;
            e.mtime = f.lastModified();
            e.hash = SearchIndex.dhash(bmp);
            e.hasHash = true;
            e.colors = SearchIndex.colors(bmp);
            try { HumanIndex.put(ctx, m.path, e.mtime, HumanIndex.detect(bmp), e.hash, true); } catch (Throwable ignored) { }
            try { ColorIndex.put(ctx, m.path, e.mtime, ColorHist.ofImage(bmp)); } catch (Throwable ignored) { }   // couleurs des vêtements
            if (DinoModel.available(ctx)) {   // ressemblance image ↔ image
                float[] dv = DinoModel.embed(ctx, bmp);
                if (dv != null) DinoIndex.put(ctx, m.path, e.mtime, DinoModel.quantize(dv));
            }
            // modèle mode (si choisi) : seulement la personne, fond grisé
            if (ClipModel.use(ctx)) {
                Bitmap person = personOnly(bmp);
                float[] v = ClipModel.embedImage(ctx, person != null ? person : bmp);
                if (person != null) person.recycle();
                if (v != null) {
                    byte[] q = ClipModel.quantize(v);
                    byte[] stored = java.util.Arrays.copyOf(q, q.length + 1);
                    stored[q.length] = (byte) (person != null ? 1 : 0);   // 1 = une personne a été trouvée
                    ClipIndex.put(ctx, m.path, e.mtime, stored);
                }
            }
            InputImage img = InputImage.fromBitmap(bmp, 0);
            List<ImageLabel> labels = Tasks.await(labeler.process(img), 30, TimeUnit.SECONDS);
            e.labels = labelsToString(labels);
            Text t = Tasks.await(rec.process(img), 30, TimeUnit.SECONDS);
            String txt = SearchIndex.norm(t.getText());
            if (txt.length() > 3000) txt = txt.substring(0, 3000);
            e.text = txt;
            return e;
        } finally {
            bmp.recycle();
        }
    }

    private static Segmenter segmenter;

    private static synchronized Segmenter segmenter() {
        if (segmenter == null) {
            segmenter = Segmentation.getClient(new SelfieSegmenterOptions.Builder()
                    .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build());
        }
        return segmenter;
    }

    /** Masque « personne » d'une petite image : [confiances], [[largeur, hauteur]] ; null si échec. */
    static float[][] personMask(Bitmap s) {
        try {
            SegmentationMask mask = Tasks.await(segmenter().process(InputImage.fromBitmap(s, 0)), 30, TimeUnit.SECONDS);
            int mw = mask.getWidth(), mh = mask.getHeight();
            java.nio.ByteBuffer bb = mask.getBuffer();
            bb.rewind();
            java.nio.FloatBuffer fb = bb.asFloatBuffer();
            float[] conf = new float[mw * mh];
            fb.get(conf, 0, Math.min(conf.length, fb.remaining()));
            return new float[][]{conf, {mw, mh}};
        } catch (Throwable t) {
            return null;
        }
    }

    /** Part de l'image couverte par une personne (0 à 1). */
    static float personCoverage(Bitmap src) {
        try {
            float k = Math.min(1f, 384f / Math.max(src.getWidth(), src.getHeight()));
            Bitmap s = k < 1f ? Bitmap.createScaledBitmap(src, Math.max(1, Math.round(src.getWidth() * k)),
                    Math.max(1, Math.round(src.getHeight() * k)), true) : src;
            SegmentationMask mask = Tasks.await(segmenter().process(InputImage.fromBitmap(s, 0)), 30, TimeUnit.SECONDS);
            if (s != src) s.recycle();
            int mw = mask.getWidth(), mh = mask.getHeight();
            java.nio.ByteBuffer bb = mask.getBuffer();
            bb.rewind();
            java.nio.FloatBuffer fb = bb.asFloatBuffer();
            int n = Math.min(mw * mh, fb.remaining()), fg = 0;
            for (int i = 0; i < n; i++) if (fb.get(i) > 0.6f) fg++;
            return n == 0 ? 0f : (float) fg / n;
        } catch (Throwable t) {
            return 0f;
        }
    }

    /**
     * Détoure la personne : le fond devient gris neutre et l'image est recadrée sur elle.
     * Renvoie null s'il n'y a pas de personne (moins de 4 % de l'image).
     */
    static Bitmap personOnly(Bitmap src) {
        try {
            float k = Math.min(1f, 512f / Math.max(src.getWidth(), src.getHeight()));
            Bitmap s = k < 1f ? Bitmap.createScaledBitmap(src, Math.max(1, Math.round(src.getWidth() * k)),
                    Math.max(1, Math.round(src.getHeight() * k)), true) : src;
            SegmentationMask mask = Tasks.await(segmenter().process(InputImage.fromBitmap(s, 0)), 30, TimeUnit.SECONDS);
            int mw = mask.getWidth(), mh = mask.getHeight(), w = s.getWidth(), h = s.getHeight();
            java.nio.ByteBuffer bb = mask.getBuffer();
            bb.rewind();
            java.nio.FloatBuffer fb = bb.asFloatBuffer();
            float[] conf = new float[mw * mh];
            fb.get(conf, 0, Math.min(conf.length, fb.remaining()));
            int minX = w, minY = h, maxX = -1, maxY = -1, fg = 0;
            for (int y = 0; y < h; y++) {
                int my = Math.min(mh - 1, y * mh / h);
                for (int x = 0; x < w; x++) {
                    int mx = Math.min(mw - 1, x * mw / w);
                    if (conf[my * mw + mx] > 0.5f) {
                        fg++;
                        if (x < minX) minX = x;
                        if (x > maxX) maxX = x;
                        if (y < minY) minY = y;
                        if (y > maxY) maxY = y;
                    }
                }
            }
            if (fg < w * h * 0.04f || maxX <= minX || maxY <= minY) { if (s != src) s.recycle(); return null; }
            int padX = (maxX - minX) / 12, padY = (maxY - minY) / 12;
            minX = Math.max(0, minX - padX); minY = Math.max(0, minY - padY);
            maxX = Math.min(w - 1, maxX + padX); maxY = Math.min(h - 1, maxY + padY);
            int cw = maxX - minX + 1, ch = maxY - minY + 1;
            int[] px = new int[cw * ch];
            s.getPixels(px, 0, cw, minX, minY, cw, ch);
            final int gr = 123, gg = 117, gb = 104;   // gris neutre (moyenne du modèle) : le fond ne compte plus
            for (int y = 0; y < ch; y++) {
                int my = Math.min(mh - 1, (y + minY) * mh / h);
                for (int x = 0; x < cw; x++) {
                    int mx = Math.min(mw - 1, (x + minX) * mw / w);
                    float a = Math.max(0f, Math.min(1f, conf[my * mw + mx]));
                    int p = px[y * cw + x];
                    int r = Math.round(((p >> 16) & 0xFF) * a + gr * (1 - a));
                    int g = Math.round(((p >> 8) & 0xFF) * a + gg * (1 - a));
                    int b = Math.round((p & 0xFF) * a + gb * (1 - a));
                    px[y * cw + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
                }
            }
            if (s != src) s.recycle();
            return Bitmap.createBitmap(px, cw, ch, Bitmap.Config.ARGB_8888);
        } catch (Throwable t) {
            return null;
        }
    }

    static String labelsToString(List<ImageLabel> labels) {
        StringBuilder sb = new StringBuilder();
        for (ImageLabel l : labels) {
            if (sb.length() > 0) sb.append(',');
            sb.append(l.getText().toLowerCase(Locale.ROOT).replace(',', ' ').replace(':', ' '))
                    .append(':').append(String.format(Locale.ROOT, "%.2f", l.getConfidence()));
        }
        return sb.toString();
    }

    /** Image redressée selon l'EXIF ; pour une vidéo, une image vers 1 s. */
    static Bitmap loadBitmap(MediaItem m, int side) {
        if (m.video) {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(m.path);
                Bitmap b = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (b == null) return null;
                float k = Math.min(1f, (float) side / Math.max(b.getWidth(), b.getHeight()));
                if (k < 1f) {
                    Bitmap s = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
                    if (s != b) b.recycle();
                    b = s;
                }
                return b;
            } catch (Throwable t) {
                return null;
            } finally {
                try { r.release(); } catch (Throwable ignored) { }
            }
        }
        Bitmap b = FileUtil.decodeSampled(new File(m.path), side, side);
        if (b == null) return null;
        int rot = 0;
        try {
            ExifInterface ex = new ExifInterface(m.path);
            int o = ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            rot = o == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : o == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : o == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        } catch (Throwable ignored) { }
        if (rot != 0) {
            Matrix mx = new Matrix();
            mx.postRotate(rot);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), mx, true);
            if (r != b) b.recycle();
            b = r;
        }
        return b;
    }
}
