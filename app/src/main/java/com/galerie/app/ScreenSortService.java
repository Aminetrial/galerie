package com.galerie.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lecture des captures en arrière-plan : le travail continue quand on change d'appli (notification avec barre de progression).
 * L'état est gardé dans des champs statiques pour que l'écran puisse se reconnecter à tout moment.
 */
public class ScreenSortService extends Service {
    private static final String CHANNEL = "tri_captures";
    private static final int NOTIF_RUN = 4201, NOTIF_DONE = 4202;

    public static final class State {
        public volatile boolean running, finished, cancelled;
        public volatile int done, total, unread, none;
        public volatile String source;
        /** capture -> pseudo deviné (seulement celles où quelque chose a été trouvé) */
        public final Map<MediaItem, String> found = Collections.synchronizedMap(new LinkedHashMap<>());
    }

    public interface Listener {
        void onChanged();
    }

    public static volatile State state;
    /** Captures à lire, préparées par l'écran (sur le fil principal) juste avant le lancement. */
    public static volatile List<MediaItem> pendingItems;
    public static volatile Listener listener;

    public static void start(Context c, String source) {
        Intent i = new Intent(c, ScreenSortService.class);
        i.putExtra("source", source);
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
        State cur = state;
        if (cur != null && cur.running) return START_NOT_STICKY;
        final String source = intent == null ? null : intent.getStringExtra("source");
        final State st = new State();
        st.source = source;
        st.running = true;
        state = st;
        createChannel();
        Notification n = build("Lecture des captures…", 0, 0, true, false);
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTIF_RUN, n);
        fire();
        new Thread(() -> run(st), "tri-captures").start();
        return START_NOT_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Tri des captures", NotificationManager.IMPORTANCE_LOW));
            }
        }
    }

    private Notification build(String text, int done, int total, boolean ongoing, boolean indeterminate) {
        Intent open = new Intent(this, ScreenSortActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_nav_photos)
                .setContentTitle("Galerie · tri des captures")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true)
                .setAutoCancel(!ongoing);
        if (ongoing) b.setProgress(Math.max(total, 1), done, indeterminate || total == 0);
        return b.build();
    }

    private void notifyRun(String text, int done, int total) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_RUN, build(text, done, total, true, false));
    }

    private void run(final State st) {
        final Context ctx = getApplicationContext();
        TextRecognizer[] recs = new TextRecognizer[2];
        // garde le processeur éveillé même écran éteint / appli quittée
        android.os.PowerManager.WakeLock wl = null;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wl = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "galerie:tri");
                wl.acquire(3 * 60 * 60 * 1000L);
            }
        } catch (Throwable ignored) { }
        try {
            final List<MediaItem> items = new ArrayList<>();
            List<MediaItem> pre = pendingItems;
            pendingItems = null;
            if (pre != null) items.addAll(pre);
            st.total = items.size();
            fire();
            final Map<String, String[]> cache = new ConcurrentHashMap<>(ScreenSort.loadCache(ctx));
            final AtomicInteger next = new AtomicInteger(0), done = new AtomicInteger(0);
            final AtomicInteger unread = new AtomicInteger(0), none = new AtomicInteger(0);
            final boolean[] cacheDirty = {false};

            Thread[] ws = new Thread[2];
            for (int w = 0; w < ws.length; w++) {
                final int wi = w;
                ws[w] = new Thread(() -> {
                    while (!st.cancelled) {
                        int i = next.getAndIncrement();
                        if (i >= items.size()) break;
                        MediaItem m = items.get(i);
                        File f = new File(m.path);
                        String mod = Long.toString(f.lastModified());
                        String[] ce = cache.get(m.path);
                        String pseudo = null;
                        boolean ok = false;
                        if (ce != null && ce[0].equals(mod)) {
                            pseudo = ce[1];
                            ok = true;
                        } else {
                            try {
                                if (recs[wi] == null) recs[wi] = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
                                ScreenSort.Detection d = m.video ? ScreenSort.readVideo(recs[wi], f) : ScreenSort.read(recs[wi], f);
                                if (d != null) {
                                    pseudo = d.pseudo;
                                    ok = true;
                                    cache.put(m.path, new String[]{mod, d.pseudo, Float.toString(d.score)});
                                    synchronized (cacheDirty) { cacheDirty[0] = true; }
                                }
                            } catch (Throwable t) {
                                ok = false;
                            }
                        }
                        if (!ok) unread.incrementAndGet();
                        else if (pseudo == null || pseudo.isEmpty()) none.incrementAndGet();
                        else st.found.put(m, pseudo);
                        int dn = done.incrementAndGet();
                        st.done = dn;
                        st.unread = unread.get();
                        st.none = none.get();
                        if (dn % 3 == 0 || dn == items.size()) fire();
                        if (dn % 10 == 0) notifyRun("Lecture… " + dn + " / " + items.size(), dn, items.size());
                        // sauvegarde régulière : si Android coupe l'appli, rien n'est à relire au prochain lancement
                        if (dn % 25 == 0) {
                            boolean dirty;
                            synchronized (cacheDirty) { dirty = cacheDirty[0]; cacheDirty[0] = false; }
                            if (dirty) ScreenSort.saveCache(ctx, new java.util.HashMap<>(cache));
                        }
                    }
                }, "tri-captures-" + w);
                ws[w].start();
            }
            for (Thread t : ws) t.join();
            if (cacheDirty[0]) ScreenSort.saveCache(ctx, new java.util.HashMap<>(cache));
        } catch (Throwable t) {
            st.unread = Math.max(st.unread, 1);
        } finally {
            for (TextRecognizer r : recs) if (r != null) { try { r.close(); } catch (Throwable ignored) { } }
            if (wl != null) { try { if (wl.isHeld()) wl.release(); } catch (Throwable ignored) { } }
            st.running = false;
            st.finished = true;
            stopForeground(true);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                String msg = st.cancelled ? "Analyse arrêtée" : "Analyse terminée : " + st.found.size() + " captures avec un pseudo. Touchez pour ranger.";
                nm.notify(NOTIF_DONE, build(msg, 0, 0, false, false));
            }
            fire();
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
    }
}
