package com.galerie.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.MediaStore;

import androidx.core.app.NotificationCompat;

import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Tri automatique des nouvelles captures : Android réveille ce travail quand une image est ajoutée.
 * Il lit seulement les nouvelles captures du dossier choisi, mémorise le pseudo trouvé, et prévient par une notification.
 * Rien n'est déplacé : on valide dans l'écran « Trier par pseudo ».
 */
public class ScreenSortJob extends JobService {
    private static final int JOB_ID = 4210;
    private static final int NOTIF_NEW = 4203;
    private static final String CHANNEL = "tri_captures";
    private static final int MAX_PER_RUN = 150;

    private volatile boolean stop = false;

    public static boolean enabled(Context c) {
        return c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getBoolean("ss_auto", true);
    }

    /** (Re)programme le réveil sur ajout d'image. Sans effet si l'option est coupée ou si aucun dossier n'est choisi. */
    public static void schedule(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            String src = c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getString("ss_source", null);
            if (!enabled(c) || src == null) { js.cancel(JOB_ID); return; }
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, ScreenSortJob.class))
                    .addTriggerContentUri(new JobInfo.TriggerContentUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                    .setTriggerContentUpdateDelay(10_000)
                    .setTriggerContentMaxDelay(120_000)
                    .build();
            js.schedule(job);
        } catch (Throwable ignored) { }
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        stop = false;
        new Thread(() -> {
            try { work(); } catch (Throwable ignored) { }
            jobFinished(params, false);
            schedule(getApplicationContext()); // un réveil « nouvelle image » ne sert qu'une fois
        }, "tri-auto").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        stop = true;
        schedule(getApplicationContext());
        return false;
    }

    private void work() throws Exception {
        Context ctx = getApplicationContext();
        ScreenSortService.State st = ScreenSortService.state;
        if (st != null && st.running) return; // une analyse manuelle est en cours
        String src = ctx.getSharedPreferences("galerie", Context.MODE_PRIVATE).getString("ss_source", null);
        if (src == null) return;
        File[] files = new File(src).listFiles();
        if (files == null) return;
        Map<String, String[]> cache = ScreenSort.loadCache(ctx);
        TextRecognizer rec = null;
        int read = 0, withPseudo = 0;
        try {
            for (File f : files) {
                if (stop || read >= MAX_PER_RUN) break;
                if (!f.isFile() || !FileUtil.isImage(f) || f.getName().startsWith(".")) continue;
                String mod = Long.toString(f.lastModified());
                String[] ce = cache.get(f.getAbsolutePath());
                if (ce != null && ce[0].equals(mod)) continue;
                if (rec == null) rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
                ScreenSort.Detection d;
                try { d = ScreenSort.read(rec, f); } catch (Throwable t) { d = null; }
                if (d == null) continue;
                cache.put(f.getAbsolutePath(), new String[]{mod, d.pseudo, Float.toString(d.score)});
                read++;
                if (!d.pseudo.isEmpty()) withPseudo++;
            }
        } finally {
            if (rec != null) { try { rec.close(); } catch (Throwable ignored) { } }
        }
        if (read > 0) ScreenSort.saveCache(ctx, new HashMap<>(cache));
        if (withPseudo > 0) notifyNew(ctx, withPseudo);
    }

    private static void notifyNew(Context c, int n) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Tri des captures", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(c, ScreenSortActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(NOTIF_NEW, new NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_nav_photos)
                .setContentTitle("Galerie · nouvelles captures")
                .setContentText(n + (n > 1 ? " nouvelles captures prêtes à ranger" : " nouvelle capture prête à ranger"))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build());
    }
}
