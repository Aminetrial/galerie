package com.galerie.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.ScaleGestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Visionneuse photo + lecteur vidéo.
 *
 * Une seule barre de commandes : ↻ relancer · ⏮ précédent · ⏯ · ⏭ suivant · 🔀 aléatoire (on/off).
 * - Aléatoire activé : « suivant » (bouton, glissement, fin de vidéo, fin du délai d'une image)
 *   tire un élément au hasard, sans répétition ; « précédent » revient à l'élément vu avant.
 * - Aléatoire désactivé : suivant / précédent suivent l'ordre de la liste affichée
 *   (tout, un dossier, une recherche).
 * - Fin d'une vidéo, ou délai d'une image (réglage 5 s / 10 s) : passage automatique au suivant.
 */
public class ViewerActivity extends Activity {

    public static ArrayList<String> sPaths;
    /** Vrai si un fichier a été renommé depuis la visionneuse : la recherche se met à jour au retour. */
    public static volatile boolean sTaggedFromViewer;
    private List<String> tagWords;
    private String tagQuery;
    private Button tagBtn;
    /** Dernier média affiché : la galerie se replace dessus au retour (comme la galerie Redmi). */
    public static volatile String sLastPath;

    private ArrayList<String> paths;
    private static final int REQ_EDIT = 41;
    private int index;
    private boolean randomMode;
    private ScaleGestureDetector scaler;
    private float zoom = 1f, panX = 0f, panY = 0f, lastX, lastY;
    private long lastScaleTime = 0;
    private int tapLeft = Taps.NEXT;
    private int tapRight = Taps.FAV;
    private ImageView heartPop;
    private int randomKind = 2; // 0 = vidéos seulement, 1 = photos seulement, 2 = les deux
    private int photoDelay = 0; // secondes ; 0 = pas de passage automatique des images
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private final ArrayList<Integer> shuffleBag = new ArrayList<>();

    private FrameLayout root;
    private ImageView imageView;
    private VideoView videoView;
    private LinearLayout topBar, bottom, seekBlock;
    private TextView title, folderView, counter, timeCur, timeTotal;
    private SeekBar seek;
    private ImageButton playBtn, randomBtn, favBtn;
    private Button back10Btn, fwd10Btn;
    private LinearLayout snack;
    private TextView snackText;
    private String pendingPath;
    private int pendingIndex = -1;
    private final Runnable commitRunnable = this::commitPending;

    private boolean controlsVisible = true;
    private boolean userSeeking = false;
    private boolean isVideo = false;
    private boolean slidePaused = false;
    private int resumePos = -1;
    private int loadToken = 0;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private GestureDetector gestures;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (isVideo && !userSeeking) {
                int cur = videoView.getCurrentPosition();
                int dur = videoView.getDuration();
                if (dur > 0) {
                    seek.setMax(dur);
                    seek.setProgress(cur);
                    timeCur.setText(FileUtil.formatTime(cur));
                    timeTotal.setText(FileUtil.formatTime(dur));
                }
            }
            h.postDelayed(this, 400);
        }
    };

    private final Runnable autoHide = () -> {
        boolean video = isVideo && videoView.isPlaying() && !userSeeking;
        boolean slide = !isVideo && photoDelay > 0 && !slidePaused;
        if (video || slide) setControlsVisible(false);
    };

    private final Runnable slideNext = () -> {
        if (!isVideo && !slidePaused) autoAdvance();
    };

    // ------------------------------------------------------------------ cycle de vie

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashLog.start(this);
        Favorites.init(this);
        SharedPreferences hintPrefs = getSharedPreferences("galerie", MODE_PRIVATE);
        if (!hintPrefs.getBoolean("hint_seen", false)) {
            hintPrefs.edit().putBoolean("hint_seen", true).apply();
            Toast.makeText(this, "Astuce : glissez pour changer de média, pincez pour zoomer, 🗑 pour mettre à la corbeille (annulable), ⋮ pour partager ou déplacer.", Toast.LENGTH_LONG).show();
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        android.content.SharedPreferences prefs = getSharedPreferences("galerie", MODE_PRIVATE);
        photoDelay = prefs.getInt("photo_delay", 0);
        tapLeft = Taps.left(prefs);
        tapRight = Taps.right(prefs);
        randomKind = prefs.getInt("random_kind", 2);
        if (state != null) {
            paths = sPaths;
            index = state.getInt("index", 0);
            resumePos = state.getInt("pos", -1);
            randomMode = state.getBoolean("random", false);
        } else {
            paths = sPaths;
            index = getIntent().getIntExtra("index", 0);
            randomMode = getIntent().getBooleanExtra("random", false) || prefs.getBoolean("random_on", false);
        }
        if (paths == null || paths.isEmpty()) {
            finish();
            return;
        }
        // ouverte depuis une recherche Rapide / IA : bouton « 🏷 Mettre dans « mot » »
        tagWords = getIntent().getStringArrayListExtra("tag_words");
        tagQuery = getIntent().getStringExtra("tag_query");
        if (index < 0 || index >= paths.size()) index = 0;

        buildUi();
        setupGestures();
        show(index);
        h.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (paths != null && index >= 0 && index < paths.size()) sLastPath = paths.get(index);
        commitPending();
        h.removeCallbacks(slideNext);
        if (isVideo) {
            resumePos = videoView.getCurrentPosition();
            videoView.pause();
            updatePlayButton();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isVideo && paths != null) scheduleSlide();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("index", index);
        out.putInt("pos", isVideo ? videoView.getCurrentPosition() : -1);
        out.putBoolean("random", randomMode);
    }

    @Override
    protected void onDestroy() {
        commitPending();
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        loader.shutdownNow();
        if (videoView != null) videoView.stopPlayback();
    }

    // ------------------------------------------------------------------ interface

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private Button btn(String text, int sp, View.OnClickListener l) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(sp);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(v -> {
            l.onClick(v);
            scheduleAutoHide();
        });
        return b;
    }

    private ImageButton ibtn(int res, View.OnClickListener l) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setColorFilter(Color.WHITE);
        b.setBackground(null);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        b.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            l.onClick(v);
            scheduleAutoHide();
        });
        return b;
    }

    private GradientDrawable gradient(boolean fromTop) {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                fromTop ? new int[]{0xCC000000, 0x00000000} : new int[]{0x00000000, 0xCC000000});
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(0x33FFFFFF);
        return d;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        imageView = new ImageView(this);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(imageView, new FrameLayout.LayoutParams(-1, -1));

        videoView = new VideoView(this);
        root.addView(videoView, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        // --- barre du haut : ← nom + dossier · position · ⋮
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackground(gradient(true));
        topBar.setPadding(dp(4), dp(4), dp(8), dp(12));
        ImageButton back = ibtn(R.drawable.ic_back, v -> finish());
        back.setContentDescription("Retour");
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(0x33FFFFFF);
        back.setBackground(bb);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(46), dp(46));
        blp.leftMargin = dp(4);
        topBar.addView(back, blp);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        titleCol.addView(title);
        folderView = new TextView(this);
        folderView.setTextColor(0xB8FFFFFF);
        folderView.setTextSize(11.5f);
        folderView.setSingleLine(true);
        folderView.setEllipsize(android.text.TextUtils.TruncateAt.START);
        titleCol.addView(folderView);
        LinearLayout.LayoutParams tcl = new LinearLayout.LayoutParams(0, -2, 1);
        tcl.leftMargin = dp(4);
        tcl.rightMargin = dp(8);
        topBar.addView(titleCol, tcl);
        counter = new TextView(this);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(12);
        counter.setSingleLine(true);
        counter.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(0x29FFFFFF);
        cg.setCornerRadius(dp(14));
        counter.setBackground(cg);
        topBar.addView(counter);
        favBtn = ibtn(R.drawable.ic_heart, v -> toggleFavorite());
        favBtn.setPadding(dp(11), dp(11), dp(11), dp(11));
        favBtn.setContentDescription("Favori");
        topBar.addView(favBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        ImageButton more = ibtn(R.drawable.ic_more, v -> showMenu(v));
        more.setPadding(dp(11), dp(11), dp(11), dp(11));
        more.setContentDescription("Plus d'options : partager, déplacer, propriétés");
        topBar.addView(more, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(topBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // --- bas : progression (vidéo) + une seule ligne : ↻ ⏮ ⏯ ⏭ 🔀 | 🗑
        bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackground(gradient(false));
        bottom.setPadding(dp(12), dp(18), dp(12), dp(14));

        seekBlock = new LinearLayout(this);
        seekBlock.setOrientation(LinearLayout.HORIZONTAL);
        seekBlock.setGravity(Gravity.CENTER_VERTICAL);
        seekBlock.setPadding(dp(4), 0, dp(4), dp(6));
        timeCur = new TextView(this);
        timeCur.setTextColor(0xFFE0E0E0);
        timeCur.setTextSize(12);
        timeCur.setText("0:00");
        timeTotal = new TextView(this);
        timeTotal.setTextColor(0xFFE0E0E0);
        timeTotal.setTextSize(12);
        timeTotal.setGravity(Gravity.END);
        timeTotal.setText("0:00");
        seek = new SeekBar(this);
        seekBlock.addView(timeCur);
        seekBlock.addView(seek, new LinearLayout.LayoutParams(0, -2, 1));
        seekBlock.addView(timeTotal);
        bottom.addView(seekBlock);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable pg = new GradientDrawable();
        pg.setColor(0xDB161920);
        pg.setCornerRadius(dp(28));
        pill.setBackground(pg);

        back10Btn = skipButton("−10", "Reculer de 10 secondes", -10000);
        fwd10Btn = skipButton("+10", "Avancer de 10 secondes", 10000);
        ImageButton prevBtn = ibtn(R.drawable.ic_prev, v -> prev());
        prevBtn.setContentDescription("Précédent");
        prevBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        playBtn = ibtn(R.drawable.ic_pause, v -> togglePlay());
        playBtn.setContentDescription("Lecture ou pause");
        playBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable playBg = new GradientDrawable();
        playBg.setShape(GradientDrawable.OVAL);
        playBg.setColor(Color.WHITE);
        playBtn.setBackground(playBg);
        playBtn.setColorFilter(0xFF0F1115);
        ImageButton nextBtn = ibtn(R.drawable.ic_next, v -> next());
        nextBtn.setContentDescription("Suivant");
        nextBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        randomBtn = ibtn(R.drawable.ic_shuffle, v -> toggleRandom());
        randomBtn.setContentDescription("Mode aléatoire (appui long : vidéos, photos ou les deux)");
        randomBtn.setOnLongClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            chooseRandomKind();
            return true;
        });
        randomBtn.setPadding(dp(9), dp(9), dp(9), dp(9));
        ImageButton delBtn = ibtn(R.drawable.ic_delete, v -> deleteOneClick());
        delBtn.setContentDescription("Supprimer");
        delBtn.setPadding(dp(11), dp(11), dp(11), dp(11));
        delBtn.setColorFilter(0xFFFF7B7B);
        GradientDrawable delBg = new GradientDrawable();
        delBg.setShape(GradientDrawable.OVAL);
        delBg.setColor(0x2EFF5C5C);
        delBtn.setBackground(delBg);

        // 🔀 à gauche · ⏮ −10 ⏯ +10 ⏭ au centre · 🗑 à droite (−10 / +10 seulement pour une vidéo)
        // 🔀 et 🗑 occupent la même largeur (44 dp) : le groupe du milieu est centré sur l'écran
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp(38), dp(38));
        rl.leftMargin = dp(3);
        rl.rightMargin = dp(3);
        pill.addView(randomBtn, rl);
        pill.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        pill.addView(prevBtn, new LinearLayout.LayoutParams(dp(42), dp(44)));
        pill.addView(back10Btn, new LinearLayout.LayoutParams(dp(40), dp(40)));
        pill.addView(playBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        pill.addView(fwd10Btn, new LinearLayout.LayoutParams(dp(40), dp(40)));
        pill.addView(nextBtn, new LinearLayout.LayoutParams(dp(42), dp(44)));
        pill.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        pill.addView(delBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        bottom.addView(pill, new LinearLayout.LayoutParams(-1, -2));
        if (tagWords != null && !tagWords.isEmpty()) {
            tagBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
            tagBtn.setAllCaps(false);
            tagBtn.setTextColor(Color.WHITE);
            tagBtn.setTextSize(14);
            tagBtn.setPadding(dp(18), dp(8), dp(18), dp(8));
            tagBtn.setMinHeight(0);
            tagBtn.setMinimumHeight(0);
            tagBtn.setOnClickListener(v -> tagCurrent());
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
            tl.gravity = Gravity.CENTER_HORIZONTAL;
            tl.bottomMargin = dp(8);
            bottom.addView(tagBtn, 0, tl);
        }
        root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        // --- bandeau « supprimé · ANNULER » (indépendant des commandes)
        snack = new LinearLayout(this);
        snack.setOrientation(LinearLayout.HORIZONTAL);
        snack.setGravity(Gravity.CENTER_VERTICAL);
        snack.setPadding(dp(16), 0, dp(6), 0);
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(0xFF2A2F3A);
        sg.setCornerRadius(dp(12));
        snack.setBackground(sg);
        snack.setElevation(dp(8));
        snackText = new TextView(this);
        snackText.setTextColor(Color.WHITE);
        snackText.setTextSize(14);
        snack.addView(snackText, new LinearLayout.LayoutParams(0, -2, 1));
        Button undoBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        undoBtn.setText("ANNULER");
        undoBtn.setTextColor(0xFF7DB0FF);
        undoBtn.setTextSize(14);
        undoBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        undoBtn.setMinWidth(0);
        undoBtn.setMinimumWidth(0);
        undoBtn.setContentDescription("Annuler la suppression");
        undoBtn.setOnClickListener(v -> undoDelete());
        snack.addView(undoBtn, new LinearLayout.LayoutParams(-2, dp(44)));
        snack.setVisibility(View.GONE);
        FrameLayout.LayoutParams snl = new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM);
        snl.leftMargin = dp(12);
        snl.rightMargin = dp(12);
        snl.bottomMargin = dp(84);
        root.addView(snack, snl);

        setContentView(root);
        styleRandomBtn();

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) timeCur.setText(FileUtil.formatTime(p));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                userSeeking = true;
                h.removeCallbacks(autoHide);
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                userSeeking = false;
                videoView.seekTo(s.getProgress());
                scheduleAutoHide();
            }
        });

        videoView.setOnPreparedListener(mp -> {
            seek.setMax(Math.max(0, videoView.getDuration()));
            if (resumePos > 0) {
                videoView.seekTo(resumePos);
                resumePos = -1;
            }
            videoView.start();
            updatePlayButton();
            scheduleAutoHide();
        });
        // fin de vidéo : suivant (ou aléatoire si activé)
        videoView.setOnCompletionListener(mp -> {
            updatePlayButton();
            autoAdvance();
        });
        videoView.setOnErrorListener((mp, what, extra) -> {
            Toast.makeText(this, "Impossible de lire cette vidéo", Toast.LENGTH_SHORT).show();
            updatePlayButton();
            return true;
        });
    }

    private void popHeart(boolean added) {
        if (heartPop == null) {
            heartPop = new ImageView(this);
            heartPop.setScaleType(ImageView.ScaleType.FIT_CENTER);
            heartPop.setPadding(dp(8), dp(8), dp(8), dp(8));
            heartPop.setVisibility(View.GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER);
            root.addView(heartPop, lp);
        }
        heartPop.animate().cancel();
        heartPop.setImageResource(added ? R.drawable.ic_heart_filled : R.drawable.ic_heart);
        heartPop.setColorFilter(added ? 0xFFFF5A6E : 0xFFFFFFFF);
        heartPop.setAlpha(0f);
        heartPop.setScaleX(0.6f);
        heartPop.setScaleY(0.6f);
        heartPop.setVisibility(View.VISIBLE);
        heartPop.animate().alpha(1f).scaleX(1.1f).scaleY(1.1f).setDuration(160)
                .withEndAction(() -> heartPop.animate().alpha(0f).scaleX(1.3f).scaleY(1.3f).setStartDelay(260).setDuration(240)
                        .withEndAction(() -> heartPop.setVisibility(View.GONE)).start()).start();
    }

    private void updateFavIcon() {
        if (favBtn == null || paths == null || index < 0 || index >= paths.size()) return;
        boolean fav = Favorites.is(paths.get(index));
        favBtn.setImageResource(fav ? R.drawable.ic_heart_filled : R.drawable.ic_heart);
        favBtn.setColorFilter(fav ? 0xFFFF5A6E : Color.WHITE);
        favBtn.setContentDescription(fav ? "Retirer des favoris" : "Ajouter aux favoris");
    }

    private void toggleFavorite() {
        toggleFavorite(false);
    }

    /** Double-tap (fromGesture) : gros cœur au centre ; bouton ♥ : petit message. */
    private void toggleFavorite(boolean fromGesture) {
        boolean now = Favorites.toggle(paths.get(index));
        updateFavIcon();
        if (fromGesture) {
            popHeart(now);
            return;
        }
        favBtn.animate().cancel();
        favBtn.setScaleX(1f);
        favBtn.setScaleY(1f);
        favBtn.animate().scaleX(1.3f).scaleY(1.3f).setDuration(110)
                .withEndAction(() -> favBtn.animate().scaleX(1f).scaleY(1f).setDuration(110).start()).start();
        Toast.makeText(this, now ? "Ajouté aux favoris" : "Retiré des favoris", Toast.LENGTH_SHORT).show();
    }

    private void doTapAction(int action) {
        switch (action) {
            case Taps.NEXT: next(); break; // suivant, ou au hasard si l'aléatoire est activé
            case Taps.FAV: toggleFavorite(true); break;
            default: break;
        }
    }

    private Button skipButton(String text, String description, final int ms) {
        Button b = btn(text, 13, v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            skip(ms);
        });
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setContentDescription(description);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0x1FFFFFFF);
        b.setBackground(g);
        return b;
    }

    private void styleRandomBtn() {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(randomMode ? Ui.ACCENT : 0x00000000);
        randomBtn.setBackground(g);
        randomBtn.setColorFilter(randomMode ? Color.WHITE : 0x99FFFFFF);
    }

    private void toggleRandom() {
        randomMode = !randomMode;
        shuffleBag.clear();
        getSharedPreferences("galerie", MODE_PRIVATE).edit().putBoolean("random_on", randomMode).apply();
        styleRandomBtn();
        Toast.makeText(this, randomMode ? "Aléatoire activé · " + MainActivity.randomKindName(randomKind).toLowerCase(java.util.Locale.FRANCE)
                : "Aléatoire désactivé", Toast.LENGTH_SHORT).show();
    }

    private void updateButtonsForType() {
        boolean slide = !isVideo && photoDelay > 0;
        int v = isVideo || slide ? View.VISIBLE : View.GONE;
        playBtn.setVisibility(v);
        int vv = isVideo ? View.VISIBLE : View.GONE;
        back10Btn.setVisibility(vv);
        fwd10Btn.setVisibility(vv);
        seekBlock.setVisibility(isVideo ? View.VISIBLE : View.GONE);
    }

    private void setControlsVisible(boolean v) {
        controlsVisible = v;
        fade(topBar, v);
        fade(bottom, v);
        if (v) scheduleAutoHide();
    }

    private void fade(final View view, boolean show) {
        view.animate().cancel();
        if (show) {
            view.setVisibility(View.VISIBLE);
            view.animate().alpha(1f).setDuration(150).start();
        } else {
            view.animate().alpha(0f).setDuration(150).withEndAction(() -> view.setVisibility(View.GONE)).start();
        }
    }

    private void scheduleAutoHide() {
        h.removeCallbacks(autoHide);
        if (isVideo || photoDelay > 0) h.postDelayed(autoHide, 4000);
    }

    // ------------------------------------------------------------------ menu : dossier, déplacer, supprimer

    private void updateFolderLabel(File f) {
        File parent = f.getParentFile();
        String p = parent != null ? parent.getAbsolutePath() : "";
        String base = android.os.Environment.getExternalStorageDirectory().getAbsolutePath();
        if (p.startsWith(base)) p = p.substring(base.length());
        while (p.startsWith("/")) p = p.substring(1);
        folderView.setText(p.isEmpty() ? "Stockage" : p.replace("/", " / "));
    }

    // ------------------------------------------------------------------ mots-clés (appui long)

    private FrameLayout kwPanel;
    private final List<String> kwChosen = new ArrayList<>();
    private List<String> kwAll = new ArrayList<>();
    private String kwPath;
    private boolean kwWasPlaying;

    private android.widget.EditText kwFilter;
    private FlowLayout kwChips;
    private TextView kwName;
    private LinearLayout kwCard;

    /** Demi-panneau des mots-clés : filtre en haut, mots récents puis tous les mots en pastilles. */
    private void openKeywordPanel() {
        if (paths == null || index < 0 || index >= paths.size()) return;
        kwPath = paths.get(index);
        if (kwPath.contains("/.Galerie-coffre/")) { Toast.makeText(this, "Renommage indisponible dans le coffre-fort", Toast.LENGTH_SHORT).show(); return; }
        commitPending();
        kwWasPlaying = isVideo && videoView.isPlaying();
        if (kwWasPlaying) videoView.pause();
        h.removeCallbacks(slideNext);
        updatePlayButton();
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        kwAll = KeywordRename.words(this);
        kwChosen.clear();
        kwChosen.addAll(KeywordRename.wordsIn(new File(kwPath).getName(), kwAll));

        kwPanel = new FrameLayout(this);
        kwPanel.setBackgroundColor(0x66000000); // la photo reste visible au-dessus
        kwPanel.setClickable(true);
        kwPanel.setOnClickListener(v -> closeKeywordPanel(true)); // toucher à côté = valider
        root.addView(kwPanel, new FrameLayout.LayoutParams(-1, -1));
        buildKeywordPanel();
    }

    private void buildKeywordPanel() {
        int screenH = getResources().getDisplayMetrics().heightPixels;
        kwCard = new LinearLayout(this);
        kwCard.setOrientation(LinearLayout.VERTICAL);
        kwCard.setClickable(true); // ne ferme pas quand on touche la carte
        kwCard.setBackground(Ui.rect(this, 0xF014171D, 22));
        kwCard.setPadding(dp(14), dp(14), dp(14), dp(10));

        kwName = new TextView(this);
        kwName.setTextColor(Color.WHITE);
        kwName.setTextSize(17);
        kwName.setTypeface(null, android.graphics.Typeface.BOLD);
        kwName.setSingleLine(true);
        kwName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        kwName.setBackground(Ui.rect(this, 0xFF22262E, 10));
        kwName.setPadding(dp(12), dp(8), dp(12), dp(8));
        kwCard.addView(kwName, new LinearLayout.LayoutParams(-1, -2));
        // appui long → aussi « voir le dossier » de ce média
        TextView seeDir = new TextView(this);
        File curDir = new File(paths.get(index)).getParentFile();
        seeDir.setText("📁  Voir le dossier « " + (curDir != null ? curDir.getName() : "?") + " »");
        seeDir.setTextColor(Ui.ACCENT);
        seeDir.setTextSize(15);
        seeDir.setTypeface(null, android.graphics.Typeface.BOLD);
        seeDir.setPadding(dp(12), dp(10), dp(12), dp(4));
        seeDir.setOnClickListener(v -> openFolderOfCurrent());
        kwCard.addView(seeDir, new LinearLayout.LayoutParams(-1, -2));

        kwFilter = new android.widget.EditText(this);
        kwFilter.setSingleLine(true);
        kwFilter.setHint("🔍  Chercher un mot-clé…");
        kwFilter.setHintTextColor(0xFF8A8F99);
        kwFilter.setTextColor(Color.WHITE);
        kwFilter.setTextSize(16);
        kwFilter.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        kwFilter.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        kwFilter.setBackground(Ui.rect(this, 0xFF22262E, 10));
        kwFilter.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
        fl.setMargins(0, dp(8), 0, dp(8));
        kwCard.addView(kwFilter, fl);
        kwFilter.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { refreshKw(); }
        });
        // Entrée : ajoute le premier mot trouvé (ou crée le mot tapé)
        kwFilter.setOnEditorActionListener((v, id, ev) -> {
            String q = SearchIndex.norm(kwFilter.getText().toString().trim());
            if (q.isEmpty()) { hideKwKeyboard(); return true; }
            String hit = null;
            for (String w : kwAll) if (SearchIndex.norm(w).startsWith(q)) { hit = w; break; }
            if (hit == null) for (String w : kwAll) if (SearchIndex.norm(w).contains(q)) { hit = w; break; }
            if (hit != null) { if (!kwChosen.contains(hit)) kwChosen.add(hit); }
            else addTypedWord();
            kwFilter.setText("");
            return true;
        });
        // clavier ouvert : le panneau passe en haut pour ne pas être caché
        kwFilter.setOnFocusChangeListener((v, has) -> placeKwCard(has));

        kwChips = new FlowLayout(this, dp(7));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(kwChips, new FrameLayout.LayoutParams(-1, -2));
        kwCard.addView(sv, new LinearLayout.LayoutParams(-1, (int) (screenH * 0.26f)));

        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        btns.setPadding(0, dp(8), 0, 0);
        TextView sim = new TextView(this);
        sim.setText("🔎 Similaires");
        sim.setTextColor(Color.WHITE);
        sim.setTextSize(15);
        GradientDrawable sg = Ui.rect(this, 0xFF262B36, 20);
        sg.setStroke(dp(1), 0xFF5A5F69);
        sim.setBackground(sg);
        sim.setPadding(dp(14), dp(10), dp(14), dp(10));
        sim.setOnClickListener(v -> {
            String path = kwPath;
            closeKeywordPanel(false);
            Intent si = new Intent(this, SearchActivity.class);
            si.putExtra("similar_path", path);
            startActivity(si);
        });
        btns.addView(sim);
        View sp = new View(this);
        btns.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));
        TextView cancel = new TextView(this);
        cancel.setText("Annuler");
        cancel.setTextColor(Color.WHITE);
        cancel.setTextSize(16);
        cancel.setPadding(dp(16), dp(10), dp(16), dp(10));
        cancel.setOnClickListener(v -> closeKeywordPanel(false));
        btns.addView(cancel);
        TextView ok = new TextView(this);
        ok.setText("OK");
        ok.setTextColor(0xFF0F1115);
        ok.setTextSize(16);
        ok.setTypeface(null, android.graphics.Typeface.BOLD);
        ok.setBackground(Ui.rect(this, Ui.ACCENT, 20));
        ok.setPadding(dp(28), dp(10), dp(28), dp(10));
        ok.setOnClickListener(v -> closeKeywordPanel(true));
        btns.addView(ok);
        kwCard.addView(btns);

        kwPanel.addView(kwCard);
        placeKwCard(false);
        refreshKw();
    }

    private void placeKwCard(boolean top) {
        if (kwCard == null) return;
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-1, -2, top ? Gravity.TOP : Gravity.BOTTOM);
        cl.setMargins(dp(6), top ? dp(30) : 0, dp(6), top ? 0 : dp(10));
        kwCard.setLayoutParams(cl);
    }

    private void hideKwKeyboard() {
        if (kwFilter == null) return;
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(kwFilter.getWindowToken(), 0);
        kwFilter.clearFocus();
    }

    /** Crée le mot tapé dans le filtre et l'ajoute au nom. */
    private void addTypedWord() {
        String x = KeywordRename.clean(kwFilter.getText().toString());
        if (x.isEmpty()) return;
        if (!kwAll.contains(x)) {
            if (kwAll.size() >= KeywordRename.MAX_WORDS) {
                Toast.makeText(this, KeywordRename.MAX_WORDS + " mots-clés au maximum", Toast.LENGTH_SHORT).show();
                return;
            }
            kwAll.add(x);
            KeywordRename.saveWords(this, kwAll);
        }
        if (!kwChosen.contains(x)) kwChosen.add(x);
    }

    /** Redessine l'aperçu du nom et les pastilles (le filtre garde le clavier). */
    private void refreshKw() {
        if (kwPanel == null || kwChips == null) return;
        kwName.setText(kwNewName());
        kwChips.removeAllViews();
        String q = SearchIndex.norm(kwFilter.getText().toString().trim());
        List<String> shown = new ArrayList<>();
        if (q.isEmpty()) {
            for (String w : kwChosen) if (!shown.contains(w)) shown.add(w);           // déjà dans le nom
            for (String w : KeywordRename.recent(this)) if (kwAll.contains(w) && !shown.contains(w)) shown.add(w); // récents
            int firstOther = shown.size();
            for (String w : kwAll) if (!shown.contains(w)) shown.add(w);
            for (int i = 0; i < shown.size(); i++) {
                if (i == firstOther && firstOther > 0 && firstOther < shown.size()) kwChips.addView(kwSep());
                kwChips.addView(kwChip(shown.get(i)));
            }
        } else {
            for (String w : kwAll) if (SearchIndex.norm(w).startsWith(q)) shown.add(w);
            for (String w : kwAll) if (!shown.contains(w) && SearchIndex.norm(w).contains(q)) shown.add(w);
            for (String w : shown) kwChips.addView(kwChip(w));
            boolean exact = false;
            for (String w : kwAll) if (SearchIndex.norm(w).equals(q)) exact = true;
            if (!exact) {
                TextView add = kwPill("+ Ajouter « " + KeywordRename.clean(kwFilter.getText().toString()) + " »", false);
                GradientDrawable g = Ui.rect(this, 0x00000000, 18);
                g.setStroke(dp(1), 0xFF8A8F99);
                add.setBackground(g);
                add.setOnClickListener(v -> { addTypedWord(); kwFilter.setText(""); });
                kwChips.addView(add);
            }
        }
        if (kwAll.isEmpty() && q.isEmpty()) {
            TextView e = new TextView(this);
            e.setText("Aucun mot-clé : tape un mot dans la barre puis Entrée.");
            e.setTextColor(0xFFCFD3DA);
            e.setTextSize(14);
            kwChips.addView(e);
        } else if (q.isEmpty()) {
            TextView add = kwPill("+", false);
            add.setOnClickListener(v -> editKeyword(-1));
            kwChips.addView(add);
        }
    }

    private View kwSep() {
        View v = new View(this);
        v.setMinimumHeight(dp(1)); // FlowLayout lui donne toute la largeur : sépare récents / autres
        v.setBackgroundColor(0xFF3A3E46);
        return v;
    }

    private TextView kwPill(String text, boolean on) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(16);
        b.setSingleLine(true);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        if (on) {
            b.setTextColor(0xFF0F1115);
            b.setTypeface(null, android.graphics.Typeface.BOLD);
            b.setBackground(Ui.rect(this, Ui.ACCENT, 18));
        } else {
            b.setTextColor(Color.WHITE);
            b.setBackground(Ui.rect(this, 0xFF2C313B, 18));
        }
        return b;
    }

    private TextView kwChip(final String w) {
        int pos = kwChosen.indexOf(w);
        TextView b = kwPill(pos >= 0 ? "✓ " + w : w, pos >= 0);
        b.setOnClickListener(v -> {
            if (!kwChosen.remove(w)) kwChosen.add(w);
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            if (kwFilter.getText().length() > 0) kwFilter.setText(""); else refreshKw();
        });
        b.setOnLongClickListener(v -> { editKeyword(kwAll.indexOf(w)); return true; });
        return b;
    }

    /** Nom que le fichier aura avec les mots choisis (aperçu en direct). */
    private String kwNewName() {
        List<String[]> plan = KeywordRename.plan(java.util.Collections.singletonList(kwItem()), kwChosen, kwAll);
        return new File(plan.isEmpty() ? kwPath : plan.get(0)[1]).getName();
    }

    private MediaItem kwItem() {
        for (MediaItem m : MediaRepo.get().all) if (m.path.equals(kwPath)) return m;
        File f = new File(kwPath);
        return new MediaItem(-1, kwPath, f.lastModified(), FileUtil.isVideo(f), 0);
    }

    /** Créer (slot = -1) ou modifier / supprimer un mot-clé. */
    private void editKeyword(final int slot) {
        if (slot < 0 && kwAll.size() >= KeywordRename.MAX_WORDS) {
            Toast.makeText(this, KeywordRename.MAX_WORDS + " mots-clés au maximum", Toast.LENGTH_SHORT).show();
            return;
        }
        final String old = slot >= 0 ? kwAll.get(slot) : null;
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setSingleLine(true);
        et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (old != null) { et.setText(old); et.setSelection(old.length()); }
        LinearLayout pad = new LinearLayout(this);
        pad.setPadding(dp(20), dp(8), dp(20), 0);
        pad.addView(et, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(old == null ? "Nouveau mot-clé" : "Modifier le mot-clé")
                .setView(pad)
                .setPositiveButton("OK", (d, w) -> {
                    String x = KeywordRename.clean(et.getText().toString());
                    if (x.isEmpty()) return;
                    if (old == null) {
                        if (!kwAll.contains(x)) kwAll.add(x);
                    } else if (!x.equals(old)) {
                        if (kwAll.contains(x)) kwAll.remove(slot); else kwAll.set(slot, x);
                        int at = kwChosen.indexOf(old);
                        if (at >= 0) kwChosen.set(at, x);
                    }
                    KeywordRename.saveWords(this, kwAll);
                    if (old == null && !kwChosen.contains(x)) kwChosen.add(x);
                    refreshKw();
                })
                .setNegativeButton("Annuler", null);
        if (old != null) b.setNeutralButton("Supprimer", (d, w) -> {
            kwAll.remove(old);
            kwChosen.remove(old);
            KeywordRename.saveWords(this, kwAll);
            refreshKw();
        });
        b.show();
    }

    /** Ferme le panneau ; apply = renommer le fichier avec les mots choisis. */
    private void closeKeywordPanel(boolean apply) {
        if (kwPanel == null) return;
        hideKwKeyboard();
        root.removeView(kwPanel);
        kwPanel = null;
        kwChips = null;
        kwCard = null;
        if (apply) {
            KeywordRename.touchRecent(this, kwChosen);
            List<String[]> plan = KeywordRename.plan(java.util.Collections.singletonList(kwItem()), kwChosen, kwAll);
            if (!plan.isEmpty()) {
                File src = new File(plan.get(0)[0]), dst = new File(plan.get(0)[1]);
                if (!dst.exists() && src.renameTo(dst)) {
                    String np = dst.getAbsolutePath();
                    MediaRepo repo = MediaRepo.get();
                    for (MediaItem m : repo.all) if (m.path.equals(kwPath)) { repo.moved(m, np); break; }
                    Favorites.rename(kwPath, np);
                    List<String> o = new ArrayList<>(), n = new ArrayList<>();
                    o.add(kwPath);
                    n.add(np);
                    ScreenSort.renameInCache(this, o, n);
                    List<String> touched = new ArrayList<>(o);
                    touched.add(np);
                    MediaRepo.scan(this, touched);
                    repo.dirty = true;
                    int at = paths.indexOf(kwPath);
                    if (at >= 0) paths.set(at, np);
                    if (at == index) title.setText(dst.getName());
                    Toast.makeText(this, "Renommé : " + dst.getName(), Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Impossible de renommer", Toast.LENGTH_SHORT).show();
                }
            }
        }
        if (kwWasPlaying) videoView.start();
        if (!isVideo) scheduleSlide();
        updatePlayButton();
    }

    @Override
    public void onBackPressed() {
        if (kwPanel != null) {
            if (kwFilter != null && kwFilter.hasFocus()) { hideKwKeyboard(); return; }
            closeKeywordPanel(false);
            return;
        }
        super.onBackPressed();
    }

    /** Ouvre la galerie sur le dossier du média affiché (fonctionne aussi en mode hasard), positionnée sur ce média. */
    private void openFolderOfCurrent() {
        if (paths == null || index < 0 || index >= paths.size()) return;
        commitPending();
        String p = paths.get(index);
        File dir = new File(p).getParentFile();
        if (dir == null) return;
        sLastPath = p;
        Intent it = new Intent(this, MainActivity.class);
        it.putExtra("open_folder", dir.getAbsolutePath());
        it.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(it);
        finish();
    }

    private String tagLabel() { return android.text.TextUtils.join(" ", tagWords); }

    /** Bouton « 🏷 Mettre dans « mot » » : grisé (✓) si le nom contient déjà le mot. */
    private void updateTagBtn() {
        if (tagBtn == null || paths == null || index < 0 || index >= paths.size()) return;
        boolean has = TagMatch.matches(paths.get(index), tagWords.toArray(new String[0]));
        tagBtn.setText(has ? "✓ Déjà dans « " + tagLabel() + " »" : "🏷 Mettre dans « " + tagLabel() + " »");
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(20));
        g.setColor(has ? 0x33FFFFFF : Ui.ACCENT);
        tagBtn.setBackground(g);
        tagBtn.setAlpha(has ? 0.75f : 1f);
        tagBtn.setEnabled(!has);
    }

    /** Ajoute le(s) mot(s) de la recherche au nom du média affiché (exemple permanent pour ce mot). */
    private void tagCurrent() {
        if (paths == null || index < 0 || index >= paths.size()) return;
        commitPending();
        final String old = paths.get(index);
        MediaItem m = currentItem();
        if (m == null) { Toast.makeText(this, "Média introuvable", Toast.LENGTH_SHORT).show(); return; }
        List<String> known = KeywordRename.words(this);
        boolean changed = false;
        for (String w : tagWords) {
            boolean has = false;
            for (String k : known) if (k.equalsIgnoreCase(w)) { has = true; break; }
            if (!has && known.size() < KeywordRename.MAX_WORDS) { known.add(w); changed = true; }
        }
        if (changed) KeywordRename.saveWords(this, known);
        if (tagQuery != null) ClipFeedback.unmark(this, tagQuery, Collections.singletonList(old));
        List<String[]> plan = KeywordRename.planAppend(Collections.singletonList(m), tagWords, known);
        if (plan.isEmpty()) { updateTagBtn(); return; }
        File src = new File(plan.get(0)[0]), dst = new File(plan.get(0)[1]);
        if (dst.exists() || !src.renameTo(dst)) {
            Toast.makeText(this, "Impossible de renommer", Toast.LENGTH_SHORT).show();
            return;
        }
        String np = dst.getAbsolutePath();
        MediaRepo repo = MediaRepo.get();
        repo.moved(m, np);
        Favorites.rename(old, np);
        SearchIndex.moved(this, old, np);
        List<String> o = new ArrayList<>(), n = new ArrayList<>();
        o.add(old);
        n.add(np);
        ScreenSort.renameInCache(this, o, n);
        List<String> touched = new ArrayList<>(o);
        touched.add(np);
        MediaRepo.scan(this, touched);
        repo.dirty = true;
        paths.set(index, np);
        sLastPath = np;
        sTaggedFromViewer = true;
        title.setText(dst.getName());
        updateTagBtn();
        if (root != null) root.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        Toast.makeText(this, "🏷 Ajouté à « " + tagLabel() + " »", Toast.LENGTH_SHORT).show();
    }

    private MediaItem currentItem() {
        String p = paths.get(index);
        for (MediaItem m : MediaRepo.get().all) if (m.path.equals(p)) return m;
        return null;
    }

    /** Ouvre l'écran de rognage (photo) ou de coupe (vidéo) pour l'élément affiché. */
    private void editCurrent() {
        if (paths == null || index < 0 || index >= paths.size()) return;
        commitPending();
        Intent i = new Intent(this, isVideo ? TrimActivity.class : CropActivity.class);
        i.putExtra("path", paths.get(index));
        startActivityForResult(i, REQ_EDIT);
    }

    /** Pellicule de la vidéo (seconde par seconde ou toutes les images), ouverte à l'instant affiché. */
    private void openFrames() {
        Intent i = new Intent(this, FramesActivity.class);
        i.putExtra(FramesActivity.EXTRA_PATH, paths.get(index));
        i.putExtra(FramesActivity.EXTRA_POS, videoView.getCurrentPosition());
        startActivity(i);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_EDIT || res != RESULT_OK || data == null) return;
        final String np = data.getStringExtra("new_path");
        final String old = data.getStringExtra("path");
        final boolean replaced = data.getBooleanExtra("replaced", false);
        if (np == null || paths == null) return;
        int at = old == null ? index : paths.indexOf(old);
        if (at < 0) at = index;
        shuffleBag.clear();
        if (replaced) {
            paths.set(at, np);
            if (at == index) show(index);
        } else {
            paths.add(at + 1, np);
            if (at == index) goTo(at + 1);
        }
    }

    private void showMenu(View anchor) {
        h.removeCallbacks(autoHide);
        // la vidéo / le passage automatique des photos s'arrêtent le temps de faire ce qu'on veut ; on relance avec ▶
        final boolean wasVideoPlaying = isVideo && videoView.isPlaying();
        final boolean wasSlide = !isVideo && photoDelay > 0 && !slidePaused;
        final boolean[] chosen = {false};
        if (wasVideoPlaying) videoView.pause();
        if (wasSlide) {
            slidePaused = true;
            h.removeCallbacks(slideNext);
        }
        updatePlayButton();
        final Runnable resume = () -> {
            if (wasVideoPlaying) videoView.start();
            if (wasSlide) {
                slidePaused = false;
                scheduleSlide();
            }
            updatePlayButton();
        };
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 40, 0, "📁 Voir le dossier");
        pm.getMenu().add(0, 4, 0, "Partager");
        pm.getMenu().add(0, 1, 0, "Déplacer vers…");
        pm.getMenu().add(0, 3, 0, "Propriétés");
        if (isVideo) pm.getMenu().add(0, 12, 0, "Image par image…");
        if (isVideo) pm.getMenu().add(0, 8, 0, "Couper la vidéo…");
        else if (!"gif".equals(FileUtil.ext(new File(paths.get(index))))) pm.getMenu().add(0, 7, 0, "Rogner la photo…");
        if (!isVideo) pm.getMenu().add(0, 9, 0, "Définir comme fond d'écran…");
        pm.getMenu().add(0, 10, 0, "Images qui ressemblent");
        pm.getMenu().add(0, 11, 0, "Chercher une zone (cadrer)…");
        if (isVideo || photoDelay > 0) pm.getMenu().add(0, 6, 0, isVideo ? "Relancer la vidéo" : "Relancer le compte à rebours");
        pm.getMenu().add(0, 5, 0, "Boutons et gestes");
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 40) { openFolderOfCurrent(); return true; }
            chosen[0] = true;
            if (it.getItemId() == 6) { resume.run(); restart(); }
            else if (it.getItemId() == 7 || it.getItemId() == 8) editCurrent();
            else if (it.getItemId() == 12) openFrames();
            else if (it.getItemId() == 9) { resume.run(); chooseWallpaper(); }
            else if (it.getItemId() == 10 || it.getItemId() == 11) {
                Intent si = new Intent(this, SearchActivity.class);
                si.putExtra("similar_path", paths.get(index));
                if (it.getItemId() == 11) si.putExtra("region", true);   // on cadre la partie à chercher
                startActivity(si);
            }
            else if (it.getItemId() == 5) Guide.show(this);
            else if (it.getItemId() == 4) Share.send(this, Collections.singletonList(paths.get(index)));
            else if (it.getItemId() == 1) moveCurrent();
            else showInfo();
            return true;
        });
        pm.setOnDismissListener(m -> {
            if (!chosen[0]) resume.run();
            scheduleAutoHide();
        });
        pm.show();
    }

    /** Fond d'écran : accueil, verrouillage, les deux, ou recadrer avec l'outil du téléphone. */
    private void chooseWallpaper() {
        if (paths == null || index < 0 || index >= paths.size()) return;
        final String path = paths.get(index);
        final MediaItem m = currentItem();
        final android.net.Uri uri = m != null ? m.uri() : null;
        java.util.List<String> labels = new java.util.ArrayList<>();
        labels.add("Écran d'accueil");
        labels.add("Écran de verrouillage");
        labels.add("Les deux");
        if (uri != null) labels.add("Recadrer avec l'outil du téléphone…");
        new AlertDialog.Builder(this)
                .setTitle("Définir comme fond d'écran")
                .setItems(labels.toArray(new String[0]), (d, w) -> {
                    if (w == 3) {
                        try {
                            Intent i = new Intent(Intent.ACTION_ATTACH_DATA);
                            i.setDataAndType(uri, "image/*");
                            i.putExtra("mimeType", "image/*");
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(Intent.createChooser(i, "Définir comme"));
                        } catch (Throwable t) {
                            Toast.makeText(this, "Aucune appli pour recadrer", Toast.LENGTH_SHORT).show();
                        }
                        return;
                    }
                    int flags = w == 0 ? android.app.WallpaperManager.FLAG_SYSTEM
                            : w == 1 ? android.app.WallpaperManager.FLAG_LOCK
                            : android.app.WallpaperManager.FLAG_SYSTEM | android.app.WallpaperManager.FLAG_LOCK;
                    setWallpaper(path, flags);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void setWallpaper(final String path, final int flags) {
        Toast.makeText(this, "Application du fond d'écran…", Toast.LENGTH_SHORT).show();
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            boolean ok = false;
            try {
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                int side = Math.max(dm.widthPixels, dm.heightPixels);
                android.graphics.Bitmap bmp = FileUtil.decodeSampled(new File(path), side, side);
                if (bmp != null) {
                    int rot = 0;
                    try {
                        android.media.ExifInterface ex = new android.media.ExifInterface(path);
                        int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL);
                        rot = o == android.media.ExifInterface.ORIENTATION_ROTATE_90 ? 90
                                : o == android.media.ExifInterface.ORIENTATION_ROTATE_180 ? 180
                                : o == android.media.ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
                    } catch (Throwable ignored) { }
                    if (rot != 0) {
                        android.graphics.Matrix mx = new android.graphics.Matrix();
                        mx.postRotate(rot);
                        android.graphics.Bitmap r = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), mx, true);
                        if (r != bmp) bmp.recycle();
                        bmp = r;
                    }
                    android.app.WallpaperManager.getInstance(app).setBitmap(bmp, null, true, flags);
                    ok = true;
                }
            } catch (Throwable t) {
                CrashLog.note("Fond d'écran : " + t);
            }
            final boolean fok = ok;
            h.post(() -> Toast.makeText(app, fok ? "Fond d'écran défini" : "Impossible de définir le fond d'écran", Toast.LENGTH_SHORT).show());
        }, "fond-ecran").start();
    }

    private void showInfo() {
        File f = new File(paths.get(index));
        String size = f.length() >= 1048576
                ? String.format(java.util.Locale.ROOT, "%.1f Mo", f.length() / 1048576.0)
                : (f.length() / 1024) + " Ko";
        String date = new java.text.SimpleDateFormat("d MMMM yyyy HH:mm", java.util.Locale.FRANCE)
                .format(new java.util.Date(f.lastModified()));
        new AlertDialog.Builder(this)
                .setTitle("Propriétés")
                .setMessage("Nom : " + f.getName() + "\n\nDossier :\n" + f.getParent()
                        + "\n\nTaille : " + size + "\nModifié : " + date)
                .setPositiveButton("OK", null)
                .show();
    }

    /** 🗑 : retire tout de suite le média de la liste ; le fichier n'est effacé qu'après 6 s (ANNULER possible). */
    private void deleteOneClick() {
        commitPending(); // une éventuelle suppression précédente devient définitive
        if (paths.isEmpty()) return;
        final String path = paths.get(index);
        final boolean video = isVideo;
        if (video) videoView.stopPlayback();
        pendingPath = path;
        pendingIndex = index;
        paths.remove(index);
        shuffleBag.clear();
        if (paths.isEmpty()) {
            commitPending();
            Toast.makeText(this, "Mis à la corbeille", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        show(Math.min(index, paths.size() - 1));
        snackText.setText(video ? "Vidéo mise à la corbeille" : "Photo mise à la corbeille");
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) snack.getLayoutParams();
        lp.bottomMargin = (isVideo ? dp(124) : dp(84));
        snack.setLayoutParams(lp);
        snack.setVisibility(View.VISIBLE);
        h.removeCallbacks(commitRunnable);
        h.postDelayed(commitRunnable, 6000);
    }

    private void undoDelete() {
        if (pendingPath == null) return;
        h.removeCallbacks(commitRunnable);
        int at = Math.max(0, Math.min(pendingIndex, paths.size()));
        paths.add(at, pendingPath);
        pendingPath = null;
        pendingIndex = -1;
        snack.setVisibility(View.GONE);
        shuffleBag.clear();
        show(at);
    }

    /** Efface réellement le fichier en attente (délai écoulé, nouvelle suppression, fermeture du lecteur). */
    private void commitPending() {
        h.removeCallbacks(commitRunnable);
        if (snack != null) snack.setVisibility(View.GONE);
        final String path = pendingPath;
        pendingPath = null;
        pendingIndex = -1;
        if (path == null) return;
        File f = new File(path);
        if (!Trash.moveToTrash(f) && f.exists()) {
            Toast.makeText(this, "Impossible de supprimer " + f.getName(), Toast.LENGTH_SHORT).show();
            return;
        }
        MediaRepo repo = MediaRepo.get();
        MediaItem m = null;
        for (MediaItem x : repo.all) if (x.path.equals(path)) { m = x; break; }
        if (m != null) {
            MediaRepo.deleteFromMediaStore(this, m);
            repo.removed(this, Collections.singletonList(m));
        }
        MediaRepo.scan(this, Collections.singletonList(path));
        repo.dirty = true;
    }

    private void moveCurrent() {
        final String path = paths.get(index);
        final File src = new File(path);
        FolderPicker.show(this, src.getParentFile(), dest -> {
            File parent = src.getParentFile();
            if (parent != null && parent.equals(dest)) {
                Toast.makeText(this, "Déjà dans ce dossier", Toast.LENGTH_SHORT).show();
                return;
            }
            final File dst = FileUtil.uniqueFile(dest, src.getName());
            final int at = index;
            new Thread(() -> {
                final boolean ok = src.renameTo(dst) || FileUtil.copyThenDelete(src, dst);
                h.post(() -> {
                    if (!ok) {
                        Toast.makeText(this, "Impossible de déplacer", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    MediaRepo repo = MediaRepo.get();
                    for (MediaItem x : repo.all) {
                        if (x.path.equals(path)) { repo.moved(x, dst.getAbsolutePath()); break; }
                    }
                    repo.rebuildAlbums(this);
                    java.util.List<String> touched = new ArrayList<>();
                    touched.add(path);
                    touched.add(dst.getAbsolutePath());
                    MediaRepo.scan(this, touched);
                    repo.dirty = true;
                    if (at < paths.size()) paths.set(at, dst.getAbsolutePath());
                    if (at == index) {
                        title.setText(dst.getName());
                        updateFolderLabel(dst);
                    }
                    Toast.makeText(this, "Déplacé vers " + dest.getName(), Toast.LENGTH_SHORT).show();
                });
            }).start();
        });
    }

    // ------------------------------------------------------------------ gestes

    private boolean inside(View v, MotionEvent e) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        Rect r = new Rect();
        return v.getGlobalVisibleRect(r) && r.contains((int) e.getRawX(), (int) e.getRawY());
    }

    private boolean onControls(MotionEvent e) {
        return inside(topBar, e) || inside(bottom, e) || inside(snack, e);
    }

    private void setupGestures() {
        scaler = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                if (isVideo) return false;
                zoom = Math.max(1f, Math.min(5f, zoom * d.getScaleFactor()));
                applyZoom();
                return true;
            }
        });
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (onControls(e)) return false;
                setControlsVisible(!controlsVisible);
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                // appui long sur l'image : panneau des mots-clés pour renommer ce fichier
                if (onControls(e) || kwPanel != null) return;
                if (zoom > 1.01f || (scaler != null && scaler.isInProgress()) || System.currentTimeMillis() - lastScaleTime < 400) return;
                openKeywordPanel();
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (onControls(e)) return false;
                if (zoom > 1.01f) { resetZoom(); return true; } // photo zoomée : double-tap = taille normale
                // chaque moitié de l'écran a son action (Réglages → Lecture → Double-tap)
                int w = getResources().getDisplayMetrics().widthPixels;
                doTapAction(e.getRawX() < w / 2f ? tapLeft : tapRight);
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || onControls(e1)) return false;
                if (zoom > 1.01f || System.currentTimeMillis() - lastScaleTime < 400) return false; // pincement / photo zoomée
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > dp(80)) {
                    if (dx < 0) next(); else prev();
                    return true;
                }
                if (dy > dp(150) && Math.abs(dy) > Math.abs(dx)) { // glisser vers le bas = fermer
                    finish();
                    return true;
                }
                return false;
            }
        });
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (kwPanel != null) return super.dispatchTouchEvent(ev); // panneau des mots-clés : pas de glisser / zoom / double-tap
        if (!isVideo && scaler != null) {
            scaler.onTouchEvent(ev);
            if (scaler.isInProgress()) lastScaleTime = System.currentTimeMillis();
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_UP) {
                int k = act == MotionEvent.ACTION_POINTER_UP && ev.getActionIndex() == 0 ? 1 : 0;
                lastX = ev.getX(k);
                lastY = ev.getY(k);
            } else if (act == MotionEvent.ACTION_MOVE && zoom > 1.01f && ev.getPointerCount() == 1 && !scaler.isInProgress()) {
                panX += ev.getX() - lastX;
                panY += ev.getY() - lastY;
                lastX = ev.getX();
                lastY = ev.getY();
                applyZoom();
            }
        }
        if (gestures != null) gestures.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    // ------------------------------------------------------------------ affichage d'un élément

    private void applyZoom() {
        float maxX = imageView.getWidth() * (zoom - 1f) / 2f;
        float maxY = imageView.getHeight() * (zoom - 1f) / 2f;
        panX = Math.max(-maxX, Math.min(maxX, panX));
        panY = Math.max(-maxY, Math.min(maxY, panY));
        imageView.setScaleX(zoom);
        imageView.setScaleY(zoom);
        imageView.setTranslationX(zoom > 1.01f ? panX : 0f);
        imageView.setTranslationY(zoom > 1.01f ? panY : 0f);
    }

    private void resetZoom() {
        zoom = 1f;
        panX = 0f;
        panY = 0f;
        if (imageView != null) applyZoom();
    }

    private void show(int i) {
        index = i;
        resetZoom();
        if (root != null) root.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        final String p = paths.get(i);
        final File f = new File(p);
        title.setText(f.getName());
        updateFolderLabel(f);
        counter.setText((i + 1) + " / " + paths.size());
        updateFavIcon();
        updateTagBtn();
        final int token = ++loadToken;
        h.removeCallbacks(slideNext);
        slidePaused = false;
        isVideo = FileUtil.isVideo(f);
        updateButtonsForType();

        if (isVideo) {
            imageView.setImageDrawable(null);
            imageView.setVisibility(View.GONE);
            videoView.setVisibility(View.VISIBLE);
            seek.setProgress(0);
            timeCur.setText("0:00");
            timeTotal.setText("0:00");
            videoView.setVideoPath(p);
        } else {
            videoView.stopPlayback();
            videoView.setVisibility(View.GONE);
            imageView.setVisibility(View.VISIBLE);
            imageView.setImageDrawable(null);
            DisplayMetrics dm = getResources().getDisplayMetrics();
            final int req = Math.max(dm.widthPixels, dm.heightPixels) * 2; // résolution doublée pour pouvoir zoomer
            loader.execute(() -> {
                Bitmap bm = null;
                try {
                    bm = FileUtil.decodeSampled(f, req, req);
                } catch (OutOfMemoryError oom) {
                    try { bm = FileUtil.decodeSampled(f, req / 2, req / 2); } catch (Throwable ignored) { }
                } catch (Throwable ignored) { }
                final Bitmap res = bm;
                h.post(() -> {
                    if (token != loadToken) return;
                    if (res != null) {
                        imageView.setImageBitmap(res);
                        imageView.setAlpha(0f);
                        imageView.animate().alpha(1f).setDuration(180).start();
                    }
                    else Toast.makeText(this, "Impossible d'afficher cette image", Toast.LENGTH_SHORT).show();
                });
            });
            scheduleSlide();
        }
        updatePlayButton();
        setControlsVisible(true);
    }

    private void scheduleSlide() {
        h.removeCallbacks(slideNext);
        if (!isVideo && photoDelay > 0 && !slidePaused) h.postDelayed(slideNext, photoDelay * 1000L);
    }

    // ------------------------------------------------------------------ navigation

    private void goTo(int i) {
        if (i < 0 || i >= paths.size() || i == index) return;
        history.push(paths.get(index));
        if (history.size() > 500) history.removeLast();
        show(i);
    }

    /** Bouton ⏭ / glissement gauche. */
    private void next() {
        if (randomMode) { randomJump(); return; }
        if (index + 1 < paths.size()) goTo(index + 1);
        else Toast.makeText(this, "Dernier élément", Toast.LENGTH_SHORT).show();
    }

    /** Bouton ⏮ / glissement droite : aléatoire = revenir à l'élément vu avant ; sinon élément précédent. */
    private void prev() {
        if (randomMode) { goBackInHistory(); return; }
        if (index > 0) goTo(index - 1);
        else Toast.makeText(this, "Premier élément", Toast.LENGTH_SHORT).show();
    }

    /** Passage automatique (fin de vidéo, délai d'une image) : revient au début à la fin de la liste. */
    private void autoAdvance() {
        if (paths.size() < 2) {
            if (isVideo) setControlsVisible(true);
            return;
        }
        if (randomMode) randomJump();
        else goTo((index + 1) % paths.size());
    }

    private boolean randomAllows(String path) {
        if (randomKind == 2) return true;
        boolean video = FileUtil.isVideo(new File(path));
        return randomKind == 0 ? video : !video;
    }

    /** Appui long sur 🔀 : l'aléatoire ouvre seulement des vidéos, seulement des photos, ou les deux. */
    private void chooseRandomKind() {
        h.removeCallbacks(autoHide);
        final String[] labels = {"Vidéos seulement", "Photos seulement", "Photos et vidéos (les deux)"};
        new AlertDialog.Builder(this)
                .setTitle("L'aléatoire ouvre…")
                .setSingleChoiceItems(labels, randomKind, (d, w) -> {
                    randomKind = w;
                    shuffleBag.clear();
                    getSharedPreferences("galerie", MODE_PRIVATE).edit()
                            .putInt("random_kind", w).putBoolean("random_on", true).apply();
                    if (!randomMode) {
                        randomMode = true;
                        styleRandomBtn();
                    }
                    Toast.makeText(this, "Aléatoire : " + labels[w].toLowerCase(java.util.Locale.FRANCE), Toast.LENGTH_SHORT).show();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .setOnDismissListener(dd -> scheduleAutoHide())
                .show();
    }

    /** Aléatoire « sans répétition » : chaque élément passe une fois avant de recommencer. */
    private void randomJump() {
        if (paths.size() < 2) return;
        if (shuffleBag.isEmpty()) {
            for (int i = 0; i < paths.size(); i++) if (i != index && randomAllows(paths.get(i))) shuffleBag.add(i);
            if (shuffleBag.isEmpty()) {
                Toast.makeText(this, randomKind == 0 ? "Aucune autre vidéo dans cette liste" : "Aucune autre photo dans cette liste",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            Collections.shuffle(shuffleBag);
        }
        int r = shuffleBag.remove(shuffleBag.size() - 1);
        if (r == index && !shuffleBag.isEmpty()) r = shuffleBag.remove(shuffleBag.size() - 1);
        goTo(r);
    }

    private void goBackInHistory() {
        while (!history.isEmpty()) {
            int i = paths.indexOf(history.pop());
            if (i >= 0) { show(i); return; }
        }
        Toast.makeText(this, "Aucun élément précédent dans l'historique", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ lecture

    /** Vidéo : lecture/pause. Image : pause/reprise du compte à rebours (si un délai est réglé). */
    private void togglePlay() {
        if (isVideo) {
            if (videoView.isPlaying()) videoView.pause(); else videoView.start();
        } else {
            slidePaused = !slidePaused;
            if (slidePaused) h.removeCallbacks(slideNext); else scheduleSlide();
        }
        updatePlayButton();
    }

    /** Vidéo : repart du début. Image : relance le compte à rebours. */
    private void restart() {
        if (isVideo) {
            videoView.seekTo(0);
            videoView.start();
        } else {
            slidePaused = false;
            scheduleSlide();
        }
        updatePlayButton();
    }

    private void skip(int ms) {
        if (!isVideo) return;
        int dur = videoView.getDuration();
        int pos = videoView.getCurrentPosition() + ms;
        if (pos < 0) pos = 0;
        if (dur > 0 && pos > dur - 500) pos = Math.max(0, dur - 500);
        videoView.seekTo(pos);
        Toast.makeText(this, ms > 0 ? "+10 s" : "-10 s", Toast.LENGTH_SHORT).show();
    }

    private void updatePlayButton() {
        h.postDelayed(() -> {
            boolean playing = isVideo ? videoView.isPlaying() : !slidePaused;
            playBtn.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        }, 100);
    }
}
