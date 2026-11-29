package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Couper une vidéo : on choisit le début et la fin, la coupe se fait sans perte de qualité. */
public class TrimActivity extends Activity {
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_NEW_PATH = "new_path";
    public static final String EXTRA_REPLACED = "replaced";

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private File src;
    private VideoView video;
    private RangeBar bar;
    private TextView startLabel, lenLabel, endLabel, playBtn, saveBtn;
    private FrameLayout busyView;
    private ProgressBar busyBar;
    private TextView busyText;
    private long duration = 0;
    private boolean ready = false;
    private boolean busy = false;
    private volatile boolean cancel = false;

    private int dp(int v) { return Ui.dp(this, v); }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (ready && !busy) {
                int p = video.getCurrentPosition();
                long end = bar.getEnd();
                if (video.isPlaying() && p >= end) {
                    video.pause();
                    video.seekTo((int) end);
                    p = (int) end;
                    updatePlay();
                }
                bar.setPosition(p);
            }
            h.postDelayed(this, 80);
        }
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
        title.setText("Couper");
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

        // --- aperçu vidéo
        FrameLayout vf = new FrameLayout(this);
        vf.setBackgroundColor(0xFF000000);
        video = new VideoView(this);
        FrameLayout.LayoutParams vp = new FrameLayout.LayoutParams(-1, -1);
        vp.gravity = Gravity.CENTER;
        vf.addView(video, vp);
        root.addView(vf, new LinearLayout.LayoutParams(-1, 0, 1));

        // --- commandes
        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.VERTICAL);
        ctl.setBackgroundColor(Ui.BAR);
        ctl.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        startLabel = timeText(Gravity.START);
        lenLabel = timeText(Gravity.CENTER_HORIZONTAL);
        endLabel = timeText(Gravity.END);
        lenLabel.setTextColor(Ui.ACCENT);
        lenLabel.setTypeface(null, Typeface.BOLD);
        times.addView(startLabel, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(lenLabel, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(endLabel, new LinearLayout.LayoutParams(0, -2, 1));
        ctl.addView(times, new LinearLayout.LayoutParams(-1, -2));

        bar = new RangeBar(this);
        bar.setListener(new RangeBar.Listener() {
            @Override
            public void onRange(long s, long e, boolean startMoved) {
                if (ready) {
                    video.pause();
                    video.seekTo((int) (startMoved ? s : Math.max(s, e - 1500)));
                }
                updatePlay();
                updateLabels();
            }

            @Override
            public void onSeek(long pos) {
                if (ready) video.seekTo((int) pos);
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.setMargins(0, dp(6), 0, dp(6));
        ctl.addView(bar, bp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        Button setStart = chipButton("Début ici", v -> {
            if (!ready) return;
            long pos = video.getCurrentPosition();
            long end = bar.getEnd();
            if (pos > end - RangeBar.MIN_SPAN_MS) pos = Math.max(0, end - RangeBar.MIN_SPAN_MS);
            bar.setRange(pos, end);
            updateLabels();
        });
        Button setEnd = chipButton("Fin ici", v -> {
            if (!ready) return;
            long pos = video.getCurrentPosition();
            long start = bar.getStart();
            if (pos < start + RangeBar.MIN_SPAN_MS) pos = Math.min(duration, start + RangeBar.MIN_SPAN_MS);
            bar.setRange(start, pos);
            updateLabels();
        });
        playBtn = new TextView(this);
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setTextSize(15);
        playBtn.setTypeface(null, Typeface.BOLD);
        playBtn.setTextColor(0xFF0F1115);
        playBtn.setBackground(Ui.rect(this, Ui.TEXT, 22));
        playBtn.setOnClickListener(v -> togglePlay());
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(110), dp(44));
        pl.setMargins(dp(8), 0, dp(8), 0);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, dp(44), 1);
        btns.addView(setStart, cl);
        btns.addView(playBtn, pl);
        btns.addView(setEnd, new LinearLayout.LayoutParams(0, dp(44), 1));
        ctl.addView(btns, new LinearLayout.LayoutParams(-1, -2));

        TextView note = new TextView(this);
        note.setText("Coupe sans perte de qualité : le début peut reculer jusqu'à l'image clé précédente (quelques secondes au plus).");
        note.setTextColor(Ui.MUTED);
        note.setTextSize(12);
        note.setLineSpacing(0, 1.1f);
        note.setPadding(0, dp(8), 0, 0);
        ctl.addView(note, new LinearLayout.LayoutParams(-1, -2));
        root.addView(ctl, new LinearLayout.LayoutParams(-1, -2));
        frame.addView(root, new FrameLayout.LayoutParams(-1, -1));

        // --- voile « coupe en cours »
        busyView = new FrameLayout(this);
        busyView.setBackgroundColor(0xCC000000);
        busyView.setClickable(true);
        busyView.setVisibility(View.GONE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(28), dp(22), dp(28), dp(16));
        box.setBackground(Ui.rect(this, Ui.CARD, 16));
        busyText = new TextView(this);
        busyText.setTextColor(Ui.TEXT);
        busyText.setTextSize(15);
        busyText.setText("Coupe en cours… 0 %");
        box.addView(busyText);
        busyBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        busyBar.setMax(100);
        LinearLayout.LayoutParams bb = new LinearLayout.LayoutParams(dp(230), -2);
        bb.setMargins(0, dp(14), 0, dp(6));
        box.addView(busyBar, bb);
        Button cancelBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        cancelBtn.setText("Annuler");
        cancelBtn.setAllCaps(false);
        cancelBtn.setTextColor(Ui.ACCENT);
        cancelBtn.setOnClickListener(v -> cancel = true);
        box.addView(cancelBtn);
        busyView.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        frame.addView(busyView, new FrameLayout.LayoutParams(-1, -1));

        setContentView(frame);

        video.setOnPreparedListener((MediaPlayer mp) -> {
            duration = video.getDuration();
            bar.setDuration(duration);
            ready = true;
            video.seekTo(0);
            updateLabels();
            updatePlay();
        });
        video.setOnErrorListener((mp, what, extra) -> {
            Toast.makeText(this, "Impossible de lire cette vidéo", Toast.LENGTH_LONG).show();
            finish();
            return true;
        });
        video.setOnCompletionListener(mp -> updatePlay());
        video.setVideoPath(src.getAbsolutePath());
        updatePlay();
        updateLabels();
        h.post(ticker);
    }

    private TextView timeText(int gravity) {
        TextView t = new TextView(this);
        t.setTextColor(Ui.TEXT);
        t.setTextSize(14);
        t.setGravity(gravity);
        t.setText("0:00,0");
        return t;
    }

    private Button chipButton(String text, View.OnClickListener l) {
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

    private void updateLabels() {
        long s = bar.getStart(), e = bar.getEnd();
        startLabel.setText(MediaEdit.time(s));
        endLabel.setText(MediaEdit.time(e));
        lenLabel.setText("Durée " + MediaEdit.time(e - s));
    }

    private void updatePlay() {
        playBtn.setText(ready && video.isPlaying() ? "⏸  Pause" : "▶  Lire");
    }

    private void togglePlay() {
        if (!ready) return;
        if (video.isPlaying()) {
            video.pause();
        } else {
            int p = video.getCurrentPosition();
            if (p < bar.getStart() || p >= bar.getEnd() - 100) video.seekTo((int) bar.getStart());
            video.start();
        }
        updatePlay();
    }

    // ------------------------------------------------------------------ enregistrement

    private void askSave() {
        if (busy || !ready) return;
        final long s = bar.getStart(), e = bar.getEnd();
        if (s <= 0 && e >= duration - 50) {
            Toast.makeText(this, "Déplacez le début ou la fin avant d'enregistrer", Toast.LENGTH_SHORT).show();
            return;
        }
        video.pause();
        updatePlay();
        int mode = MediaEdit.saveMode(this);
        if (mode != 0) { save(mode == 2, s, e); return; }
        new AlertDialog.Builder(this)
                .setTitle("Enregistrer la coupe")
                .setItems(new String[]{
                        "Enregistrer une copie",
                        "Remplacer l'original"
                }, (d, which) -> save(which == 1, s, e))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void save(final boolean replace, final long s, final long e) {
        if (busy) return;
        busy = true;
        cancel = false;
        busyBar.setProgress(0);
        busyText.setText("Coupe en cours… 0 %");
        busyView.setVisibility(View.VISIBLE);
        bg.execute(() -> {
            File tmp = MediaEdit.tempFor(src, "mp4");
            try {
                Trimmer.cut(src.getAbsolutePath(), tmp, s, e, new Trimmer.Progress() {
                    @Override
                    public void percent(final int p) {
                        h.post(() -> {
                            busyBar.setProgress(p);
                            busyText.setText("Coupe en cours… " + p + " %");
                        });
                    }

                    @Override
                    public boolean cancelled() { return cancel; }
                });
                final File dst = MediaEdit.finish(this, tmp, src, "mp4", "_coupe", replace);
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
                tmp.delete();
                final boolean cancelled = cancel;
                final boolean unsupported = t instanceof IOException && "format non pris en charge".equals(t.getMessage());
                h.post(() -> {
                    busy = false;
                    busyView.setVisibility(View.GONE);
                    if (cancelled) Toast.makeText(this, "Coupe annulée", Toast.LENGTH_SHORT).show();
                    else Toast.makeText(this, unsupported ? "Ce format vidéo ne peut pas être coupé ici" : "Échec de la coupe",
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (ready) {
            video.pause();
            updatePlay();
        }
    }

    @Override
    protected void onDestroy() {
        cancel = true;
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        bg.shutdown();
        if (video != null) video.stopPlayback();
    }

    @Override
    public void onBackPressed() {
        if (busy) { cancel = true; return; }
        super.onBackPressed();
    }
}
