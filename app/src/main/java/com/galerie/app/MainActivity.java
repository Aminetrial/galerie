package com.galerie.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Écran principal : 4 onglets (Albums · Vidéos · Photos · Réglages), grille de médias
 * ou liste de dossiers, recherche, sélection multiple (supprimer / déplacer / renommer).
 */
public class MainActivity extends Activity {

    private static final int TAB_ALBUMS = 0, TAB_VIDEOS = 1, TAB_PHOTOS = 2, TAB_SETTINGS = 3;
    private static final String[] TAB_NAMES = {"Albums", "Vidéos", "Photos", "Réglages"};
    private static final int T_HEADER = 0, T_MEDIA = 1, T_ALBUM = 2;
    private static final int SPAN = 60; // divisible par 2, 3, 4, 5, 6
    private static final int F_ALL = 0, F_PHOTOS = 1, F_VIDEOS = 2;
    private static final int SORT_DATE = 0, SORT_MODIFIED = 1, SORT_SIZE = 2, SORT_NAME = 3;
    private static final int BAR_NORMAL = 0, BAR_SEARCH = 1, BAR_SELECT = 2;

    private static class Row {
        final int type;
        String text;          // en-tête, ou 2e ligne d'un dossier
        MediaItem media;
        MediaRepo.Album album;
        MediaItem cover;
        long date, modified, size;
        boolean selectable;   // en-tête d'une date : « Sélectionner » toute la date
        String group;         // non nul : tuile d'un groupe (album qui contient des dossiers)
        List<Row> groups;     // bande « Mes albums » : les groupes, défilant de gauche à droite

        Row(int type) { this.type = type; }
    }

    // ---- état et réglages
    private int tab = TAB_ALBUMS;
    private String openAlbum = null;
    private String openGroup = null;   // groupe ouvert (album de dossiers)
    /** Position de la liste des dossiers avant d'en ouvrir un (retour au même endroit). */
    private android.os.Parcelable listStateBeforeAlbum;
    /** Position de la liste avant d'ouvrir la recherche (retour au même endroit en la fermant). */
    private android.os.Parcelable listStateBeforeSearch;
    private String query = "";
    private int filter = F_ALL;
    private int cols = 4;
    /** Affichage : dossiers en grille (3/4/5 colonnes) ou en liste ; médias en grille ou en liste détaillée. */
    private boolean albumGrid = false;
    private int albumCols = 3;
    private boolean mediaList = false;
    private static final int T_ALBUM_GRID = 3, T_MEDIA_LIST = 4, T_GROUPS = 7;   // T_GROUPS : bande « Mes albums »
    // glisser le doigt pour sélectionner / désélectionner
    private boolean dragSel = false, dragAdd = true;
    private int dragAnchor = -1, dragLast = -1;
    private float dragX, dragY;
    private final Set<MediaItem> dragBase = new LinkedHashSet<>();
    private boolean includeVideos = false;
    private boolean photosFolders = false;
    private boolean videosFolders = true;
    private boolean thumbsOriginal = true;
    private int tapLeft = Taps.NEXT;   // action du double-tap à gauche (voir Taps)
    private int tapRight = Taps.FAV;   // action du double-tap à droite (voir Taps)
    private int photoDelay = 0;    // secondes (0 = désactivé)
    private boolean randomOn = false;
    private int randomKind = 2; // 0 = vidéos seulement, 1 = photos seulement, 2 = les deux
    private int sortMode = SORT_DATE;
    private boolean sortRev = false;
    private boolean selecting = false;
    private boolean loading = false;
    private List<MediaItem> sortedAll = new ArrayList<>(); // toute la bibliothèque, déjà triée (calculée en arrière-plan)
    private String sortedKey = "";
    private String sortingKey = "";

    private MediaRepo repo;
    private ThumbLoader thumbs;
    private final List<Row> rows = new ArrayList<>();
    private final List<MediaItem> visibleMedia = new ArrayList<>();
    private final Set<MediaItem> selected = new LinkedHashSet<>();
    /** Sélection de dossiers (appui long sur un dossier) : chemins. */
    private boolean selectingAlbums = false;
    private final Set<String> selectedAlbums = new LinkedHashSet<>();
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final SimpleDateFormat fmtDay = new SimpleDateFormat("EEEE d MMMM", Locale.FRANCE);
    private final SimpleDateFormat fmtDayYear = new SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE);

    // ---- vues
    private LinearLayout root;
    private FrameLayout topFrame;
    private LinearLayout normalBar, searchBar, selectBar;
    private ImageButton backBtn, searchBtn, shuffleBtn, moreBtn, favTopBtn;
    private TextView titleView, subtitleView, selCount, searchSelCount;
    private ImageButton selSearchBtn;
    /** Bouton « ↓N » (à gauche de la loupe) : descend de N dossiers / éléments ; maintenu = défile en continu. */
    private TextView jumpBtn;
    private int jumpStep = 25;
    private static final int[] JUMP_STEPS = {10, 25, 50, 100};
    private EditText searchEdit;
    private LinearLayout chipsRow;
    private final TextView[] chips = new TextView[3];
    private RecyclerView rv;
    private GridLayoutManager glm;
    private GridAdapter adapter;
    private TextView emptyView;
    private ScrollView settingsView;
    private ProgressBar progress;
    private LinearLayout permissionView;
    private final LinearLayout[] navItems = new LinearLayout[4];

    // réglages : titres de section, choix, interrupteurs, actions
    private static class Setting {
        String header;              // non nul = titre de section
        String title, desc;
        Supplier<String> value;     // valeur affichée à droite (choix)
        Supplier<Boolean> toggle;   // non nul = interrupteur
        Runnable action;
        TextView valueView;
        Switch sw;
        View view;          // ligne affichée (pour la recherche)
        Setting section;    // titre de section auquel appartient la ligne
        Supplier<String> descSup;   // description qui change (ex. nombre d'éléments dans la corbeille)
        TextView descView, headerCount;
        int count;          // dossier de réglages : nombre de lignes dedans
    }

    /** Dossiers de réglages ouverts (les autres sont repliés : moins de boutons à l'écran). */
    private final java.util.Set<String> openSections = new java.util.HashSet<>();
    private String settingsFilter = "";

    private TextView settingsNoResult;

    private final List<Setting> settings = new ArrayList<>();
    private String pendingQuery = "";
    private final Runnable applySearch = () -> {
        if (searchBar == null || searchBar.getVisibility() != View.VISIBLE) return; // recherche déjà fermée
        query = pendingQuery;
        rebuildRows();
        glm.scrollToPosition(0);
    };

    // ================================================================== cycle de vie

    @Override
    protected void onCreate(Bundle state) {
        CrashLog.start(this);
        super.onCreate(state);
        repo = MediaRepo.get();
        thumbs = new ThumbLoader(this);
        SharedPreferences p = prefs();
        cols = p.getInt("cols", 4);
        if (cols < 2 || cols > 6 || SPAN % cols != 0) cols = 4;
        includeVideos = p.getBoolean("inc_video", false);
        jumpStep = p.getInt("jump_step", 25);
        albumGrid = p.getBoolean("album_grid", false);
        albumCols = p.getInt("album_cols", 3);
        if (albumCols < 3 || albumCols > 5) albumCols = 3;
        mediaList = p.getBoolean("media_list", false);
        photosFolders = p.getBoolean("photos_folders", false);
        videosFolders = p.getBoolean("videos_folders", true);
        thumbsOriginal = p.getBoolean("thumbs_original", true);
        tapLeft = Taps.left(p);
        tapRight = Taps.right(p);
        photoDelay = p.getInt("photo_delay", 0);
        randomOn = p.getBoolean("random_on", false);
        randomKind = p.getInt("random_kind", 2);
        Favorites.init(this);
        sortMode = p.getInt("sort_mode", SORT_DATE);
        sortRev = p.getBoolean("sort_rev", false);
        if (state != null) {
            tab = state.getInt("tab", TAB_ALBUMS);
            openAlbum = state.getString("album");
            filter = state.getInt("filter", F_ALL);
        }
        CrashLog.note("onCreate : début interface");
        buildUi();
        buildSettings();
        CrashLog.note("onCreate : interface construite");
        openFolderFromIntent(getIntent());   // ouvert depuis la visionneuse (« Voir le dossier ») après fermeture de l'appli
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!hasPermission()) {
            permissionView.setVisibility(View.VISIBLE);
            return;
        }
        permissionView.setVisibility(View.GONE);
        bg.execute(Trash::purgeExpired);
        ScreenSortJob.schedule(this);
        if (!repo.staleThumbs.isEmpty()) {
            for (String sp : new ArrayList<>(repo.staleThumbs)) thumbs.forget(sp);
            repo.staleThumbs.clear();
        }
        randomOn = prefs().getBoolean("random_on", false);
        randomKind = prefs().getInt("random_kind", 2);
        refreshSettings();
        if (!repo.loaded) {
            if (!loading) reload();
        } else if (rows.isEmpty() || repo.dirty) {
            repo.dirty = false;
            rebuildRows();
        }
        updateChrome();
        scrollToLastViewed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
        out.putString("album", openAlbum);
        out.putInt("filter", filter);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        thumbs.shutdown();
        bg.shutdownNow();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (selectingAlbums && searchBar.getVisibility() == View.VISIBLE) { closeSearch(); return; }
        // aperçu d'un dossier pendant une sélection de dossiers : retour = liste, sélection gardée
        if (selectingAlbums && openAlbum != null) { closeAlbum(); return; }
        // sélection de photos / vidéos : retour = fermer le dossier en GARDANT la sélection (on peut en ouvrir un autre)
        if (selecting && openAlbum != null && searchBar.getVisibility() != View.VISIBLE) { closeAlbum(); return; }
        if (selecting) { endSelection(); return; }
        if (searchBar.getVisibility() == View.VISIBLE) { closeSearch(); return; }
        if (openAlbum != null) { closeAlbum(); return; }
        if (openGroup != null) { closeGroup(); return; }
        if (tab != TAB_ALBUMS) { setTab(TAB_ALBUMS); return; }
        super.onBackPressed();
    }

    private android.os.Parcelable listStateBeforeGroup;

    private void closeGroup() {
        openGroup = null;
        rebuildRows();
        final android.os.Parcelable st = listStateBeforeGroup;
        listStateBeforeGroup = null;
        if (st != null) rv.post(() -> glm.onRestoreInstanceState(st));
    }

    /** Ferme le dossier et revient exactement où on était dans la liste des dossiers. */
    private void closeAlbum() {
        openAlbum = null;
        filter = F_ALL;
        rebuildRows();
        final android.os.Parcelable st = listStateBeforeAlbum;
        listStateBeforeAlbum = null;
        if (st != null) rv.post(() -> glm.onRestoreInstanceState(st));
    }

    /** Au retour du lecteur : fait défiler la grille jusqu'au dernier média vu s'il n'est pas à l'écran. */
    private void scrollToLastViewed() {
        final String last = ViewerActivity.sLastPath;
        ViewerActivity.sLastPath = null;
        if (last == null || tab == TAB_SETTINGS) return;
        rv.post(() -> {
            int pos = -1;
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                if (r.media != null && last.equals(r.media.path)) { pos = i; break; }
            }
            if (pos < 0) return;
            int first = glm.findFirstCompletelyVisibleItemPosition();
            int lastVis = glm.findLastCompletelyVisibleItemPosition();
            if (pos >= first && pos <= lastVis) return;
            glm.scrollToPositionWithOffset(pos, rv.getHeight() / 3);
        });
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("galerie", MODE_PRIVATE);
    }

    private int dp(int v) { return Ui.dp(this, v); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void post(Runnable r) {
        if (!isFinishing() && !isDestroyed()) runOnUiThread(r);
    }

    // ================================================================== permission

    private boolean hasPermission() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPermission() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (hasPermission()) {
            permissionView.setVisibility(View.GONE);
            reload();
        }
    }

    private void reload() {
        if (loading) return;
        loading = true;
        progress.setVisibility(View.VISIBLE);
        bg.execute(() -> {
            List<MediaItem> list;
            try {
                list = MediaRepo.scan(this);
            } catch (Throwable t) {
                list = new ArrayList<>();
            }
            final List<MediaItem> res = list;
            post(() -> {
                CrashLog.note("scan terminé : " + res.size() + " éléments");
                repo.set(this, res);
                loading = false;
                progress.setVisibility(View.GONE);
                rebuildRows();
                CrashLog.note("rebuildRows terminé : " + rows.size() + " lignes");
            });
        });
    }

    // ================================================================== construction de l'interface

    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);

        // --- barre du haut (3 variantes superposées)
        topFrame = new FrameLayout(this);
        topFrame.setBackgroundColor(Ui.BAR);
        root.addView(topFrame, new LinearLayout.LayoutParams(-1, dp(56)));

        normalBar = new LinearLayout(this);
        normalBar.setOrientation(LinearLayout.HORIZONTAL);
        normalBar.setGravity(Gravity.CENTER_VERTICAL);
        backBtn = Ui.iconButton(this, R.drawable.ic_back, v -> onBackPressed());
        backBtn.setContentDescription("Retour");
        backBtn.setBackground(Ui.rect(this, 0x22FFFFFF, 24));
        normalBar.addView(backBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(8), 0, dp(8), 0);
        titleView = new TextView(this);
        titleView.setTextColor(Ui.TEXT);
        titleView.setTextSize(20);
        titleView.setTypeface(null, Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(titleView);
        subtitleView = new TextView(this);
        subtitleView.setTextColor(Ui.MUTED);
        subtitleView.setTextSize(12);
        subtitleView.setSingleLine(true);
        titleCol.addView(subtitleView);
        normalBar.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1));
        jumpBtn = new TextView(this);
        jumpBtn.setTextColor(Ui.TEXT);
        jumpBtn.setTextSize(14);
        jumpBtn.setTypeface(null, Typeface.BOLD);
        jumpBtn.setGravity(Gravity.CENTER);
        jumpBtn.setPadding(dp(8), 0, dp(8), 0);
        jumpBtn.setBackground(Ui.ripple(this));
        jumpBtn.setContentDescription("Descendre");
        jumpBtn.setOnTouchListener(jumpTouch);
        normalBar.addView(jumpBtn, new LinearLayout.LayoutParams(-2, dp(48)));
        searchBtn = Ui.iconButton(this, R.drawable.ic_search, v -> openSearch());
        searchBtn.setContentDescription("Rechercher");
        normalBar.addView(searchBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        // ♥ : dans un dossier → ses favoris ; dans un album → les favoris de l'album ; sinon tous. Appui long : choisir.
        favTopBtn = Ui.iconButton(this, R.drawable.ic_heart, v -> {
            if (openAlbum != null && repo.album(openAlbum) != null) openFavorites(repo.album(openAlbum).name, java.util.Collections.singletonList(openAlbum));
            else if (openGroup != null) openFavorites(openGroup, AlbumGroups.all(this).get(openGroup));
            else openFavorites(null, null);
        });
        favTopBtn.setOnLongClickListener(v -> { favMenu(v); return true; });
        favTopBtn.setContentDescription("Favoris");
        normalBar.addView(favTopBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        shuffleBtn = Ui.iconButton(this, R.drawable.ic_shuffle, v -> shuffleTap(v));
        shuffleBtn.setOnLongClickListener(v -> { shuffleMenu(v); return true; });
        shuffleBtn.setContentDescription("Lecture aléatoire");
        normalBar.addView(shuffleBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        moreBtn = Ui.iconButton(this, R.drawable.ic_more, v -> showMainMenu(v));
        moreBtn.setContentDescription("Plus d'options");
        normalBar.addView(moreBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        topFrame.addView(normalBar, new FrameLayout.LayoutParams(-1, -1));

        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackgroundColor(Ui.BAR);
        searchBar.addView(Ui.iconButton(this, R.drawable.ic_back, v -> closeSearch()),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        searchEdit = new EditText(this);
        searchEdit.setHint("Rechercher un dossier ou un fichier");
        searchEdit.setHintTextColor(Ui.MUTED);
        searchEdit.setTextColor(Ui.TEXT);
        searchEdit.setTextSize(16);
        searchEdit.setSingleLine(true);
        searchEdit.setBackground(null);
        searchEdit.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }

            @Override
            public void afterTextChanged(Editable e) {
                pendingQuery = e.toString();
                ui.removeCallbacks(applySearch);
                ui.postDelayed(applySearch, 250);
            }
        });
        searchBar.addView(searchEdit, new LinearLayout.LayoutParams(0, -2, 1));
        searchBar.addView(Ui.iconButton(this, R.drawable.ic_close, v -> searchEdit.setText("")),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        // en sélection de dossiers : nombre de dossiers cochés ; toucher = revenir à la sélection (fusionner…)
        searchSelCount = new TextView(this);
        searchSelCount.setTextColor(0xFF0F1115);
        searchSelCount.setTextSize(14);
        searchSelCount.setTypeface(null, Typeface.BOLD);
        searchSelCount.setGravity(Gravity.CENTER);
        searchSelCount.setPadding(dp(12), 0, dp(12), 0);
        searchSelCount.setBackground(Ui.rect(this, Ui.ACCENT, 16));
        searchSelCount.setOnClickListener(v -> closeSearch());
        LinearLayout.LayoutParams sscl = new LinearLayout.LayoutParams(-2, dp(34));
        sscl.setMargins(0, 0, dp(8), 0);
        searchBar.addView(searchSelCount, sscl);
        searchSelCount.setVisibility(View.GONE);
        topFrame.addView(searchBar, new FrameLayout.LayoutParams(-1, -1));

        selectBar = new LinearLayout(this);
        selectBar.setOrientation(LinearLayout.HORIZONTAL);
        selectBar.setGravity(Gravity.CENTER_VERTICAL);
        selectBar.setBackgroundColor(0xFF1F3354);
        selectBar.addView(Ui.iconButton(this, R.drawable.ic_close, v -> endSelection()),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        selCount = new TextView(this);
        selCount.setTextColor(Ui.TEXT);
        selCount.setTextSize(18);
        selCount.setTypeface(null, Typeface.BOLD);
        selCount.setPadding(dp(8), 0, 0, 0);
        selectBar.addView(selCount, new LinearLayout.LayoutParams(0, -2, 1));
        selSearchBtn = Ui.iconButton(this, R.drawable.ic_search, v -> openSearch());
        selSearchBtn.setContentDescription("Chercher un dossier à ajouter");
        selSearchBtn.setVisibility(View.GONE);
        selectBar.addView(selSearchBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        selectBar.addView(Ui.iconButton(this, R.drawable.ic_delete, v -> { if (selectingAlbums) deleteAlbums(); else deleteSelected(); }),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        selectBar.addView(Ui.iconButton(this, R.drawable.ic_move, v -> { if (selectingAlbums) moveAlbums(); else moveSelected(); }),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        selectBar.addView(Ui.iconButton(this, R.drawable.ic_more, v -> { if (selectingAlbums) albumSelectionMenu(v); else showSelectionMenu(v); }),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        topFrame.addView(selectBar, new FrameLayout.LayoutParams(-1, -1));
        showBar(BAR_NORMAL);

        // --- filtres Tout / Photos / Vidéos (dans un album de l'onglet Albums)
        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setPadding(dp(12), dp(8), dp(12), dp(8));
        String[] labels = {"Tout", "Photos", "Vidéos"};
        for (int i = 0; i < 3; i++) {
            final int f = i;
            TextView c = new TextView(this);
            c.setText(labels[i]);
            c.setTextSize(14);
            c.setPadding(dp(16), dp(7), dp(16), dp(7));
            c.setOnClickListener(v -> {
                filter = f;
                rebuildRows();
                glm.scrollToPosition(0);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(8);
            chipsRow.addView(c, lp);
            chips[i] = c;
        }
        chipsRow.setVisibility(View.GONE);
        root.addView(chipsRow, new LinearLayout.LayoutParams(-1, -2));

        // --- contenu
        FrameLayout content = new FrameLayout(this);
        rv = new RecyclerView(this);
        glm = new GridLayoutManager(this, SPAN);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                if (position < 0 || position >= rows.size()) return SPAN;
                int t = rows.get(position).type;
                if (t == T_MEDIA) return mediaList ? SPAN : SPAN / cols;
                if (t == T_ALBUM) return albumGrid ? SPAN / albumCols : SPAN;
                return SPAN;
            }
        });
        rv.setLayoutManager(glm);
        adapter = new GridAdapter();
        rv.setAdapter(adapter);
        rv.setPadding(dp(4), 0, dp(4), dp(8));
        rv.setClipToPadding(false);
        rv.setItemAnimator(null);
        rv.setHasFixedSize(true);               // défilement plus fluide : la grille ne se re-mesure pas à chaque image
        rv.setItemViewCacheSize(30);
        rv.getRecycledViewPool().setMaxRecycledViews(T_MEDIA, 60);
        rv.getRecycledViewPool().setMaxRecycledViews(T_ALBUM, 30);
        setupDragSelect();
        content.addView(rv, new FrameLayout.LayoutParams(-1, -1));

        emptyView = new TextView(this);
        emptyView.setTextColor(Ui.MUTED);
        emptyView.setTextSize(15);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(32), 0, dp(32), 0);
        emptyView.setCompoundDrawablePadding(dp(16));
        emptyView.setVisibility(View.GONE);
        emptyView.setClickable(false);
        content.addView(emptyView, new FrameLayout.LayoutParams(-1, -1));

        settingsView = new ScrollView(this);
        settingsView.setVisibility(View.GONE);
        content.addView(settingsView, new FrameLayout.LayoutParams(-1, -1));

        progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        content.addView(progress, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));

        permissionView = new LinearLayout(this);
        permissionView.setOrientation(LinearLayout.VERTICAL);
        permissionView.setGravity(Gravity.CENTER);
        permissionView.setPadding(dp(32), dp(32), dp(32), dp(32));
        permissionView.setBackgroundColor(Ui.BG);
        permissionView.setClickable(true);
        permissionView.setVisibility(View.GONE);
        ImageView pic = new ImageView(this);
        pic.setImageResource(R.drawable.ic_nav_photos);
        pic.setColorFilter(Ui.ACCENT);
        permissionView.addView(pic, new LinearLayout.LayoutParams(dp(72), dp(72)));
        TextView pt = new TextView(this);
        pt.setText("Bienvenue dans Galerie");
        pt.setTextColor(Ui.TEXT);
        pt.setTextSize(22);
        pt.setTypeface(null, Typeface.BOLD);
        pt.setGravity(Gravity.CENTER);
        pt.setPadding(0, dp(20), 0, dp(10));
        permissionView.addView(pt);
        TextView pm = new TextView(this);
        pm.setText("Pour afficher, renommer, déplacer et supprimer vos photos et vidéos, Galerie a besoin d'accéder à vos fichiers.");
        pm.setTextColor(0xFFB6BBC4);
        pm.setTextSize(15);
        pm.setGravity(Gravity.CENTER);
        permissionView.addView(pm);
        Button grant = new Button(this);
        grant.setText("Autoriser l'accès");
        grant.setAllCaps(false);
        grant.setTextColor(Color.BLACK);
        grant.setBackground(Ui.rect(this, Ui.ACCENT, 26));
        grant.setPadding(dp(32), dp(12), dp(32), dp(12));
        grant.setOnClickListener(v -> requestPermission());
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-2, -2);
        gl.topMargin = dp(24);
        permissionView.addView(grant, gl);
        content.addView(permissionView, new FrameLayout.LayoutParams(-1, -1));

        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        // --- barre du bas
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Ui.BAR);
        int[] icons = {R.drawable.ic_nav_albums, R.drawable.ic_nav_videos, R.drawable.ic_nav_photos, R.drawable.ic_nav_settings};
        for (int i = 0; i < 4; i++) {
            final int t = i;
            LinearLayout n = new LinearLayout(this);
            n.setOrientation(LinearLayout.VERTICAL);
            n.setGravity(Gravity.CENTER);
            ImageView ic = new ImageView(this);
            ic.setImageResource(icons[i]);
            ic.setPadding(dp(20), dp(4), dp(20), dp(4));
            n.addView(ic, new LinearLayout.LayoutParams(dp(64), dp(32)));
            TextView lb = new TextView(this);
            lb.setText(TAB_NAMES[i]);
            lb.setTextSize(11);
            lb.setGravity(Gravity.CENTER);
            n.addView(lb, new LinearLayout.LayoutParams(-2, -2));
            n.setOnClickListener(v -> setTab(t));
            nav.addView(n, new LinearLayout.LayoutParams(0, dp(62), 1));
            navItems[i] = n;
        }
        root.addView(nav, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        updateChrome();
    }

    private void showBar(int which) {
        normalBar.setVisibility(which == BAR_NORMAL ? View.VISIBLE : View.GONE);
        searchBar.setVisibility(which == BAR_SEARCH ? View.VISIBLE : View.GONE);
        selectBar.setVisibility(which == BAR_SELECT ? View.VISIBLE : View.GONE);
    }

    /** Met à jour titres, onglet actif, filtres, visibilité des zones. */
    private void updateChrome() {
        boolean inSettings = tab == TAB_SETTINGS;
        settingsView.setVisibility(inSettings ? View.VISIBLE : View.GONE);
        rv.setVisibility(inSettings ? View.GONE : View.VISIBLE);
        if (inSettings) emptyView.setVisibility(View.GONE);

        MediaRepo.Album a = openAlbum != null ? repo.album(openAlbum) : null;
        boolean inGroup = a == null && openGroup != null && !inSettings;
        titleView.setText(a != null ? a.name : inGroup ? "📁 " + openGroup : TAB_NAMES[tab]);
        subtitleView.setText(a != null ? a.countLabel() : inGroup ? "Album · " + rows.size() + " dossiers" : "");
        subtitleView.setVisibility(a != null || inGroup ? View.VISIBLE : View.GONE);
        backBtn.setVisibility(a != null || inGroup ? View.VISIBLE : View.GONE);
        searchBtn.setVisibility(inSettings ? View.GONE : View.VISIBLE);
        jumpBtn.setText("↓" + jumpStep);
        jumpBtn.setVisibility(inSettings || rows.size() < 8 ? View.GONE : View.VISIBLE);
        shuffleBtn.setVisibility(inSettings ? View.GONE : View.VISIBLE);
        moreBtn.setVisibility(View.VISIBLE);
        ((View) titleView.getParent()).setPadding(a != null ? dp(4) : dp(16), 0, dp(8), 0);

        chipsRow.setVisibility(tab == TAB_ALBUMS && a != null ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 3; i++) {
            boolean on = i == filter;
            GradientDrawableHolder.apply(this, chips[i], on);
        }
        for (int i = 0; i < 4; i++) {
            boolean on = i == tab;
            ImageView ic = (ImageView) navItems[i].getChildAt(0);
            TextView lb = (TextView) navItems[i].getChildAt(1);
            ic.setBackground(Ui.rect(this, on ? Ui.accentA(0x33) : 0x00000000, 16));
            ic.setColorFilter(on ? Ui.ACCENT : Ui.MUTED);
            lb.setTextColor(on ? Ui.ACCENT : Ui.MUTED);
            lb.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    /** Style d'une pastille de filtre. */
    private static final class GradientDrawableHolder {
        static void apply(MainActivity c, TextView t, boolean on) {
            android.graphics.drawable.GradientDrawable g = Ui.rect(c, on ? Ui.ACCENT : 0x00000000, 18);
            if (!on) g.setStroke(c.dp(1), 0xFF3A3F49);
            t.setBackground(g);
            t.setTextColor(on ? Color.BLACK : 0xFFE0E0E0);
        }
    }

    /** Visionneuse → « 📁 Voir le dossier » : ouvre ce dossier (onglet Albums), sur le média qu'on regardait. */
    private void openFolderFromIntent(Intent it) {
        if (it == null) return;
        String f = it.getStringExtra("open_folder");
        if (f == null) return;
        it.removeExtra("open_folder");
        openGroup = null;
        if (selecting) endSelection();
        if (searchBar.getVisibility() == View.VISIBLE) closeSearchQuiet();
        listStateBeforeSearch = null;
        listStateBeforeAlbum = null;
        tab = TAB_ALBUMS;
        openAlbum = f;
        filter = F_ALL;
        if (repo.loaded) rebuildRows();
        updateChrome();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openFolderFromIntent(intent);
    }

    /** Tri rapide « favori » : choix photos / vidéos / les deux, puis au hasard ou du plus récent. */
    private void askQuickFavori() {
        final int lastKind = prefs().getInt("qs_fav_kind", 1);
        new AlertDialog.Builder(this)
                .setTitle("⭐ Tri rapide favori : quoi ?")
                .setSingleChoiceItems(new String[]{"📷 Photos et ▶ vidéos", "📷 Photos seulement", "▶ Vidéos seulement"}, lastKind, (d, w) -> {
                    d.dismiss();
                    prefs().edit().putInt("qs_fav_kind", w).apply();
                    final boolean lastRnd = prefs().getBoolean("qs_fav_rnd", true);
                    new AlertDialog.Builder(this)
                            .setTitle("Dans quel ordre ?")
                            .setSingleChoiceItems(new String[]{"🔀 Au hasard", "🕒 Du plus récent au plus ancien"}, lastRnd ? 0 : 1, (d2, w2) -> {
                                d2.dismiss();
                                prefs().edit().putBoolean("qs_fav_rnd", w2 == 0).apply();
                                Intent it = new Intent(this, QuickSortActivity.class);
                                it.putExtra("word", "favori");
                                it.putExtra("kind", w);
                                it.putExtra("rnd", w2 == 0);
                                startActivity(it);
                            })
                            .setNegativeButton("Annuler", null)
                            .show();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void setTab(int t) {
        openGroup = null;
        if (selecting) endSelection();
        if (searchBar.getVisibility() == View.VISIBLE) closeSearchQuiet();
        listStateBeforeSearch = null;
        if (t == tab && openAlbum == null) {
            glm.scrollToPosition(0);
            return;
        }
        openAlbum = null;
        filter = F_ALL;
        tab = t;
        rebuildRows();
    }

    // ================================================================== bouton ↓N

    /** Descend de jumpStep dossiers (ou éléments), sans compter les titres. En bas de la liste : retour en haut. */
    private boolean jumpDown(boolean wrap) {
        if (rows.isEmpty()) return false;
        if (!rv.canScrollVertically(1)) {
            if (wrap) {
                glm.scrollToPositionWithOffset(0, 0);
                toast("Retour en haut");
            }
            return false;
        }
        int first = glm.findFirstVisibleItemPosition();
        if (first < 0) first = 0;
        int n = 0, target = first;
        for (int i = first + 1; i < rows.size(); i++) {
            if (rows.get(i).type == T_HEADER) continue;
            target = i;
            if (++n >= jumpStep) break;
        }
        glm.scrollToPositionWithOffset(target, 0);
        return true;
    }

    private final Runnable jumpRepeat = new Runnable() {
        @Override
        public void run() {
            if (jumpDown(false)) {
                jumpBtn.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                ui.postDelayed(this, 220);
            }
        }
    };

    private final View.OnTouchListener jumpTouch = (v, e) -> {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                v.setPressed(true);
                jumpDown(true);
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                ui.removeCallbacks(jumpRepeat);
                ui.postDelayed(jumpRepeat, 450); // maintenu : défile en continu
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                v.setPressed(false);
                ui.removeCallbacks(jumpRepeat);
                return true;
            default:
                return true;
        }
    };

    private void chooseJumpStep() {
        final String[] labels = new String[JUMP_STEPS.length];
        int cur = 1;
        for (int i = 0; i < JUMP_STEPS.length; i++) {
            labels[i] = JUMP_STEPS[i] + " dossiers / éléments";
            if (JUMP_STEPS[i] == jumpStep) cur = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Bouton ↓ : descendre de…")
                .setSingleChoiceItems(labels, cur, (d, w) -> {
                    jumpStep = JUMP_STEPS[w];
                    prefs().edit().putInt("jump_step", jumpStep).apply();
                    refreshSettings();
                    updateChrome();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    // ================================================================== recherche

    private void openSearch() {
        if (searchBar.getVisibility() != View.VISIBLE) listStateBeforeSearch = glm.onSaveInstanceState();
        searchEdit.setHint(selectingAlbums ? "Chercher un dossier à ajouter" : "Rechercher un dossier ou un fichier");
        showBar(BAR_SEARCH);
        updateSelCount();
        searchEdit.setText("");
        searchEdit.requestFocus();
        ui.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(searchEdit, 0);
        }, 100);
    }

    private void closeSearchQuiet() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchEdit.getWindowToken(), 0);
        searchEdit.setText("");
        // après le setText : vider le champ relance une recherche (qui remontait la liste tout en haut)
        ui.removeCallbacks(applySearch);
        query = "";
        pendingQuery = "";
        showBar(selecting ? BAR_SELECT : BAR_NORMAL);
    }

    private void closeSearch() {
        closeSearchQuiet();
        if (selectingAlbums && selectedAlbums.isEmpty()) endSelection();
        else updateSelCount();
        rebuildRows();
        restoreSearchPosition();
    }

    /** Revient à l'endroit de la liste où l'on était avant la recherche. */
    private void restoreSearchPosition() {
        final android.os.Parcelable st = listStateBeforeSearch;
        listStateBeforeSearch = null;
        if (st != null) rv.post(() -> glm.onRestoreInstanceState(st));
    }

    // ================================================================== contenu

    private boolean passFilter(MediaItem m) {
        if (tab == TAB_VIDEOS) return m.video;
        if (tab == TAB_PHOTOS) return !m.video || includeVideos;
        return filter == F_ALL || (filter == F_VIDEOS) == m.video;
    }

    /** Dans la vue des dossiers : un média compte-t-il pour l'onglet courant ? */
    private boolean albumPass(MediaItem m) {
        if (tab == TAB_VIDEOS) return m.video;
        if (tab == TAB_PHOTOS) return !m.video || includeVideos;
        return true;
    }

    private boolean isFolderView() {
        if (openAlbum != null) return false;
        if (tab == TAB_ALBUMS) return true;
        if (tab == TAB_VIDEOS) return videosFolders;
        if (tab == TAB_PHOTOS) return photosFolders;
        return false;
    }

    private long dateOf(MediaItem m) {
        return sortMode == SORT_MODIFIED ? m.modified : m.date;
    }

    private Comparator<MediaItem> mediaCmp() {
        Comparator<MediaItem> c;
        switch (sortMode) {
            case SORT_MODIFIED:
                c = (a, b) -> Long.compare(b.modified, a.modified);
                break;
            case SORT_SIZE:
                c = (a, b) -> Long.compare(b.size(), a.size());
                break;
            case SORT_NAME:
                c = (a, b) -> FileUtil.naturalCompare(a.name(), b.name());
                break;
            default:
                c = (a, b) -> Long.compare(b.date, a.date);
        }
        return sortRev ? Collections.reverseOrder(c) : c;
    }

    private String sortKey() {
        return sortMode + "/" + sortRev + "/" + repo.version;
    }

    /** Trie toute la bibliothèque hors du fil principal (une seule fois par réglage de tri). */
    private void sortAsync() {
        final String key = sortKey();
        if (key.equals(sortingKey)) return;
        sortingKey = key;
        progress.setVisibility(View.VISIBLE);
        final List<MediaItem> copy = new ArrayList<>(repo.all);
        final Comparator<MediaItem> cmp = mediaCmp();
        bg.execute(() -> {
            try {
                Collections.sort(copy, cmp);
            } catch (Throwable ignored) { }
            post(() -> {
                sortingKey = "";
                if (!key.equals(sortKey())) { sortAsync(); return; }
                sortedAll = copy;
                sortedKey = key;
                progress.setVisibility(loading ? View.VISIBLE : View.GONE);
                rebuildRows();
            });
        });
    }

    /** Appelé quand le sélecteur de dossiers se ferme : affiche un dossier qui vient d'être créé. */
    void albumsChanged() {
        if (repo.dirty && repo.loaded) {
            repo.dirty = false;
            rebuildRows();
        }
    }

    private void openTrash() {
        startActivity(new android.content.Intent(this, TrashActivity.class));
    }

    private String trashSummary() {
        int n = Trash.countFast();
        return (n == 0 ? "Vide" : n + (n > 1 ? " éléments" : " élément"))
                + " · les éléments supprimés y restent 30 jours, puis sont effacés définitivement.";
    }

    private void rebuildRows() {
        boolean needsSorted = repo.loaded && tab != TAB_SETTINGS && !(isFolderView() && query.trim().isEmpty());
        if (needsSorted && !sortKey().equals(sortedKey)) {
            sortAsync();
            return;
        }
        rows.clear();
        visibleMedia.clear();
        if (openAlbum != null && repo.album(openAlbum) == null) openAlbum = null;
        String empty = "";

        if (tab != TAB_SETTINGS && repo.loaded) {
            String q = query.trim().toLowerCase(Locale.ROOT);
            if (!q.isEmpty()) {
                List<Row> found = albumRows(q);
                if (selectingAlbums) {
                    // les dossiers déjà cochés restent visibles en haut, même s'ils ne correspondent pas
                    List<Row> chosen = new ArrayList<>();
                    for (Row r : albumRows("")) if (selectedAlbums.contains(r.album.path)) chosen.add(r);
                    if (!chosen.isEmpty()) {
                        addHeader("Sélectionnés (" + chosen.size() + ")");
                        rows.addAll(chosen);
                    }
                    List<Row> others = new ArrayList<>();
                    for (Row r : found) if (!selectedAlbums.contains(r.album.path)) others.add(r);
                    if (!others.isEmpty()) {
                        addHeader("Dossiers trouvés (" + others.size() + ") · toucher pour ajouter");
                        rows.addAll(others);
                    }
                    adapter.notifyDataSetChanged();
                    emptyView.setText("Aucun dossier pour « " + query.trim() + " »");
                    emptyView.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
                    updateChrome();
                    return;
                }
                if (!found.isEmpty()) {
                    addHeader("Dossiers (" + found.size() + ")");
                    rows.addAll(found);
                }
                for (MediaItem m : sortedAll) {
                    if (passFilter(m) && m.name().toLowerCase(Locale.ROOT).contains(q)) visibleMedia.add(m);
                }
                if (!visibleMedia.isEmpty()) {
                    addHeader("Photos et vidéos (" + visibleMedia.size() + ")", true);
                    addMediaRows(visibleMedia);
                }
                empty = "Aucun résultat pour « " + query.trim() + " »";
            } else if (isFolderView()) {
                rows.addAll(albumRows(""));
                empty = tab == TAB_VIDEOS ? "Aucun dossier contenant des vidéos"
                        : tab == TAB_PHOTOS ? "Aucun dossier contenant des photos" : "Aucun album";
            } else {
                for (MediaItem m : sortedAll) {
                    if (openAlbum != null && !m.folder().equals(openAlbum)) continue;
                    if (passFilter(m)) visibleMedia.add(m);
                }
                if (sortMode == SORT_DATE || sortMode == SORT_MODIFIED) addDateGrouped(visibleMedia);
                else addMediaRows(visibleMedia);
                empty = tab == TAB_VIDEOS ? "Aucune vidéo" : tab == TAB_PHOTOS ? "Aucune photo" : "Aucune photo ni vidéo";
            }
        }

        adapter.notifyDataSetChanged();
        emptyView.setText(empty);
        android.graphics.drawable.Drawable ed = getResources().getDrawable(R.drawable.ic_empty).mutate();
        ed.setTint(0xFF3A3F49);
        ed.setBounds(0, 0, dp(72), dp(72));
        emptyView.setCompoundDrawables(null, ed, null, null);
        emptyView.setVisibility(rows.isEmpty() && repo.loaded && tab != TAB_SETTINGS ? View.VISIBLE : View.GONE);
        updateChrome();
    }

    private void addHeader(String text) { addHeader(text, false); }

    private void addHeader(String text, boolean selectable) {
        Row r = new Row(T_HEADER);
        r.text = text;
        r.selectable = selectable;
        rows.add(r);
    }

    private void addMediaRows(List<MediaItem> list) {
        for (MediaItem m : list) {
            Row r = new Row(T_MEDIA);
            r.media = m;
            rows.add(r);
        }
    }

    private void addDateGrouped(List<MediaItem> list) {
        Calendar cal = Calendar.getInstance();
        int thisYear = cal.get(Calendar.YEAR);
        int todayKey = thisYear * 1000 + cal.get(Calendar.DAY_OF_YEAR);
        cal.add(Calendar.DAY_OF_YEAR, -1);
        int yesterdayKey = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR);
        int lastKey = -1;
        for (MediaItem m : list) {
            cal.setTimeInMillis(dateOf(m));
            int key = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR);
            if (key != lastKey) {
                lastKey = key;
                String label;
                if (key == todayKey) label = "Aujourd'hui";
                else if (key == yesterdayKey) label = "Hier";
                else {
                    label = (cal.get(Calendar.YEAR) == thisYear ? fmtDay : fmtDayYear).format(cal.getTime());
                    if (!label.isEmpty()) label = Character.toUpperCase(label.charAt(0)) + label.substring(1);
                }
                addHeader(label, true);
            }
            Row r = new Row(T_MEDIA);
            r.media = m;
            rows.add(r);
        }
    }

    /** Lignes « dossier » de l'onglet courant (q = filtre de recherche, "" = tous). */
    private List<Row> albumRows(String q) {
        List<Row> out = new ArrayList<>();
        for (MediaRepo.Album a : repo.albums) {
            if (!q.isEmpty() && !a.name.toLowerCase(Locale.ROOT).contains(q)) continue;
            int count = 0, photos = 0, videos = 0;
            MediaItem cover = null;
            long newest = 0, mod = 0, size = 0;
            for (MediaItem m : a.items) {
                if (!albumPass(m)) continue;
                count++;
                if (m.video) videos++; else photos++;
                if (cover == null) cover = m;
                if (m.date > newest) newest = m.date;
                if (m.modified > mod) mod = m.modified;
                if (sortMode == SORT_SIZE) size += m.size();
            }
            // un dossier où l'on vient de ranger des fichiers remonte en « modification récente »
            long folderMod = new File(a.path).lastModified();
            if (folderMod > mod) mod = folderMod;
            if (count == 0 && !(tab == TAB_ALBUMS && a.items.isEmpty())) continue;
            Row r = new Row(T_ALBUM);
            r.album = a;
            r.cover = cover;
            r.date = newest;
            r.modified = mod;
            r.size = size;
            if (count == 0) r.text = "Vide";
            else if (tab == TAB_VIDEOS) r.text = videos + (videos > 1 ? " vidéos" : " vidéo");
            else if (photos > 0 && videos > 0) r.text = photos + (photos > 1 ? " photos" : " photo") + " · " + videos + (videos > 1 ? " vidéos" : " vidéo");
            else if (videos > 0) r.text = videos + (videos > 1 ? " vidéos" : " vidéo");
            else r.text = photos + (photos > 1 ? " photos" : " photo");
            out.add(r);
        }
        Comparator<Row> c;
        switch (sortMode) {
            case SORT_MODIFIED:
                c = (x, y) -> Long.compare(y.modified, x.modified);
                break;
            case SORT_SIZE:
                c = (x, y) -> Long.compare(y.size, x.size);
                break;
            case SORT_NAME:
                c = (x, y) -> FileUtil.naturalCompare(x.album.name, y.album.name);
                break;
            default:
                c = (x, y) -> Long.compare(y.date, x.date);
        }
        Collections.sort(out, sortRev ? Collections.reverseOrder(c) : c);
        // dossiers épinglés en premier, dans l'ordre où ils ont été épinglés
        // dossiers où l'on vient de ranger des captures : juste après les épinglés
        final List<String> recent = MediaRepo.recentDests(this);
        if (!recent.isEmpty() && tab == TAB_ALBUMS) {
            List<Row> top = new ArrayList<>(), rest = new ArrayList<>();
            for (Row r : out) (recent.contains(r.album.path) && !Pins.is(this, r.album.path) ? top : rest).add(r);
            if (!top.isEmpty()) {
                Collections.sort(top, (x, y) -> recent.indexOf(x.album.path) - recent.indexOf(y.album.path));
                out.clear();
                out.addAll(top);
                out.addAll(rest);
            }
        }
        final List<String> pins = Pins.list(this);
        if (!pins.isEmpty()) {
            List<Row> pinned = new ArrayList<>(), rest = new ArrayList<>();
            for (Row r : out) (pins.contains(r.album.path) ? pinned : rest).add(r);
            if (!pinned.isEmpty()) {
                Collections.sort(pinned, (x, y) -> pins.indexOf(x.album.path) - pins.indexOf(y.album.path));
                out.clear();
                out.addAll(pinned);
                out.addAll(rest);
            }
        }
        return q.isEmpty() ? applyGroups(out) : out;   // en recherche : tous les dossiers à plat
    }

    /** Groupes : à l'accueil, une tuile par groupe (ses dossiers disparaissent de la liste) ; groupe ouvert : ses dossiers. */
    private List<Row> applyGroups(List<Row> in) {
        Map<String, List<String>> groups = AlbumGroups.all(this);
        if (groups.isEmpty()) {
            if (tab != TAB_ALBUMS || in.isEmpty() || selectingAlbums) return in;
            // pas encore d'album : la bande « Mes albums » montre juste « + Nouvel album », puis « Dossiers »
            List<Row> out = new ArrayList<>();
            Row band = new Row(T_GROUPS);
            band.groups = new ArrayList<>();
            band.group = "*";
            band.album = in.get(0).album;
            out.add(band);
            Row h = new Row(T_HEADER);
            h.text = "Dossiers";
            h.group = "*";
            h.album = band.album;
            out.add(h);
            out.addAll(in);
            return out;
        }
        if (openGroup != null) {
            List<String> members = groups.get(openGroup);
            List<Row> out = new ArrayList<>();
            if (members != null) for (Row r : in) if (members.contains(r.album.path)) out.add(r);
            return out;
        }
        java.util.Map<String, List<String>> groupsOf = new java.util.HashMap<>();   // un dossier peut être dans plusieurs albums
        for (Map.Entry<String, List<String>> e : groups.entrySet()) for (String p : e.getValue()) {
            List<String> l = groupsOf.get(p);
            if (l == null) { l = new ArrayList<>(); groupsOf.put(p, l); }
            l.add(e.getKey());
        }
        java.util.Map<String, Row> tiles = new LinkedHashMap<>();
        java.util.Map<String, int[]> counts = new java.util.HashMap<>();
        List<Row> rest = new ArrayList<>();
        boolean hideMembers = prefs().getBoolean("groups_hide_members", true);
        for (Row r : in) {
            List<String> gl = groupsOf.get(r.album.path);
            if (gl == null || !hideMembers) rest.add(r);   // réglage : montrer aussi les dossiers rangés dans un album
            if (gl == null) continue;
            for (String g : gl) {
            Row t = tiles.get(g);
            if (t == null) {
                t = new Row(T_ALBUM);
                t.group = g;
                t.album = r.album;   // sert seulement de support (miniature) ; jamais ouvert directement
                t.cover = r.cover;
                tiles.put(g, t);
                counts.put(g, new int[2]);
            }
            int[] k = counts.get(g);
            k[0]++;
            k[1] += r.album.items.size();
            if (r.date > t.date) t.date = r.date;
            }
        }
        List<Row> out = new ArrayList<>();
        List<Row> strip = new ArrayList<>();
        for (Map.Entry<String, Row> e : tiles.entrySet()) {
            int[] k = counts.get(e.getKey());
            e.getValue().text = k[0] + (k[0] > 1 ? " dossiers" : " dossier");
            strip.add(e.getValue());
        }
        if (!strip.isEmpty()) {   // tout en haut : « Mes albums », une bande qui défile
            Row band = new Row(T_GROUPS);
            band.groups = strip;
            band.group = "*";
            band.album = strip.get(0).album;
            out.add(band);
            if (!rest.isEmpty()) {   // un espace, puis le titre des autres dossiers
                Row h = new Row(T_HEADER);
                h.text = "Dossiers";
                h.group = "*";
                h.album = band.album;
                out.add(h);
            }
        }
        out.addAll(rest);
        return out;
    }

    /** Ouvre un groupe : la liste de ses dossiers. */
    private void openGroupView(String g) {
        listStateBeforeGroup = glm.onSaveInstanceState();
        openGroup = g;
        rebuildRows();
        glm.scrollToPosition(0);
    }

    private void groupMenu(View anchor, final String g) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 88, 0, "🔀 Lancer au hasard");
        pm.getMenu().add(0, 5, 0, "♥ Favoris de cet album");
        pm.getMenu().add(0, 1, 0, "Renommer l'album…");
        pm.getMenu().add(0, 3, 0, "➕ Ajouter des dossiers…");
        pm.getMenu().add(0, 4, 0, "➖ Retirer des dossiers…");
        pm.getMenu().add(0, 6, 0, "🔗 Fusionner les noms proches (dans cet album)");
        pm.getMenu().add(0, 2, 0, "Défaire l'album (les dossiers restent)");
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 88) { playRandom(groupItems(g)); return true; }
            if (it.getItemId() == 6) {
                Intent mi = new Intent(this, MergeActivity.class);
                mi.putExtra("album", g);
                startActivity(mi);
                return true;
            }
            if (it.getItemId() == 5) { openFavorites(g, AlbumGroups.all(this).get(g)); return true; }
            if (it.getItemId() == 3) { pickFoldersForGroup(g, false); return true; }
            if (it.getItemId() == 4) { pickFoldersForGroup(g, true); return true; }
            if (it.getItemId() == 1) {
                final EditText in = new EditText(this);
                in.setSingleLine(true);
                in.setText(g);
                in.setSelectAllOnFocus(true);
                new AlertDialog.Builder(this)
                        .setTitle("Renommer l'album")
                        .setView(in)
                        .setPositiveButton("Renommer", (d, w) -> {
                            String n = in.getText().toString().trim();
                            if (n.isEmpty()) return;
                            AlbumGroups.rename(this, g, n);
                            if (g.equals(openGroup)) openGroup = n;
                            rebuildRows();
                        })
                        .setNegativeButton("Annuler", null)
                        .show();
            } else {
                AlbumGroups.dissolve(this, g);
                if (g.equals(openGroup)) openGroup = null;
                rebuildRows();
                toast("Album défait : ses dossiers sont revenus dans la liste");
            }
            return true;
        });
        pm.show();
    }

    /** « + Nouvel album » : un nom, puis on coche les dossiers à mettre dedans (avec recherche). */
    private void newAlbumGroup() {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setHint("Pseudos, Amis, Inspo…");
        new AlertDialog.Builder(this)
                .setTitle("Nom du nouvel album")
                .setView(in)
                .setPositiveButton("Choisir les dossiers", (d, w) -> {
                    String n = in.getText().toString().trim();
                    if (n.isEmpty()) { toast("Écrivez un nom"); return; }
                    pickFoldersForGroup(n);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** Cocher les dossiers d'un album (nouveau ou existant), avec recherche. */
    private void pickFoldersForGroup(final String group) { pickFoldersForGroup(group, false); }

    /**
     * remove = false : AJOUTER — seulement les dossiers dans aucun album (ou, en option « plusieurs albums », pas déjà dans celui-ci).
     * remove = true  : RETIRER — seulement les dossiers de cet album. Rien n'est coché au départ.
     */
    private void pickFoldersForGroup(final String group, final boolean remove) {
        final List<MediaRepo.Album> all = new ArrayList<>();
        for (MediaRepo.Album a : repo.albums) if (!a.path.contains("/.Galerie-coffre")) all.add(a);
        Collections.sort(all, (x, y) -> FileUtil.naturalCompare(x.name, y.name));
        final java.util.Set<String> chosen = new java.util.LinkedHashSet<>();
        final List<String> before = AlbumGroups.all(this).get(group);   // null = nouvel album
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(4), dp(16), 0);
        final EditText q = new EditText(this);
        q.setSingleLine(true);
        q.setHint("🔍  Chercher un dossier…");
        box.addView(q);
        TextView tip = new TextView(this);
        tip.setText(remove ? "Les dossiers de cet album : cochez ceux à retirer (ils reviennent dans « Dossiers »)."
                : AlbumGroups.multi(this) ? "Dossiers pas encore dans cet album ; 📁 = ses autres albums (il y reste)."
                : "Seulement les dossiers qui ne sont dans aucun album : cochez ceux à ajouter.");
        tip.setTextColor(Ui.MUTED);
        tip.setTextSize(12);
        tip.setPadding(0, 0, 0, dp(6));
        box.addView(tip);
        final java.util.Map<String, List<String>> groupOfCache = new java.util.HashMap<>();
        for (Map.Entry<String, List<String>> ge : AlbumGroups.all(this).entrySet())
            for (String gp : ge.getValue()) {
                List<String> l = groupOfCache.get(gp);
                if (l == null) { l = new ArrayList<>(); groupOfCache.put(gp, l); }
                l.add(ge.getKey());
            }
        // liste qui ne charge que les lignes visibles (miniatures fiables même avec des centaines de dossiers)
        for (java.util.Iterator<MediaRepo.Album> it = all.iterator(); it.hasNext(); ) {
            MediaRepo.Album a = it.next();
            List<String> gs = groupOfCache.get(a.path);
            boolean inThis = gs != null && gs.contains(group);
            if (remove) { if (!inThis) it.remove(); }                                     // retirer : ceux de l'album
            else if (inThis || (gs != null && !AlbumGroups.multi(this))) it.remove();    // ajouter : les libres
        }
        final List<MediaRepo.Album> shownList = new ArrayList<>(all);
        final RecyclerView list = new RecyclerView(this);
        list.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this));
        box.addView(list, new LinearLayout.LayoutParams(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.5f)));
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(remove ? "Retirer de « " + group + " »" : before == null ? "Nouvel album « " + group + " »" : "Ajouter à « " + group + " »")
                .setView(box)
                .setPositiveButton(remove ? "Retirer" : before == null ? "Créer l'album" : "Ajouter", null)
                .setNegativeButton("Annuler", null)
                .create();
        final RecyclerView.Adapter<RecyclerView.ViewHolder> ad = new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, dp(4));
                row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                TextView cb = new TextView(MainActivity.this);
                cb.setTextSize(22);
                row.addView(cb, new LinearLayout.LayoutParams(dp(36), -2));
                ImageView iv = new ImageView(MainActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.rect(MainActivity.this, Ui.CARD, 8));
                iv.setClipToOutline(true);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(40), dp(40));
                ip.setMargins(dp(4), 0, dp(10), 0);
                row.addView(iv, ip);
                TextView nm = new TextView(MainActivity.this);
                nm.setTextColor(Ui.TEXT);
                nm.setTextSize(15);
                nm.setSingleLine(true);
                row.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
                return new RecyclerView.ViewHolder(row) { };
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder vh, int pos) {
                final MediaRepo.Album a = shownList.get(pos);
                LinearLayout row = (LinearLayout) vh.itemView;
                final TextView cb = (TextView) row.getChildAt(0);
                ImageView iv = (ImageView) row.getChildAt(1);
                boolean on = chosen.contains(a.path);
                cb.setText(on ? "☑" : "☐");
                cb.setTextColor(on ? Ui.ACCENT : Ui.MUTED);
                if (a.cover() != null) thumbs.load(a.cover(), iv);
                else { iv.setTag(null); iv.setImageDrawable(null); }
                List<String> inG = groupOfCache.get(a.path);   // ses autres albums (il y reste)
                StringBuilder also = new StringBuilder();
                if (inG != null) for (String g2 : inG) if (!g2.equals(group)) also.append(also.length() == 0 ? "   📁 " : ", ").append(g2);
                ((TextView) row.getChildAt(2)).setText(a.name + "  ·  " + a.items.size() + also);
                row.setOnClickListener(v -> {
                    if (!chosen.remove(a.path)) chosen.add(a.path);
                    boolean c2 = chosen.contains(a.path);
                    cb.setText(c2 ? "☑" : "☐");
                    cb.setTextColor(c2 ? Ui.ACCENT : Ui.MUTED);
                    Button b = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
                    if (b != null) b.setText((remove ? "Retirer · " : before == null ? "Créer l'album · " : "Ajouter · ") + chosen.size());
                });
            }

            @Override
            public int getItemCount() { return shownList.size(); }
        };
        list.setAdapter(ad);
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            String f = q.getText().toString().trim().toLowerCase(Locale.ROOT);
            shownList.clear();
            for (MediaRepo.Album a : all) if (f.isEmpty() || a.name.toLowerCase(Locale.ROOT).contains(f)) shownList.add(a);
            ad.notifyDataSetChanged();
        };
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { fill[0].run(); }
        });
        dlg.setOnShowListener(x -> {
            fill[0].run();
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (chosen.isEmpty()) { toast("Cochez au moins un dossier"); return; }
                if (remove) AlbumGroups.removeFrom(this, group, new ArrayList<>(chosen));
                else AlbumGroups.add(this, group, new ArrayList<>(chosen));
                dlg.dismiss();
                if (tab != TAB_ALBUMS) setTab(TAB_ALBUMS);
                rebuildRows();
                if (openGroup == null) glm.scrollToPosition(0);
                toast(chosen.size() + (chosen.size() > 1 ? " dossiers " : " dossier ") + (remove ? "retiré(s) de" : "ajouté(s) à") + " « " + group + " »");
            });
        });
        dlg.show();
    }

    /** Choisir (ou créer) le groupe où mettre ces dossiers. */
    private void putInGroup(final List<String> dirs) {
        final List<String> names = new ArrayList<>(AlbumGroups.all(this).keySet());
        final String[] items = new String[names.size() + 1];
        items[0] = "➕ Nouvel album…";
        for (int i = 0; i < names.size(); i++) items[i + 1] = "📁 " + names.get(i);
        new AlertDialog.Builder(this)
                .setTitle("Mettre " + dirs.size() + (dirs.size() > 1 ? " dossiers" : " dossier") + " dans…")
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        final EditText in = new EditText(this);
                        in.setSingleLine(true);
                        in.setHint("Pseudos, Amis, Inspo…");
                        new AlertDialog.Builder(this)
                                .setTitle("Nom de l'album")
                                .setView(in)
                                .setPositiveButton("Créer", (d2, w2) -> {
                                    String n = in.getText().toString().trim();
                                    if (n.isEmpty()) { toast("Écrivez un nom"); return; }
                                    AlbumGroups.add(this, n, dirs);
                                    rebuildRows();
                                    toast("Album « " + n + " » créé");
                                })
                                .setNegativeButton("Annuler", null)
                                .show();
                    } else {
                        AlbumGroups.add(this, names.get(w - 1), dirs);
                        rebuildRows();
                        toast(dirs.size() + (dirs.size() > 1 ? " dossiers ajoutés" : " dossier ajouté") + " à « " + names.get(w - 1) + " »");
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    // ================================================================== ouverture / aléatoire

    private void openViewer(List<MediaItem> list, int index) {
        if (list.isEmpty()) return;
        ArrayList<String> paths = new ArrayList<>(list.size());
        for (MediaItem m : list) paths.add(m.path);
        ViewerActivity.sPaths = paths;
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra("index", Math.max(0, Math.min(index, paths.size() - 1)));
        i.putExtra("random", randomOn);
        startActivity(i);
    }

    /** Bouton 🔀 de la barre : active l'aléatoire et ouvre un média au hasard. */
    private void playRandom() {
        playRandom(openAlbum != null && repo.album(openAlbum) != null ? repo.album(openAlbum).items : repo.all);
    }

    /** 🔀 : dans un dossier → ce dossier ; dans un album → cet album ; à l'accueil → choix (tout, dossier, album). */
    private void shuffleTap(View anchor) {
        if (openAlbum != null) { playRandom(); return; }
        if (openGroup != null) { playRandom(groupItems(openGroup)); return; }
        shuffleMenu(anchor);
    }

    /** Favoris : tous (dirs = null), ou seulement ceux de ces dossiers. */
    private void openFavorites(String name, List<String> dirs) {
        Intent it = new Intent(this, FavoritesActivity.class);
        if (dirs != null) {
            it.putStringArrayListExtra("dirs", new ArrayList<>(dirs));
            it.putExtra("scope_name", name);
        }
        startActivity(it);
    }

    private void favMenu(View anchor) {
        final List<String> groups = new ArrayList<>(AlbumGroups.all(this).keySet());
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "♥ Tous les favoris");
        if (openAlbum != null && repo.album(openAlbum) != null) pm.getMenu().add(0, 2, 0, "♥ Favoris de ce dossier");
        pm.getMenu().add(0, 3, 0, "♥ Favoris d'un dossier…");
        for (int i = 0; i < groups.size() && i < 20; i++) pm.getMenu().add(0, 100 + i, 0, "♥ Album « " + groups.get(i) + " »");
        pm.setOnMenuItemClickListener(it -> {
            int id = it.getItemId();
            if (id == 1) openFavorites(null, null);
            else if (id == 2) openFavorites(repo.album(openAlbum).name, java.util.Collections.singletonList(openAlbum));
            else if (id == 3) {
                // dossiers qui ont au moins un favori
                final List<MediaRepo.Album> withFav = new ArrayList<>();
                final List<Integer> n = new ArrayList<>();
                for (MediaRepo.Album a : repo.albums) {
                    int k = 0;
                    for (MediaItem m : a.items) if (Favorites.is(m.path)) k++;
                    if (k > 0) { withFav.add(a); n.add(k); }
                }
                if (withFav.isEmpty()) { toast("Aucun favori"); return true; }
                String[] labels = new String[withFav.size()];
                for (int i = 0; i < labels.length; i++) labels[i] = withFav.get(i).name + "  ·  ♥ " + n.get(i);
                new AlertDialog.Builder(this)
                        .setTitle("Favoris d'un dossier")
                        .setItems(labels, (d, w) -> openFavorites(withFav.get(w).name, java.util.Collections.singletonList(withFav.get(w).path)))
                        .setNegativeButton("Annuler", null)
                        .show();
            } else if (id >= 100) {
                String g = groups.get(id - 100);
                openFavorites(g, AlbumGroups.all(this).get(g));
            }
            return true;
        });
        pm.show();
    }

    private List<MediaItem> groupItems(String g) {
        List<MediaItem> out = new ArrayList<>();
        List<String> dirs = AlbumGroups.all(this).get(g);
        if (dirs != null) for (String d : dirs) { MediaRepo.Album a = repo.album(d); if (a != null) out.addAll(a.items); }
        return out;
    }

    private void shuffleMenu(View anchor) {
        final List<String> groups = new ArrayList<>(AlbumGroups.all(this).keySet());
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "🔀 Tout au hasard");
        pm.getMenu().add(0, 2, 0, "🔀 Un dossier au hasard");
        if (openAlbum != null) pm.getMenu().add(0, 3, 0, "🔀 Ce dossier");
        if (openGroup != null) pm.getMenu().add(0, 4, 0, "🔀 Cet album « " + openGroup + " »");
        if (!groups.isEmpty()) {
            pm.getMenu().add(0, 5, 0, "🔀 Un album au hasard");
            for (int i = 0; i < groups.size() && i < 20; i++) pm.getMenu().add(0, 100 + i, 0, "🔀 Album « " + groups.get(i) + " »");
        }
        pm.setOnMenuItemClickListener(it -> {
            int id = it.getItemId();
            if (id == 1) playRandom(repo.all);
            else if (id == 2) {
                List<MediaRepo.Album> ok = new ArrayList<>();
                for (MediaRepo.Album a : repo.albums) if (!a.items.isEmpty() && !a.path.contains("/.Galerie-coffre")) ok.add(a);
                if (ok.isEmpty()) { toast("Aucun dossier"); return true; }
                MediaRepo.Album a = ok.get(random.nextInt(ok.size()));
                toast("🔀 Dossier « " + a.name + " »");
                playRandom(a.items);
            } else if (id == 3) playRandom();
            else if (id == 4) playRandom(groupItems(openGroup));
            else if (id == 5) {
                String g = groups.get(random.nextInt(groups.size()));
                toast("🔀 Album « " + g + " »");
                playRandom(groupItems(g));
            } else if (id >= 100) playRandom(groupItems(groups.get(id - 100)));
            return true;
        });
        pm.show();
    }

    private void playRandom(List<MediaItem> src) {
        List<MediaItem> pool = new ArrayList<>();
        for (MediaItem m : src) {
            if (!passFilter(m)) continue;
            if (randomKind == 0 && !m.video) continue;
            if (randomKind == 1 && m.video) continue;
            pool.add(m);
        }
        if (pool.isEmpty()) {
            toast(randomKind == 0 ? "Aucune vidéo ici" : randomKind == 1 ? "Aucune photo ici" : "Aucun média");
            return;
        }
        setRandom(true);
        openViewer(pool, random.nextInt(pool.size()));
    }

    private void setRandom(boolean on) {
        randomOn = on;
        prefs().edit().putBoolean("random_on", on).apply();
        refreshSettings();
    }

    // ================================================================== sélection

    private void startSelection(MediaItem first, int pos) {
        selecting = true;
        selected.clear();
        selected.add(first);
        if (searchBar.getVisibility() == View.VISIBLE) {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchEdit.getWindowToken(), 0);
        }
        showBar(BAR_SELECT);
        updateSelCount();
        adapter.notifyDataSetChanged();
        rv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void toggle(MediaItem m, int pos) {
        if (!selected.remove(m)) selected.add(m);
        if (selected.isEmpty() && selectedAlbums.isEmpty()) { endSelection(); return; }
        updateSelCount();
        adapter.notifyItemChanged(pos);
        int hp = headerOf(pos);
        if (hp >= 0) adapter.notifyItemChanged(hp);
    }

    /** Position de l'en-tête (date) au-dessus d'un média, ou -1. */
    private int headerOf(int pos) {
        for (int i = pos; i >= 0 && i < rows.size(); i--) {
            if (rows.get(i).type == T_HEADER) return rows.get(i).selectable ? i : -1;
            if (rows.get(i).type != T_MEDIA) return -1;
        }
        return -1;
    }

    /** Médias placés sous un en-tête, jusqu'au suivant. */
    private List<MediaItem> sectionItems(int headerPos) {
        List<MediaItem> out = new ArrayList<>();
        for (int i = headerPos + 1; i < rows.size() && rows.get(i).type == T_MEDIA; i++) out.add(rows.get(i).media);
        return out;
    }

    /** « Sélectionner » d'un en-tête : coche toute la date (ou la décoche si tout y est déjà coché). */
    private void toggleSection(int headerPos) {
        List<MediaItem> sec = sectionItems(headerPos);
        if (sec.isEmpty()) return;
        if (!selecting) {
            startSelection(sec.get(0), headerPos + 1);
            selected.addAll(sec);
        } else if (selected.containsAll(sec)) {
            selected.removeAll(sec);
        } else {
            selected.addAll(sec);
        }
        if (selected.isEmpty() && selectedAlbums.isEmpty()) { endSelection(); return; }
        updateSelCount();
        adapter.notifyDataSetChanged();
    }

    // ---- glisser le doigt après un appui long : coche (ou décoche) tout ce qui est survolé

    private void setupDragSelect() {
        rv.addOnItemTouchListener(new RecyclerView.OnItemTouchListener() {
            @Override
            public boolean onInterceptTouchEvent(RecyclerView v, MotionEvent e) {
                if (!dragSel) return false;
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { stopDrag(); return false; }
                return a == MotionEvent.ACTION_MOVE;
            }

            @Override
            public void onTouchEvent(RecyclerView v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { stopDrag(); return; }
                dragX = e.getX();
                dragY = e.getY();
                dragTo(dragX, dragY);
                ui.removeCallbacks(autoScroll);
                ui.post(autoScroll);
            }

            @Override
            public void onRequestDisallowInterceptTouchEvent(boolean disallow) { }
        });
    }

    private void startDrag(int pos, boolean add) {
        dragSel = true;
        dragAdd = add;
        dragAnchor = pos;
        dragLast = -1;
        dragBase.clear();
        dragBase.addAll(selected);
        applyDrag(pos);
    }

    private void dragTo(float x, float y) {
        View ch = rv.findChildViewUnder(x, y);
        if (ch == null) return;
        int p = rv.getChildAdapterPosition(ch);
        if (p < 0 || p >= rows.size() || p == dragLast) return;
        applyDrag(p);
    }

    private void applyDrag(int p) {
        dragLast = p;
        int lo = Math.min(dragAnchor, p), hi = Math.max(dragAnchor, p);
        selected.clear();
        selected.addAll(dragBase);
        for (int i = lo; i <= hi && i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.type != T_MEDIA) continue;
            if (dragAdd) selected.add(r.media); else selected.remove(r.media);
        }
        updateSelCount();
        adapter.notifyDataSetChanged();
    }

    /** Défilement automatique quand le doigt approche du haut ou du bas de l'écran. */
    private final Runnable autoScroll = new Runnable() {
        @Override
        public void run() {
            if (!dragSel) return;
            int edge = dp(72), hgt = rv.getHeight(), dy = 0;
            if (dragY < edge) dy = -(int) ((edge - dragY) / 3 + 4);
            else if (dragY > hgt - edge) dy = (int) ((dragY - (hgt - edge)) / 3 + 4);
            if (dy == 0) return;
            rv.scrollBy(0, dy);
            dragLast = -1;
            dragTo(dragX, Math.max(1, Math.min(hgt - 1, dragY)));
            ui.postDelayed(this, 16);
        }
    };

    private void stopDrag() {
        if (!dragSel) return;
        dragSel = false;
        ui.removeCallbacks(autoScroll);
        if (selecting && selected.isEmpty() && selectedAlbums.isEmpty()) endSelection();
    }

    private void endSelection() {
        selecting = false;
        selected.clear();
        selectingAlbums = false;
        selectedAlbums.clear();
        showBar(searchEdit.getText().length() > 0 || query.length() > 0 ? BAR_SEARCH : BAR_NORMAL);
        adapter.notifyDataSetChanged();
    }

    private void updateSelCount() {
        selSearchBtn.setVisibility(selectingAlbums ? View.VISIBLE : View.GONE);
        searchSelCount.setVisibility(View.GONE); // pastille « N ✓ » retirée (retour = flèche)
        if (selectingAlbums) {
            int n = selectedAlbums.size();
            int k = selected.size();
            selCount.setText((n > 0 ? n + (n > 1 ? " dossiers" : " dossier") : "")
                    + (n > 0 && k > 0 ? " + " : "") + (k > 0 ? k + (k > 1 ? " éléments" : " élément") : ""));
            searchSelCount.setText(n + " ✓");
            return;
        }
        java.util.Set<String> dirs = new java.util.HashSet<>();
        for (MediaItem m : selected) {
            int sl = m.path.lastIndexOf('/');
            if (sl > 0) dirs.add(m.path.substring(0, sl));
        }
        selCount.setText(selected.size() + (selected.size() > 1 ? " sélectionnés" : " sélectionné")
                + (dirs.size() > 1 ? " · " + dirs.size() + " dossiers" : ""));
    }

    private void showSelectionMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 3, 0, "Partager");
        boolean allFav = true;
        for (MediaItem m : selected) if (!Favorites.is(m.path)) { allFav = false; break; }
        final boolean removeFav = allFav;
        pm.getMenu().add(0, 4, 0, allFav ? "Retirer des favoris" : "Ajouter aux favoris");
        if (selected.size() == 1) pm.getMenu().add(0, 1, 0, "Renommer");
        pm.getMenu().add(0, 7, 0, "Renommer avec des mots-clés…");
        pm.getMenu().add(0, 2, 0, "Tout sélectionner");
        pm.getMenu().add(0, 6, 0, "Masquer (coffre-fort)");
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 6) { hideMedia(new ArrayList<>(selected)); return true; }
            if (it.getItemId() == 7) {
                KeywordRename.show(this, new ArrayList<>(selected), this::doBatchRename);
                return true;
            }
            if (it.getItemId() == 3) {
                List<String> ps = new ArrayList<>();
                for (MediaItem m : selected) ps.add(m.path);
                Share.send(this, ps);
            } else if (it.getItemId() == 4) {
                List<String> ps = new ArrayList<>();
                for (MediaItem m : selected) ps.add(m.path);
                if (removeFav) Favorites.removeAll(ps); else Favorites.addAll(ps);
                toast(removeFav ? "Retiré des favoris" : "Ajouté aux favoris");
                endSelection();
                adapter.notifyDataSetChanged();
            } else if (it.getItemId() == 1) renameSelected();
            else {
                selected.addAll(visibleMedia);
                updateSelCount();
                adapter.notifyDataSetChanged();
            }
            return true;
        });
        pm.show();
    }

    // ================================================================== opérations

    private void runBusy(Runnable work) {
        progress.setVisibility(View.VISIBLE);
        bg.execute(() -> {
            try {
                work.run();
            } catch (Throwable t) {
                post(() -> toast("Erreur : " + t));
            }
            post(() -> progress.setVisibility(View.GONE));
        });
    }

    private void askName(String title, String initial, final java.util.function.Consumer<String> cb) {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(initial);
        et.setSelection(initial.length());
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(et);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("OK", (dd, w) -> {
                    String n = et.getText().toString().trim();
                    if (!FileUtil.isValidName(n)) toast("Nom invalide");
                    else cb.accept(n);
                })
                .setNegativeButton("Annuler", null)
                .create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
    }

    private File startDir() {
        if (openAlbum != null) return new File(openAlbum);
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
    }

    private void deleteSelected() {
        final List<MediaItem> items = new ArrayList<>(selected);
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Mettre " + items.size() + (items.size() > 1 ? " éléments" : " élément") + " à la corbeille ?")
                .setMessage("Ils restent 30 jours dans la corbeille (restauration possible), puis sont supprimés définitivement.")
                .setPositiveButton("Mettre à la corbeille", (d, w) -> {
                    endSelection();
                    runBusy(() -> {
                        final List<MediaItem> done = new ArrayList<>();
                        final List<String> paths = new ArrayList<>();
                        for (MediaItem m : items) {
                            File f = new File(m.path);
                            if (Trash.moveToTrash(f) || !f.exists()) {
                                MediaRepo.deleteFromMediaStore(this, m);
                                done.add(m);
                                paths.add(m.path);
                            }
                        }
                        post(() -> {
                            repo.removed(this, done);
                            MediaRepo.scan(this, paths);
                            rebuildRows();
                            toast(done.size() + (done.size() > 1 ? " éléments mis à la corbeille" : " élément mis à la corbeille"));
                        });
                    });
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void moveSelected() {
        final List<MediaItem> items = new ArrayList<>(selected);
        if (items.isEmpty()) return;
        FolderPicker.show(this, startDir(), dest -> {
            endSelection();
            runBusy(() -> {
                final List<MediaItem> movedItems = new ArrayList<>();
                final List<String> newPaths = new ArrayList<>();
                final List<String> oldPaths = new ArrayList<>();
                for (MediaItem m : items) {
                    File src = new File(m.path);
                    File parent = src.getParentFile();
                    if (parent != null && parent.equals(dest)) continue;
                    File dst = FileUtil.uniqueFile(dest, src.getName());
                    if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst)) {
                        movedItems.add(m);
                        oldPaths.add(m.path);
                        newPaths.add(dst.getAbsolutePath());
                    }
                }
                post(() -> {
                    for (int i = 0; i < movedItems.size(); i++) {
                        thumbs.forget(oldPaths.get(i));
                        repo.moved(movedItems.get(i), newPaths.get(i));
                    }
                    repo.rebuildAlbums(this);
                    List<String> all = new ArrayList<>(oldPaths);
                    all.addAll(newPaths);
                    MediaRepo.scan(this, all);
                    rebuildRows();
                    toast(movedItems.size() + (movedItems.size() > 1 ? " éléments déplacés" : " élément déplacé"));
                });
            });
        });
    }

    private void renameSelected() {
        if (selected.size() != 1) return;
        final MediaItem m = selected.iterator().next();
        askName("Renommer", m.name(), name -> {
            File src = new File(m.path);
            File dst = new File(src.getParentFile(), name);
            if (dst.exists()) { toast("Ce nom existe déjà"); return; }
            if (!src.renameTo(dst)) { toast("Impossible de renommer"); return; }
            final String old = m.path;
            thumbs.forget(old);
            repo.moved(m, dst.getAbsolutePath());
            List<String> l = new ArrayList<>();
            l.add(old);
            l.add(dst.getAbsolutePath());
            MediaRepo.scan(this, l);
            endSelection();
            rebuildRows();
        });
    }

    /** Renommage groupé (mots-clés) : [ancien chemin, nouveau chemin]. */
    private void doBatchRename(final List<String[]> plan) {
        endSelection();
        final List<String[]> done = new ArrayList<>();
        runWithProgress("Renommage…", plan.size(), tick -> {
            int i = 0;
            for (String[] p : plan) {
                File src = new File(p[0]), dst = new File(p[1]);
                if (!dst.exists() && src.renameTo(dst)) done.add(p);
                i++;
                if (i % 10 == 0) tick.accept(i);
            }
            tick.accept(i);
        }, () -> {
            java.util.Map<String, MediaItem> byPath = new java.util.HashMap<>();
            for (MediaItem m : repo.all) byPath.put(m.path, m);
            List<String> olds = new ArrayList<>(), news = new ArrayList<>(), touched = new ArrayList<>();
            for (String[] p : done) {
                MediaItem m = byPath.get(p[0]);
                thumbs.forget(p[0]);
                if (m != null) repo.moved(m, p[1]);
                Favorites.rename(p[0], p[1]);
                olds.add(p[0]);
                news.add(p[1]);
                touched.add(p[0]);
                touched.add(p[1]);
            }
            ScreenSort.renameInCache(this, olds, news);
            MediaRepo.scan(this, touched);
            rebuildRows();
            int fail = plan.size() - done.size();
            toast(done.size() + (done.size() > 1 ? " fichiers renommés" : " fichier renommé")
                    + (fail > 0 ? " · " + fail + " impossible(s)" : ""));
        });
    }

    private void createAlbum() {
        askName("Nouveau dossier", "", name -> {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), name);
            if (dir.isDirectory() || dir.mkdirs()) {
                MediaRepo.addEmptyAlbum(this, dir.getAbsolutePath());
                repo.rebuildAlbums(this);
                rebuildRows();
                toast("Dossier créé");
            } else toast("Impossible de créer le dossier");
        });
    }

    // ---- dossiers

    private void albumMenu(View anchor, final MediaRepo.Album a) {
        PopupMenu pm = new PopupMenu(this, anchor);
        final boolean pinned = Pins.is(this, a.path);
        pm.getMenu().add(0, 88, 0, "🔀 Lancer au hasard");
        pm.getMenu().add(0, 4, 0, pinned ? "Désépingler" : "Épingler en haut");
        pm.getMenu().add(0, 77, 0, "♥ Favoris de ce dossier");
        pm.getMenu().add(0, 1, 0, "Renommer");
        pm.getMenu().add(0, 2, 0, "Déplacer");
        pm.getMenu().add(0, 3, 0, "Supprimer");
        pm.getMenu().add(0, 5, 0, "Taille et infos");
        pm.getMenu().add(0, 6, 0, "Masquer (coffre-fort)");
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 88) { playRandom(new ArrayList<>(a.items)); return true; }
            if (it.getItemId() == 77) { openFavorites(a.name, java.util.Collections.singletonList(a.path)); return true; }
            if (it.getItemId() == 5) { showFolderInfo(a); return true; }
            if (it.getItemId() == 6) {
                List<String> one = new ArrayList<>();
                one.add(a.path);
                hideAlbums(one);
                return true;
            }
            if (it.getItemId() == 4) {
                boolean now = Pins.toggle(this, a.path);
                rebuildRows();
                if (now) glm.scrollToPosition(0);
                toast(now ? "« " + a.name + " » épinglé en haut" : "« " + a.name + " » désépinglé");
            }
            else if (it.getItemId() == 1) renameAlbum(a);
            else if (it.getItemId() == 2) moveAlbum(a);
            else {
                selectedAlbums.clear();
                selectedAlbums.add(a.path);
                deleteAlbums();
            }
            return true;
        });
        pm.show();
    }

    // ================================================================== coffre-fort

    /** Masque des photos / vidéos : elles partent dans le coffre-fort (Réglages → Coffre-fort). */
    private void hideMedia(final List<MediaItem> items) {
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Masquer " + items.size() + (items.size() > 1 ? " éléments ?" : " élément ?"))
                .setMessage("Ils disparaissent de la galerie (et des autres galeries) et vont dans le coffre-fort : "
                        + "Réglages → Coffre-fort, avec le code de déverrouillage du téléphone. Vous pourrez les remettre à leur place.")
                .setPositiveButton("Masquer", (d, w) -> {
                    endSelection();
                    doHide(items, null);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** Masque des dossiers entiers (leurs photos et vidéos, sous-dossiers compris). */
    private void hideAlbums(final List<String> dirs) {
        final List<MediaItem> items = mediaIn(dirs);
        if (items.isEmpty()) { toast("Aucune photo ni vidéo à masquer"); return; }
        String what = dirs.size() == 1 ? "« " + new File(dirs.get(0)).getName() + " »" : dirs.size() + " dossiers";
        new AlertDialog.Builder(this)
                .setTitle("Masquer " + what + " ?")
                .setMessage(items.size() + (items.size() > 1 ? " photos et vidéos vont" : " élément va") + " dans le coffre-fort "
                        + "(Réglages → Coffre-fort, avec le code de déverrouillage du téléphone). Le dossier vidé est retiré de la galerie.")
                .setPositiveButton("Masquer", (d, w) -> {
                    endSelection();
                    doHide(items, dirs);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void doHide(final List<MediaItem> items, final List<String> dirs) {
        final int total = items.size();
        final List<MediaItem> done = new ArrayList<>();
        final List<String> paths = new ArrayList<>();
        runWithProgress("Masquage…", total, tick -> {
            int n = 0;
            for (MediaItem m : items) {
                File f = new File(m.path);
                if (Vault.hide(f) != null) {
                    MediaRepo.deleteFromMediaStore(this, m);
                    done.add(m);
                    paths.add(m.path);
                }
                n++;
                if (n % 5 == 0) tick.accept(n);
            }
            tick.accept(n);
            if (dirs != null) for (String d : dirs) FolderMerge.deleteIfEmpty(new File(d));
        }, () -> {
            repo.removed(this, done);
            MediaRepo.scan(this, paths);
            if (dirs != null) for (String d : dirs) if (!new File(d).exists()) Pins.moved(this, d, null);
            rebuildRows();
            toast(done.size() + (done.size() > 1 ? " éléments masqués" : " élément masqué")
                    + (done.size() < total ? " · " + (total - done.size()) + " impossible(s)" : ""));
        });
    }

    /** Taille complète d'un dossier (sous-dossiers compris), nombre de fichiers et espace libre. */
    private void showFolderInfo(final MediaRepo.Album a) {
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(a.name)
                .setMessage("Calcul de la taille…")
                .setPositiveButton("OK", null)
                .show();
        bg.execute(() -> {
            final long[] t = new long[7]; // 0 photos, 1 taille photos, 2 vidéos, 3 taille vidéos, 4 autres, 5 taille autres, 6 sous-dossiers
            walk(new File(a.path), t, true);
            final File root0 = new File(a.path);
            final long free = root0.getUsableSpace(), total = root0.getTotalSpace();
            post(() -> {
                if (!dlg.isShowing()) return;
                long all = t[1] + t[3] + t[5];
                String base = Environment.getExternalStorageDirectory().getAbsolutePath();
                String where = a.path.startsWith(base) ? a.path.substring(base.length()) : a.path;
                dlg.setMessage("Taille totale : " + FileUtil.formatSize(all)
                        + "\n\nPhotos : " + t[0] + "  ·  " + FileUtil.formatSize(t[1])
                        + "\nVidéos : " + t[2] + "  ·  " + FileUtil.formatSize(t[3])
                        + (t[4] > 0 ? "\nAutres fichiers : " + t[4] + "  ·  " + FileUtil.formatSize(t[5]) : "")
                        + (t[6] > 0 ? "\nSous-dossiers : " + t[6] + " (compris dans le total)" : "")
                        + "\n\nEmplacement :\n" + (where.isEmpty() ? "/" : where)
                        + "\n\nStockage du téléphone : " + FileUtil.formatSize(free) + " libres sur " + FileUtil.formatSize(total));
            });
        });
    }

    private static void walk(File dir, long[] t, boolean top) {
        File[] ch = dir.listFiles();
        if (ch == null) return;
        for (File f : ch) {
            if (f.isDirectory()) {
                if (f.getName().startsWith(".Galerie-corbeille")) continue;
                t[6]++;
                walk(f, t, false);
            } else if (FileUtil.isImage(f)) { t[0]++; t[1] += f.length(); }
            else if (FileUtil.isVideo(f)) { t[2]++; t[3] += f.length(); }
            else { t[4]++; t[5] += f.length(); }
        }
    }

    private void renameAlbum(final MediaRepo.Album a) {
        askName("Renommer le dossier", a.name, name -> {
            File src = new File(a.path);
            File dst = new File(src.getParentFile(), name);
            if (dst.exists()) { toast("Ce nom existe déjà"); return; }
            applyFolderMove(src, dst, src.renameTo(dst));
        });
    }

    private void moveAlbum(final MediaRepo.Album a) {
        FolderPicker.show(this, new File(a.path).getParentFile(), dest -> {
            final File src = new File(a.path);
            if (dest.getAbsolutePath().startsWith(src.getAbsolutePath())) { toast("Destination invalide"); return; }
            final File dst = FileUtil.uniqueFile(dest, src.getName());
            runBusy(() -> {
                boolean ok = src.renameTo(dst) || FileUtil.copyThenDelete(src, dst);
                post(() -> applyFolderMove(src, dst, ok));
            });
        });
    }

    private void applyFolderMove(File src, File dst, boolean ok) {
        if (!ok) { toast("Opération impossible"); return; }
        Pins.moved(this, src.getAbsolutePath(), dst.getAbsolutePath());
        List<String> touched = repo.folderChanged(this, src.getAbsolutePath(), dst.getAbsolutePath());
        MediaRepo.scan(this, touched);
        if (openAlbum != null && openAlbum.equals(src.getAbsolutePath())) openAlbum = dst.getAbsolutePath();
        rebuildRows();
        toast("Dossier modifié");
    }

    // ---------------------------------------------------------------- sélection de dossiers

    private void startAlbumSelection(String path) {
        if (selecting) endSelection();
        selecting = true;
        selectingAlbums = true;
        selectedAlbums.clear();
        selectedAlbums.add(path);
        showBar(BAR_SELECT);
        updateSelCount();
        adapter.notifyDataSetChanged();
        rv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void toggleAlbum(String path, int pos) {
        if (!selectedAlbums.remove(path)) selectedAlbums.add(path);
        if (selectedAlbums.isEmpty()) {
            // pendant une recherche, ou s'il reste des photos cochées, on garde la sélection
            if (searchBar.getVisibility() == View.VISIBLE || !selected.isEmpty()) {
                updateSelCount();
                adapter.notifyItemChanged(pos);
                return;
            }
            endSelection();
            return;
        }
        updateSelCount();
        adapter.notifyItemChanged(pos);
    }

    private void albumSelectionMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        boolean allPinned = true;
        for (String p : selectedAlbums) if (!Pins.is(this, p)) { allPinned = false; break; }
        final boolean unpin = allPinned;
        pm.getMenu().add(0, 1, 0, unpin ? "Désépingler" : "Épingler en haut");
        pm.getMenu().add(0, 2, 0, "Tout sélectionner");
        if (selectedAlbums.size() > 1) pm.getMenu().add(0, 3, 0, "Fusionner les dossiers…");
        pm.getMenu().add(0, 4, 0, "Masquer (coffre-fort)");
        pm.getMenu().add(0, 5, 0, "Renommer avec des mots-clés…");
        if (selectedAlbums.size() == 1) {
            pm.getMenu().add(0, 6, 0, "Trier ce dossier par pseudo (lire les images)…");
            pm.getMenu().add(0, 7, 0, "Dossiers selon le pseudo (nom des fichiers)…");
        }
        pm.getMenu().add(0, 8, 0, "Renommer en « dossier (00001) »…");
        pm.getMenu().add(0, 21, 0, openGroup == null ? "📁 Mettre dans un album…"
                : AlbumGroups.multi(this) ? "📁 Ajouter aussi à un autre album…" : "📁 Déplacer vers un autre album…");
        if (openGroup != null) pm.getMenu().add(0, 22, 0, "Retirer de l'album « " + openGroup + " »");
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 21 || it.getItemId() == 22) {
                List<String> dirs = new ArrayList<>(selectedAlbums);
                endSelection();
                if (it.getItemId() == 21) putInGroup(dirs);
                else { AlbumGroups.removeFrom(this, openGroup, dirs); rebuildRows(); toast("Retiré de l'album"); }
                return true;
            }
            if (it.getItemId() == 8) {
                List<String> dirs = new ArrayList<>(selectedAlbums);
                endSelection();
                renameNumbered(dirs);
                return true;
            }
            if (it.getItemId() == 7) {
                String dir = selectedAlbums.iterator().next();
                endSelection();
                sortFolderByName(dir);
                return true;
            }
            if (it.getItemId() == 6) {
                String dir = selectedAlbums.iterator().next();
                endSelection();
                sortFolderByPseudo(dir);
                return true;
            }
            if (it.getItemId() == 5) {
                List<MediaItem> items = selectionUnion();
                if (items.isEmpty()) { toast("Aucune photo ni vidéo dans ces dossiers"); return true; }
                KeywordRename.show(this, items, this::doBatchRename);
                return true;
            }
            if (it.getItemId() == 3) { mergeAlbums(); return true; }
            if (it.getItemId() == 4) {
                if (selected.isEmpty()) hideAlbums(new ArrayList<>(selectedAlbums));
                else hideMedia(selectionUnion()); // dossiers + photos cochées
                return true;
            }
            if (it.getItemId() == 1) {
                for (String p : selectedAlbums) {
                    if (Pins.is(this, p) == unpin) Pins.toggle(this, p);
                }
                toast(unpin ? "Désépinglé" : "Épinglé en haut");
                endSelection();
                rebuildRows();
                if (!unpin) glm.scrollToPosition(0);
            } else {
                if (openAlbum != null) {
                    for (Row r : rows) if (r.media != null) selected.add(r.media); // dossier ouvert : toutes ses photos
                } else {
                    for (Row r : rows) if (r.album != null && r.group == null) selectedAlbums.add(r.album.path);
                }
                updateSelCount();
                adapter.notifyDataSetChanged();
            }
            return true;
        });
        pm.show();
    }

    /** Sélection complète : photos / vidéos des dossiers cochés + photos cochées à l'intérieur d'autres dossiers. */
    private List<MediaItem> selectionUnion() {
        java.util.LinkedHashSet<MediaItem> all = new java.util.LinkedHashSet<>(mediaIn(new ArrayList<>(selectedAlbums)));
        all.addAll(selected);
        return new ArrayList<>(all);
    }

    /** Médias contenus dans les dossiers choisis (sous-dossiers compris), sans doublon. */
    private List<MediaItem> mediaIn(List<String> dirs) {
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem m : repo.all) {
            for (String d : dirs) if (m.path.startsWith(d + "/")) { out.add(m); break; }
        }
        return out;
    }

    private void deleteAlbums() {
        final List<String> dirs = new ArrayList<>(selectedAlbums);
        if (dirs.isEmpty()) return;
        final int nMedia = mediaIn(dirs).size();
        final String what = dirs.size() > 1 ? dirs.size() + " dossiers" : "ce dossier";
        final int[] choice = {0};
        new AlertDialog.Builder(this)
                .setTitle("Supprimer " + what + " ?")
                .setSingleChoiceItems(new String[]{
                        "Supprimer aussi les " + nMedia + " photos et vidéos (corbeille 30 jours)",
                        "Garder les photos et vidéos : les mettre dans un autre dossier"
                }, 0, (d, w) -> choice[0] = w)
                .setPositiveButton("Continuer", (d, w) -> {
                    if (choice[0] == 0) deleteAlbumsWithFiles(dirs);
                    else chooseKeepFolder(dirs);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** Fenêtre de progression réelle : « Suppression… 120 / 5235 » ; la tâche tourne hors du fil principal. */
    private void runWithProgress(final String title, final int total,
                                 final java.util.function.Consumer<java.util.function.IntConsumer> work,
                                 final Runnable after) {
        final TextView msg = new TextView(this);
        msg.setTextColor(Ui.TEXT);
        msg.setTextSize(15);
        msg.setText(title + " 0 / " + total);
        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(Math.max(1, total));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(8));
        box.addView(msg);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.setMargins(0, dp(12), 0, 0);
        box.addView(bar, bl);
        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(false).show();
        bg.execute(() -> {
            try {
                work.accept(done -> post(() -> {
                    bar.setProgress(done);
                    msg.setText(title + " " + done + " / " + total);
                }));
            } catch (Throwable t) {
                post(() -> toast("Erreur : " + t));
            }
            post(() -> {
                try { dlg.dismiss(); } catch (Throwable ignored) { }
                if (after != null) after.run();
            });
        });
    }

    /** Fusionne les dossiers sélectionnés dans celui que l'on choisit (son nom est gardé). */
    private void mergeAlbums() {
        final List<String> dirs = new ArrayList<>(selectedAlbums);
        if (dirs.size() < 2) { toast("Sélectionnez au moins 2 dossiers"); return; }
        List<MediaRepo.Album> albums = new ArrayList<>();
        for (String d : dirs) {
            MediaRepo.Album a = repo.album(d);
            if (a != null) albums.add(a);
        }
        if (albums.size() < 2) { toast("Sélectionnez au moins 2 dossiers"); return; }
        MergeDialog.show(this, thumbs, albums, (target, newName) -> doMerge(dirs, target, newName));
    }

    private void doMerge(final List<String> dirs, final String target) { doMerge(dirs, target, null); }

    private void doMerge(final List<String> dirs, final String target, final String newName) {
        endSelection();
        int cnt = 0;
        for (String d : dirs) {
            if (d.equals(target)) continue;
            File[] ch = new File(d).listFiles();
            if (ch != null) cnt += ch.length;
        }
        final List<String[]> moved = new ArrayList<>();
        runWithProgress("Fusion…", cnt, tick -> moved.addAll(FolderMerge.moveContents(dirs, target, tick)), () -> {
            FolderMerge.applyToRepo(this, repo, moved, dirs, target);
            String finalPath = target;
            boolean renameFailed = false;
            if (newName != null) {
                String np = FolderMerge.renameFolder(this, repo, target, newName);
                if (np != null) finalPath = np; else renameFailed = true;
            }
            if (openAlbum != null && dirs.contains(openAlbum)) openAlbum = finalPath;
            rebuildRows();
            toast("Fusion faite · " + moved.size() + " éléments dans « " + new File(finalPath).getName() + " »"
                    + (renameFailed ? " (renommage impossible)" : ""));
        });
    }

    private void deleteAlbumsWithFiles(final List<String> dirs) {
        final List<MediaItem> items = mediaIn(dirs);
        endSelection();
        runWithProgress("Suppression…", items.size(), tick -> {
            int i = 0;
            for (MediaItem m : items) {
                File f = new File(m.path);
                if (Trash.moveToTrash(f) || !f.exists()) MediaRepo.deleteFromMediaStore(this, m);
                i++;
                if (i % 10 == 0 || i == items.size()) tick.accept(i);
            }
            for (String d : dirs) FileUtil.deleteRecursive(new File(d));
        }, () -> {
            List<String> touched = new ArrayList<>();
            for (String d : dirs) {
                Pins.moved(this, d, null);
                touched.addAll(repo.folderChanged(this, d, null));
                if (d.equals(openAlbum)) openAlbum = null;
            }
            MediaRepo.scan(this, touched);
            rebuildRows();
            toast(dirs.size() + (dirs.size() > 1 ? " dossiers supprimés" : " dossier supprimé") + " · photos et vidéos à la corbeille");
        });
    }

    private void chooseKeepFolder(final List<String> dirs) {
        File start = new File(dirs.get(0)).getParentFile();
        FolderPicker.show(this, start, "Où mettre les photos et vidéos ?", dest -> {
            String dp = dest.getAbsolutePath();
            for (String d : dirs) {
                if (dp.equals(d) || dp.startsWith(d + "/")) {
                    toast("Choisissez un dossier qui ne sera pas supprimé");
                    return;
                }
            }
            deleteAlbumsKeepFiles(dirs, dest);
        });
    }

    /** Déplace les médias vers dest, puis supprime les dossiers devenus vides (ceux qui gardent d'autres fichiers restent). */
    private void deleteAlbumsKeepFiles(final List<String> dirs, final File dest) {
        final List<MediaItem> items = mediaIn(dirs);
        endSelection();
        final List<MediaItem> moved = new ArrayList<>();
        final List<String> newPaths = new ArrayList<>();
        final List<String> oldPaths = new ArrayList<>();
        final List<String> removedDirs = new ArrayList<>();
        final int[] failed = {0};
        final int[] kept = {0};
        runWithProgress("Déplacement…", items.size(), tick -> {
            int i = 0;
            for (MediaItem m : items) {
                File src = new File(m.path);
                File dst = FileUtil.uniqueFile(dest, src.getName());
                if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst)) {
                    moved.add(m);
                    oldPaths.add(m.path);
                    newPaths.add(dst.getAbsolutePath());
                } else failed[0]++;
                i++;
                if (i % 10 == 0 || i == items.size()) tick.accept(i);
            }
            for (String d : dirs) {
                File f = new File(d);
                if (deleteEmptyDirs(f) || !f.exists()) removedDirs.add(d); else kept[0]++;
            }
        }, () -> {
            for (int i = 0; i < moved.size(); i++) {
                thumbs.forget(oldPaths.get(i));
                repo.moved(moved.get(i), newPaths.get(i));
            }
            for (String d : removedDirs) {
                Pins.moved(this, d, null);
                if (d.equals(openAlbum)) openAlbum = null;
            }
            repo.rebuildAlbums(this);
            List<String> touched = new ArrayList<>(oldPaths);
            touched.addAll(newPaths);
            MediaRepo.scan(this, touched);
            rebuildRows();
            String msg = moved.size() + " photos et vidéos mises dans « " + dest.getName() + " »";
            if (!removedDirs.isEmpty()) msg += " · " + removedDirs.size() + (removedDirs.size() > 1 ? " dossiers supprimés" : " dossier supprimé");
            if (kept[0] > 0) msg += " · " + kept[0] + " gardé(s) : ils contiennent d'autres fichiers";
            if (failed[0] > 0) msg += " · " + failed[0] + " impossible(s) à déplacer";
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        });
    }

    /** Supprime le dossier s'il ne contient plus que des dossiers vides (et un éventuel .nomedia). */
    private static boolean deleteEmptyDirs(File d) {
        if (!d.isDirectory()) return false;
        File[] ch = d.listFiles();
        boolean empty = true;
        if (ch != null) for (File c : ch) {
            if (c.isDirectory()) { if (!deleteEmptyDirs(c)) empty = false; }
            else if (c.getName().equals(".nomedia")) { if (!c.delete()) empty = false; }
            else empty = false;
        }
        return empty && d.delete();
    }

    private void moveAlbums() {
        final List<String> dirs = new ArrayList<>(selectedAlbums);
        if (dirs.isEmpty()) return;
        FolderPicker.show(this, new File(dirs.get(0)).getParentFile(), "Déplacer les dossiers vers…", dest -> {
            final String dp = dest.getAbsolutePath();
            for (String d : dirs) {
                if (dp.equals(d) || dp.startsWith(d + "/")) { toast("Destination invalide"); return; }
            }
            endSelection();
            runBusy(() -> {
                final List<String[]> done = new ArrayList<>();
                for (String d : dirs) {
                    File src = new File(d);
                    if (dest.equals(src.getParentFile())) continue;
                    File dst = FileUtil.uniqueFile(dest, src.getName());
                    if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst)) done.add(new String[]{d, dst.getAbsolutePath()});
                }
                post(() -> {
                    List<String> touched = new ArrayList<>();
                    for (String[] p : done) {
                        Pins.moved(this, p[0], p[1]);
                        touched.addAll(repo.folderChanged(this, p[0], p[1]));
                    }
                    MediaRepo.scan(this, touched);
                    rebuildRows();
                    toast(done.size() + (done.size() > 1 ? " dossiers déplacés" : " dossier déplacé"));
                });
            });
        });
    }

    private void deleteAlbum(final MediaRepo.Album a) {
        new AlertDialog.Builder(this)
                .setTitle("Supprimer le dossier ?")
                .setMessage("Les photos et vidéos de « " + a.name + " » (sous-dossiers compris) vont à la corbeille pendant 30 jours ; le dossier est supprimé.")
                .setPositiveButton("Supprimer", (d, w) -> {
                    final String path = a.path;
                    final List<MediaItem> items = new ArrayList<>();
                    for (MediaItem m : repo.all) if (m.path.startsWith(path + "/")) items.add(m);
                    runBusy(() -> {
                        for (MediaItem m : items) {
                            File f = new File(m.path);
                            if (Trash.moveToTrash(f) || !f.exists()) MediaRepo.deleteFromMediaStore(this, m);
                        }
                        FileUtil.deleteRecursive(new File(path)); // ce qui reste (fichiers non médias, dossiers vides)
                        post(() -> {
                            Pins.moved(this, path, null);
                            List<String> touched = repo.folderChanged(this, path, null);
                            MediaRepo.scan(this, touched);
                            if (path.equals(openAlbum)) openAlbum = null;
                            rebuildRows();
                            toast("Dossier supprimé · contenu à la corbeille");
                        });
                    });
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    // ================================================================== dossiers à 1 seul média

    /** Liste les dossiers qui ne contiennent qu'un média et propose de tous les réunir dans un même dossier. */
    /** Choix du seuil : dossiers de 1, 2, 3 ou 4 médias (ou moins). */
    private void regroupSingles() {
        final String[] labels = new String[10];   // 1 à 10 médias
        labels[0] = "1 seul média";
        for (int k = 2; k <= 10; k++) labels[k - 1] = k + " médias ou moins";
        int last = prefs().getInt("regroup_max", 1);
        new AlertDialog.Builder(this)
                .setTitle("Regrouper les petits dossiers")
                .setSingleChoiceItems(labels, Math.max(0, Math.min(9, last - 1)), (d, w) -> {
                    d.dismiss();
                    prefs().edit().putInt("regroup_max", w + 1).apply();
                    regroupSmall(w + 1);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void regroupSmall(final int max) {
        final File diversDir = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "Divers");
        final List<MediaRepo.Album> singles = new ArrayList<>();
        for (MediaRepo.Album al : repo.albums) {
            if (al.items.isEmpty() || al.items.size() > max || al.path.contains("/.Galerie-coffre")) continue;
            if (Pins.is(this, al.path)) continue;                         // épinglés : jamais
            if (isAppFolder(al.path, al.name)) continue;                  // Camera, WhatsApp, Screenshots… : jamais
            if (al.path.equals(diversDir.getAbsolutePath())) continue;    // le dossier Divers lui-même
            singles.add(al);
        }
        if (singles.isEmpty()) { toast("Aucun dossier de " + max + (max > 1 ? " médias ou moins" : " média")); return; }
        Collections.sort(singles, (x, y) -> x.name.compareToIgnoreCase(y.name));
        final Set<String> off = new HashSet<>();
        final String[] targetPath = { null }; // null = nouveau dossier dans Images

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), 0);
        TextView expl = new TextView(this);
        expl.setText((max == 1 ? "Ces dossiers n'ont qu'une photo ou vidéo." : "Ces dossiers ont " + max + " médias ou moins.")
                + " Les cochés seront vidés dans un seul dossier, puis supprimés s'ils sont vides. Épinglés et dossiers d'applis (Camera, WhatsApp, Screenshots…) ne sont jamais proposés.");
        expl.setTextColor(Ui.MUTED);
        expl.setTextSize(13);
        box.addView(expl);

        TextView tl = new TextView(this);
        tl.setText("Dossier de destination");
        tl.setTextColor(Ui.TEXT);
        tl.setTextSize(14);
        tl.setTypeface(null, android.graphics.Typeface.BOLD);
        tl.setPadding(0, dp(10), 0, 0);
        box.addView(tl);
        LinearLayout trow = new LinearLayout(this);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setText("Divers");
        name.setSelectAllOnFocus(true);
        trow.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView pickBtn = new TextView(this);
        pickBtn.setText("📁 Existant…");
        pickBtn.setTextColor(Ui.ACCENT);
        pickBtn.setTextSize(14);
        pickBtn.setPadding(dp(10), dp(10), 0, dp(10));
        trow.addView(pickBtn);
        box.addView(trow);
        final TextView where = new TextView(this);
        where.setTextColor(Ui.MUTED);
        where.setTextSize(12);
        box.addView(where);
        final File pictures = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES);
        final Runnable showWhere = () -> where.setText(targetPath[0] != null
                ? "Dans le dossier existant : " + targetPath[0].replace(android.os.Environment.getExternalStorageDirectory().getAbsolutePath() + "/", "")
                : "Nouveau dossier (ou existant du même nom) dans " + pictures.getName() + "/");
        showWhere.run();
        name.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                if (targetPath[0] != null && !s.toString().equals(new File(targetPath[0]).getName())) { targetPath[0] = null; showWhere.run(); }
            }
        });

        // 🔍 chercher un dossier dans la liste
        final List<MediaRepo.Album> shown = new ArrayList<>(singles);
        final EditText find = new EditText(this);
        find.setSingleLine(true);
        find.setHint("🔍  Chercher un dossier…");
        find.setTextSize(14);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
        fl.topMargin = dp(8);
        box.addView(find, fl);
        final TextView all = new TextView(this);
        all.setTextColor(Ui.ACCENT);
        all.setTextSize(14);
        all.setPadding(0, dp(8), 0, dp(6));
        box.addView(all);
        // liste défilante : seules les lignes visibles sont fabriquées (des milliers de dossiers sans bloquer)
        final Runnable[] update = new Runnable[1];
        final androidx.recyclerview.widget.RecyclerView rv = new androidx.recyclerview.widget.RecyclerView(this);
        rv.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this));
        rv.setItemAnimator(null);
        final androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder> ad =
                new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            @Override public int getItemCount() { return shown.size(); }
            @Override public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(android.view.ViewGroup parent, int type) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, dp(4));
                TextView cb = new TextView(MainActivity.this);
                cb.setTextSize(22);
                cb.setGravity(Gravity.CENTER);
                row.addView(cb, new LinearLayout.LayoutParams(dp(36), dp(44)));
                ImageView iv = new ImageView(MainActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.rect(MainActivity.this, Ui.CARD, 8));
                iv.setClipToOutline(true);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(44), dp(44));
                ip.setMargins(dp(4), 0, dp(10), 0);
                row.addView(iv, ip);
                TextView nm = new TextView(MainActivity.this);
                nm.setTextColor(Ui.TEXT);
                nm.setTextSize(15);
                nm.setSingleLine(true);
                nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                row.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
                row.setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, -2));
                return new androidx.recyclerview.widget.RecyclerView.ViewHolder(row) { };
            }
            @Override public void onBindViewHolder(androidx.recyclerview.widget.RecyclerView.ViewHolder hd, int pos) {
                final MediaRepo.Album al = shown.get(pos);
                LinearLayout row = (LinearLayout) hd.itemView;
                TextView cb = (TextView) row.getChildAt(0);
                ImageView iv = (ImageView) row.getChildAt(1);
                TextView nm = (TextView) row.getChildAt(2);
                boolean c = !off.contains(al.path);
                cb.setText(c ? "☑" : "☐");
                cb.setTextColor(c ? Ui.ACCENT : Ui.MUTED);
                nm.setText(al.name + "  ·  " + al.items.size());
                iv.setImageDrawable(null);
                if (al.cover() != null) thumbs.load(al.cover(), iv);
                row.setOnClickListener(v -> {
                    if (!off.remove(al.path)) off.add(al.path);
                    notifyItemChanged(hd.getAdapterPosition());
                    update[0].run();
                });
                iv.setOnClickListener(v -> {           // miniature = voir les médias du dossier
                    ArrayList<String> ps = new ArrayList<>();
                    for (MediaItem x : al.items) ps.add(x.path);
                    ViewerActivity.sPaths = ps;
                    Intent it = new Intent(MainActivity.this, ViewerActivity.class);
                    it.putExtra("index", 0);
                    it.putExtra("random", false);
                    startActivity(it);
                });
            }
        };
        rv.setAdapter(ad);
        find.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence q, int a, int b, int c) {}
            public void onTextChanged(CharSequence q, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable e) {
                String q = ScreenSort.fold(e.toString().trim());
                shown.clear();
                for (MediaRepo.Album al : singles) if (q.isEmpty() || ScreenSort.fold(al.name).contains(q)) shown.add(al);
                ad.notifyDataSetChanged();
                if (update[0] != null) update[0].run();
            }
        });
        box.addView(rv, new LinearLayout.LayoutParams(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.42f)));

        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle((max == 1 ? "Dossiers à 1 seul média (" : "Dossiers de " + max + " médias ou moins (") + singles.size() + ")")
                .setView(box)
                .setPositiveButton("Regrouper", null)
                .setNegativeButton("Annuler", null)
                .create();
        update[0] = () -> {
            int on = singles.size() - off.size();
            boolean anyOn = false;
            for (MediaRepo.Album al : shown) if (!off.contains(al.path)) { anyOn = true; break; }
            String scope = shown.size() == singles.size() ? "" : " (" + shown.size() + " trouvés)";
            all.setText((anyOn ? "Tout décocher" : "Tout cocher") + scope + "  ·  " + on + " / " + singles.size() + " cochés");
            if (d.getButton(AlertDialog.BUTTON_POSITIVE) != null)
                d.getButton(AlertDialog.BUTTON_POSITIVE).setText("Regrouper " + on);
        };
        all.setOnClickListener(v -> {
            boolean anyOn = false;
            for (MediaRepo.Album al : shown) if (!off.contains(al.path)) { anyOn = true; break; }
            for (MediaRepo.Album al : shown) { if (anyOn) off.add(al.path); else off.remove(al.path); }   // seulement ceux affichés
            ad.notifyDataSetChanged();
            update[0].run();
        });
        pickBtn.setOnClickListener(v -> FolderPicker.show(this, pictures, "Regrouper dans…", dir -> {
            targetPath[0] = dir.getAbsolutePath();
            name.setText(dir.getName());
            showWhere.run();
        }));
        d.setOnShowListener(x -> {
            update[0].run();
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String n = name.getText().toString().trim();
                String target = targetPath[0] != null ? targetPath[0] : new File(pictures, n).getAbsolutePath();
                if (targetPath[0] == null && !FileUtil.isValidName(n)) { toast("Nom de dossier invalide"); return; }
                List<MediaRepo.Album> work = new ArrayList<>();
                for (MediaRepo.Album al : singles) if (!off.contains(al.path) && !al.path.equals(target)) work.add(al);
                if (work.isEmpty()) { toast("Aucun dossier coché"); return; }
                d.dismiss();
                doRegroupSingles(work, target);
            });
        });
        d.show();
    }

    private void doRegroupSingles(final List<MediaRepo.Album> work, final String target) {
        final List<String[]> moved = new ArrayList<>();
        final List<String> sources = new ArrayList<>();
        for (MediaRepo.Album al : work) sources.add(al.path);
        runWithProgress("Regroupement…", work.size(), tick -> {
            File t = new File(target);
            if (!t.isDirectory()) t.mkdirs();
            int i = 0;
            for (MediaRepo.Album al : work) {
                for (MediaItem m : new ArrayList<>(al.items)) {   // tous les médias du dossier
                    File src = new File(m.path);
                    if (src.exists()) {
                        File dst = FileUtil.uniqueFile(t, src.getName());
                        if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst))
                            moved.add(new String[]{src.getAbsolutePath(), dst.getAbsolutePath()});
                    }
                }
                FolderMerge.deleteIfEmpty(new File(al.path)); // seulement s'il ne reste rien d'autre dedans
                i++;
                if (i % 5 == 0 || i == work.size()) tick.accept(i);
            }
            Regroup.record(getApplicationContext(), moved); // pour pouvoir tout remettre en dossiers plus tard
            List<String> o = new ArrayList<>(), n = new ArrayList<>();
            for (String[] p : moved) { o.add(p[0]); n.add(p[1]); }
            if (!o.isEmpty()) ScreenSort.renameInCache(getApplicationContext(), o, n);   // analyses et pseudos lus suivent les fichiers
        }, () -> {
            FolderMerge.applyToRepo(this, repo, moved, sources, target);
            MediaRepo.markRecentDest(this, target);
            rebuildRows();
            toast(moved.size() + (moved.size() > 1 ? " médias regroupés" : " média regroupé") + " dans « " + new File(target).getName() + " »");
            if (moved.isEmpty()) return;
            new AlertDialog.Builder(this)
                    .setTitle("Créer des dossiers selon le pseudo ?")
                    .setMessage("« Nom des fichiers » : amine_72847282.mp4 → dossier « amine » (photos et vidéos, mots-clés ignorés).\n« Lire les images » : le pseudo écrit sur les captures.\nVous vérifiez avant tout déplacement.")
                    .setPositiveButton("Nom des fichiers", (dd, w) -> sortFolderByName(target))
                    .setNeutralButton("Lire les images", (dd, w) -> sortFolderByPseudo(target))
                    .setNegativeButton("Plus tard", null)
                    .show();
        });
    }

    private void restoreRegroup() {
        final int n = Regroup.pending(this);
        if (n == 0) { toast("Aucun média regroupé à remettre"); return; }
        new AlertDialog.Builder(this)
                .setTitle("Remettre " + n + (n > 1 ? " médias" : " média") + " en dossiers ?")
                .setMessage("Chaque média retourne dans le dossier où il était avant le regroupement. Les dossiers supprimés sont recréés.")
                .setPositiveButton("Remettre", (dd, w) -> {
                    final List<String[]> back = new ArrayList<>();
                    runWithProgress("Retour dans les dossiers…", n, tick -> back.addAll(Regroup.restore(getApplicationContext(), tick)), () -> {
                        FolderMerge.applyToRepo(this, repo, back, new ArrayList<>(), "");
                        rebuildRows();
                        toast(back.size() + (back.size() > 1 ? " médias remis" : " média remis") + " dans leurs dossiers");
                    });
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static String noAt(String n) { return n.replaceAll("^[@\\s]+", ""); }

    /** Nom de dossier propre : sans @ devant ni « (1) » / « [2] ». */
    private static String cleanFolder(String n) {
        String s = noAt(n).replaceAll("\\s*[(\\[]\\d+[)\\]]", "").trim();
        // « ahatik_amine6273 » → « amine6273 » ; « ahatik__amine » → « _amine » ; les chiffres du pseudo sont gardés
        String st = ScreenSort.stripAppPrefix(s);
        return st.isEmpty() ? s : st.trim();
    }

    /** Nom de fichier propre : sans @ ni préfixe d'appli (« ahatik_lea_12.jpg » → « lea_12.jpg »). Inchangé si rien ne reste. */
    private static String cleanFile(String n) {
        int dot = n.lastIndexOf('.');
        String base = dot > 0 ? n.substring(0, dot) : n, ext = dot > 0 ? n.substring(dot) : "";
        String b = ScreenSort.stripAppPrefix(noAt(base));
        if (b.isEmpty() || b.startsWith(".")) return n;
        return b + ext;
    }

    /** Enlève le @ au début des noms de dossiers ET de fichiers (« @amine_12.jpg » → « amine_12.jpg »). */
    private void stripAtFolders() {
        final List<MediaRepo.Album> at = new ArrayList<>();
        for (MediaRepo.Album al : repo.albums) {
            if (al.path.contains("/.Galerie-coffre")) continue;
            if (isAppFolder(al.path, al.name) || Pins.is(this, al.path)) continue;   // Camera, WhatsApp…, épinglés : jamais
            String cf = cleanFolder(al.name);
            if (!cf.isEmpty() && !cf.equals(al.name)) at.add(al);
        }
        final List<MediaItem> files = new ArrayList<>();
        for (MediaItem m : repo.all) {
            if (m.path.contains("/.Galerie-coffre")) continue;
            String n = new File(m.path).getName();
            if (!cleanFile(n).equals(n)) files.add(m);
        }
        if (at.isEmpty() && files.isEmpty()) { toast("Rien à corriger : aucun @, « (1) » ni « ahatik_ »"); return; }
        StringBuilder ex = new StringBuilder();
        if (!at.isEmpty()) {
            ex.append(at.size()).append(at.size() > 1 ? " dossiers" : " dossier").append(" :\n");
            for (int i = 0; i < at.size() && i < 5; i++) ex.append(at.get(i).name).append("  →  ").append(cleanFolder(at.get(i).name)).append('\n');
            if (at.size() > 5) ex.append("…\n");
        }
        if (!files.isEmpty()) {
            ex.append(ex.length() > 0 ? "\n" : "").append(files.size()).append(files.size() > 1 ? " fichiers" : " fichier").append(" :\n");
            for (int i = 0; i < files.size() && i < 5; i++) {
                String n = new File(files.get(i).path).getName();
                ex.append(n).append("  →  ").append(cleanFile(n)).append('\n');
            }
            if (files.size() > 5) ex.append("…\n");
        }
        ex.append("\nSi le nom est déjà pris : _1, _2… (dossier : contenu réuni).");
        new AlertDialog.Builder(this)
                .setTitle("Nettoyer les noms ?")
                .setMessage(ex.toString().trim())
                .setPositiveButton("Enlever", (d, w) -> doStripAt(at, files))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void stripAppPrefixFiles() {
        final List<MediaItem> files = new ArrayList<>();
        for (MediaItem m : repo.all) {
            if (m.path.contains("/.Galerie-coffre")) continue;
            String n = new File(m.path).getName();
            int dot = n.lastIndexOf('.');
            String base = dot > 0 ? n.substring(0, dot) : n;
            String b = ScreenSort.stripAppPrefix(base);
            if (!b.equals(base) && !b.isEmpty() && !b.startsWith(".")) files.add(m);
        }
        if (files.isEmpty()) { toast("Aucun fichier ne commence par « ahatik_ »"); return; }
        StringBuilder ex = new StringBuilder();
        for (int i = 0; i < files.size() && i < 6; i++) {
            String n = new File(files.get(i).path).getName();
            ex.append(n).append("\n   →  ").append(cleanFile(n)).append('\n');
        }
        if (files.size() > 6) ex.append("…\n");
        new AlertDialog.Builder(this)
                .setTitle("Renommer " + files.size() + (files.size() > 1 ? " fichiers ?" : " fichier ?"))
                .setMessage(ex.toString().trim())
                .setPositiveButton("Renommer", (d, w) -> doStripAt(new ArrayList<>(), files))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void doStripAt(final List<MediaRepo.Album> at, final List<MediaItem> files) {
        final List<String[]> moved = new ArrayList<>();
        final List<String[]> renamed = new ArrayList<>();
        final List<String> olds = new ArrayList<>(), news = new ArrayList<>();
        final List<String> sources = new ArrayList<>();
        for (MediaRepo.Album al : at) sources.add(al.path);
        runWithProgress("Nettoyage des noms…", files.size() + at.size(), tick -> {
            int i = 0;
            // 1) fichiers (dans leurs dossiers actuels)
            for (MediaItem m : files) {
                File src = new File(m.path);
                File parent = src.getParentFile();
                if (parent != null && src.exists()) {
                    File dst = FileUtil.uniqueFile(parent, cleanFile(src.getName()));
                    if (src.renameTo(dst)) {
                        moved.add(new String[]{src.getAbsolutePath(), dst.getAbsolutePath()});
                        olds.add(src.getAbsolutePath());
                        news.add(dst.getAbsolutePath());
                    }
                }
                i++;
                if (i % 20 == 0) tick.accept(i);
            }
            if (!olds.isEmpty()) ScreenSort.renameInCache(getApplicationContext(), olds, news);
            // 2) dossiers
            for (MediaRepo.Album al : at) {
                File src = new File(al.path);
                File parent = src.getParentFile();
                String nn = cleanFolder(al.name);
                if (parent != null && !nn.isEmpty()) {
                    File dst = new File(parent, nn);
                    if (!dst.exists() && src.renameTo(dst)) {
                        String[] p = {src.getAbsolutePath(), dst.getAbsolutePath()};
                        moved.add(p);
                        renamed.add(p);
                    } else if (dst.isDirectory()) {     // « amine » existe déjà : on réunit
                        List<String> one = new ArrayList<>();
                        one.add(src.getAbsolutePath());
                        moved.addAll(FolderMerge.moveContents(one, dst.getAbsolutePath(), null));
                    }
                }
                i++;
                tick.accept(i);
            }
        }, () -> {
            for (int k = 0; k < olds.size(); k++) Favorites.rename(olds.get(k), news.get(k));
            for (String[] p : renamed) Pins.moved(this, p[0], p[1]);
            FolderMerge.applyToRepo(this, repo, moved, sources, "");
            rebuildRows();
            toast("@ enlevé · " + olds.size() + " fichier(s), " + at.size() + " dossier(s)");
        });
    }

    /** Renomme les médias de ces dossiers en « nomDuDossier (00001).ext » (déjà au format : gardés). */
    private void renameNumbered(final List<String> dirs) {
        final List<String[]> plan = new ArrayList<>();
        for (String d : dirs) {
            MediaRepo.Album al = null;
            for (MediaRepo.Album a : repo.albums) if (a.path.equals(d)) { al = a; break; }
            if (al == null) continue;
            String pseudo = cleanFolder(al.name);
            plan.addAll(PseudoRename.planFolder(new File(d), pseudo, al.items, KeywordRename.words(this)));
        }
        if (plan.isEmpty()) { toast("Tout est déjà au format « dossier (00001) »"); return; }
        StringBuilder ex = new StringBuilder();
        for (int i = 0; i < plan.size() && i < 6; i++)
            ex.append(new File(plan.get(i)[0]).getName()).append("\n   →  ").append(new File(plan.get(i)[1]).getName()).append('\n');
        if (plan.size() > 6) ex.append("…\n");
        ex.append("\nVos mots-clés sont gardés après le numéro. Les fichiers déjà au bon format gardent leur numéro. Du plus ancien (00001) au plus récent.");
        new AlertDialog.Builder(this)
                .setTitle("Renommer " + plan.size() + (plan.size() > 1 ? " fichiers ?" : " fichier ?"))
                .setMessage(ex.toString())
                .setPositiveButton("Renommer", (dd, w) -> {
                    final List<String[]> done = new ArrayList<>();
                    runWithProgress("Renommage…", plan.size(), tick -> {
                        PseudoRename.saveLast(getApplicationContext(), plan);   // d'abord : annulable même si l'appli se ferme au milieu
                        done.addAll(PseudoRename.apply(plan, tick));
                        List<String> o = new ArrayList<>(), n = new ArrayList<>();
                        for (String[] p : done) { o.add(p[0]); n.add(p[1]); }
                        if (!o.isEmpty()) ScreenSort.renameInCache(getApplicationContext(), o, n);
                    }, () -> {
                        for (String[] p : done) Favorites.rename(p[0], p[1]);
                        FolderMerge.applyToRepo(this, repo, done, new ArrayList<>(), "");
                        rebuildRows();
                        toast(done.size() + (done.size() > 1 ? " fichiers renommés" : " fichier renommé")
                                + (done.size() < plan.size() ? " · " + (plan.size() - done.size()) + " impossible(s)" : ""));
                    });
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static final String[] APP_EXACT = {"camera", "dcim", "download", "downloads", "pictures", "movies", "bluetooth",
            "documents", "music", "recordings", "images", "image", "video", "videos", "photos", "photo", "divers", "once",
            "restored", "edited", "saved", "raw", "line", "imo", "wallpapers", "stickers", "gifs", "audio", "vsco", "lightroom"};
    private static final String[] APP_CONTAINS = {"downall", "whatsapp", "instagram", "snap", "telegram", "facebook", "messenger",
            "tiktok", "twitter", "screenshot", "screenrecord", "capture", "pinterest", "reddit", "discord", "wechat", "youtube",
            "capcut", "inshot", "picsart", "snaptik", "ssstik", "savefrom", "y2mate", "galerie-coffre"};

    /** Dossier d'appli / système (pas un pseudo) : jamais renommé en masse. */
    static boolean isAppFolder(String path, String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT).trim();
        if (n.startsWith("screen") || path.contains("/Android/")) return true;
        for (String x : APP_EXACT) if (n.equals(x)) return true;
        for (String x : APP_CONTAINS) if (n.contains(x)) return true;
        return false;
    }

    /** Tous les dossiers de pseudos : médias renommés « dossier (00001)_mots-clés », sans toucher aux dossiers d'applis. */
    private void renameAllPseudoFolders() {
        final List<MediaRepo.Album> cand = new ArrayList<>();
        for (MediaRepo.Album al : repo.albums) {
            if (Pins.is(this, al.path)) continue;   // dossiers épinglés : laissés de côté
            if (!isAppFolder(al.path, al.name) && !cleanFolder(al.name).isEmpty()) cand.add(al);
        }
        if (cand.isEmpty()) { toast("Aucun dossier de pseudo"); return; }
        final List<String> known = KeywordRename.words(this);
        final Map<String, List<String[]>> plans = new LinkedHashMap<>();
        final List<List<MediaItem>> snap = new ArrayList<>();
        for (MediaRepo.Album al : cand) snap.add(new ArrayList<>(al.items));   // copie : la galerie peut bouger pendant ce temps
        runWithProgress("Préparation…", cand.size(), tick -> {
            int i = 0;
            for (MediaRepo.Album al : cand) {
                List<String[]> pl = PseudoRename.planFolder(new File(al.path), cleanFolder(al.name), snap.get(i), known);
                if (!pl.isEmpty()) plans.put(al.path, pl);
                i++;
                if (i % 10 == 0) tick.accept(i);
            }
        }, () -> showRenameAll(cand, plans));
    }

    private void showRenameAll(List<MediaRepo.Album> cand, final Map<String, List<String[]>> plans) {
        if (plans.isEmpty()) { toast("Tous tes dossiers de pseudos sont déjà au bon format"); return; }
        final List<MediaRepo.Album> list = new ArrayList<>();
        for (MediaRepo.Album al : cand) if (plans.containsKey(al.path)) list.add(al);
        Collections.sort(list, (x, y) -> plans.get(y.path).size() - plans.get(x.path).size());
        final Set<String> off = new HashSet<>();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), 0);
        TextView expl = new TextView(this);
        expl.setText("Chaque média prend le nom de son dossier : « amine (00001)_plage.jpg » (mots-clés gardés, déjà bien nommés : pas touchés). DownAll, WhatsApp, Instagram, Snap, Screen…, Camera, Download… et les dossiers épinglés sont laissés de côté. Décochez ce qui n'est pas un pseudo.");
        expl.setTextColor(Ui.MUTED);
        expl.setTextSize(13);
        box.addView(expl);
        final TextView all = new TextView(this);
        all.setTextColor(Ui.ACCENT);
        all.setTextSize(14);
        all.setPadding(0, dp(10), 0, dp(6));
        box.addView(all);
        final LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        final List<TextView> checks = new ArrayList<>();
        final Runnable[] update = new Runnable[1];
        int rowN = 0;
        for (final MediaRepo.Album al : list) {
            rowN++;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(3), 0, dp(3));
            TextView cb = new TextView(this);
            cb.setTextSize(22);
            cb.setGravity(Gravity.CENTER);
            checks.add(cb);
            row.addView(cb, new LinearLayout.LayoutParams(dp(36), dp(42)));
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.rect(this, Ui.CARD, 8));
            iv.setClipToOutline(true);
            if (rowN <= 40 && al.cover() != null) thumbs.load(al.cover(), iv);   // au-delà : pas de miniature (liste légère)
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(40), dp(40));
            ip.setMargins(dp(4), 0, dp(10), 0);
            row.addView(iv, ip);
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            TextView nm = new TextView(this);
            nm.setText(al.name);
            nm.setTextColor(Ui.TEXT);
            nm.setTextSize(15);
            nm.setSingleLine(true);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            tx.addView(nm);
            TextView sb = new TextView(this);
            String ex0 = new File(plans.get(al.path).get(0)[1]).getName();
            sb.setText(plans.get(al.path).size() + " à renommer · ex. " + ex0);
            sb.setTextColor(Ui.MUTED);
            sb.setTextSize(12);
            sb.setSingleLine(true);
            sb.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tx.addView(sb);
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            row.setOnClickListener(v -> { if (!off.remove(al.path)) off.add(al.path); update[0].run(); });
            rows.addView(row);
        }
        ScrollView sc = new ScrollView(this);
        sc.addView(rows);
        box.addView(sc, new LinearLayout.LayoutParams(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.45f)));
        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Renommer les dossiers de pseudos")
                .setView(box)
                .setPositiveButton("Renommer", null)
                .setNegativeButton("Annuler", null)
                .create();
        update[0] = () -> {
            int files = 0, on = 0;
            for (int i = 0; i < list.size(); i++) {
                boolean c = !off.contains(list.get(i).path);
                if (c) { on++; files += plans.get(list.get(i).path).size(); }
                checks.get(i).setText(c ? "☑" : "☐");
                checks.get(i).setTextColor(c ? Ui.ACCENT : Ui.MUTED);
            }
            all.setText((on == list.size() ? "Tout décocher" : "Tout cocher") + "  ·  " + on + " dossiers, " + files + " fichiers");
            if (d.getButton(AlertDialog.BUTTON_POSITIVE) != null) d.getButton(AlertDialog.BUTTON_POSITIVE).setText("Renommer " + files);
        };
        all.setOnClickListener(v -> {
            if (off.isEmpty()) for (MediaRepo.Album al : list) off.add(al.path); else off.clear();
            update[0].run();
        });
        d.setOnShowListener(x -> {
            update[0].run();
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                final List<String[]> plan = new ArrayList<>();
                for (MediaRepo.Album al : list) if (!off.contains(al.path)) plan.addAll(plans.get(al.path));
                if (plan.isEmpty()) { toast("Rien de coché"); return; }
                d.dismiss();
                final List<String[]> done = new ArrayList<>();
                runWithProgress("Renommage…", plan.size(), tick -> {
                    PseudoRename.saveLast(getApplicationContext(), plan);   // d'abord : annulable même si l'appli se ferme au milieu
                    done.addAll(PseudoRename.apply(plan, tick));
                    List<String> o = new ArrayList<>(), n = new ArrayList<>();
                    for (String[] p : done) { o.add(p[0]); n.add(p[1]); }
                    if (!o.isEmpty()) ScreenSort.renameInCache(getApplicationContext(), o, n);
                }, () -> {
                    for (String[] p : done) Favorites.rename(p[0], p[1]);
                    FolderMerge.applyToRepo(this, repo, done, new ArrayList<>(), "");
                    rebuildRows();
                    toast(done.size() + " fichiers renommés" + (done.size() < plan.size() ? " · " + (plan.size() - done.size()) + " impossible(s)" : ""));
                });
            });
        });
        d.show();
    }

    /** Remet les noms d'avant le dernier « Renommer en « dossier (00001) » ». */
    private void undoNumbered() {
        final List<String[]> last = PseudoRename.loadLast(this);
        if (last.isEmpty()) { toast("Aucun renommage à annuler"); return; }
        new AlertDialog.Builder(this)
                .setTitle("Remettre les anciens noms ?")
                .setMessage(last.size() + (last.size() > 1 ? " fichiers reprennent" : " fichier reprend") + " le nom qu'ils avaient avant le dernier renommage « (00001) ».")
                .setPositiveButton("Remettre", (dd, w) -> {
                    final List<String[]> back = new ArrayList<>();
                    for (String[] p : last) back.add(new String[]{p[1], p[0]});
                    final List<String[]> done = new ArrayList<>();
                    runWithProgress("Anciens noms…", back.size(), tick -> {
                        done.addAll(PseudoRename.apply(back, tick));
                        List<String> o = new ArrayList<>(), n = new ArrayList<>();
                        for (String[] p : done) { o.add(p[0]); n.add(p[1]); }
                        if (!o.isEmpty()) ScreenSort.renameInCache(getApplicationContext(), o, n);
                        PseudoRename.clearLast(getApplicationContext());
                    }, () -> {
                        for (String[] p : done) Favorites.rename(p[0], p[1]);
                        FolderMerge.applyToRepo(this, repo, done, new ArrayList<>(), "");
                        rebuildRows();
                        toast(done.size() + " nom(s) remis");
                    });
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void pickFolderByName() {
        final File pics = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES);
        final File divers = new File(pics, "Divers");
        new AlertDialog.Builder(this)
                .setTitle("Créer des dossiers selon le pseudo")
                .setItems(new String[]{
                        "📁 Divers" + (divers.isDirectory() ? "" : " (pas encore créé)"),
                        "Un autre dossier…",
                        "Toute la galerie (Download, Pictures, DCIM…)"}, (d, w) -> {
                    if (w == 0) {
                        if (divers.isDirectory()) sortFolderByName(divers.getAbsolutePath());
                        else toast("Pas de dossier « Divers » : utilisez « Regrouper les petits dossiers » d'abord, ou choisissez un autre dossier");
                    } else if (w == 2) {
                        pseudoFoldersAsk(null, true);
                    } else {
                        FolderPicker.show(this, divers.isDirectory() ? divers : pics, "Dossier à ranger par pseudo…", dir -> sortFolderByName(dir.getAbsolutePath()));
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** Ouvre le tri sur ce dossier, pseudo pris dans le nom des fichiers : même principe que « Regrouper les petits dossiers ». */
    private void sortFolderByName(String dir) { pseudoFoldersAsk(dir, false); }

    private static final class PRow {
        String name, dest;
        boolean exists;
        final List<MediaItem> items = new ArrayList<>();
    }

    /** 1) Choix du minimum de médias (1 à 10) avant d'afficher. */
    private void pseudoFoldersAsk(final String src, final boolean all) {
        // 0 = dossiers déjà créés ; 1 à 10 = EXACTEMENT ce nombre de médias ; 11 = 10 et plus ; 12 = tous
        final String[] labels = new String[13];
        labels[0] = "📁 Seulement les dossiers déjà créés (peu importe le nombre)";
        labels[1] = "Pseudos avec 1 seul média";
        for (int k = 2; k <= 10; k++) labels[k] = "Pseudos avec " + k + " médias (seulement)";
        labels[11] = "Pseudos avec 10 médias et plus";
        labels[12] = "Tous les pseudos";
        int last = Math.max(0, Math.min(12, prefs().getInt("pseudo_mode", 12)));
        new AlertDialog.Builder(this)
                .setTitle("Ranger par pseudo…")
                .setSingleChoiceItems(labels, last, (d, w) -> {
                    d.dismiss();
                    prefs().edit().putInt("pseudo_mode", w).apply();
                    pseudoFoldersCompute(src, all, w);
                })
                .setNeutralButton("↩ Annuler un rangement", (d, w) -> {
                    Intent it = new Intent(this, ScreenSortActivity.class);
                    if (src != null) it.putExtra("source", src);
                    it.putExtra("by_name", true);
                    if (all) it.putExtra("all", true);
                    startActivity(it);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** 2) Lecture des noms (en arrière-plan) : pseudo exact → dossier existant du même nom, sinon nouveau dossier. */
    private void pseudoFoldersCompute(final String src, final boolean all, final int min) {
        final List<MediaItem> items = new ArrayList<>();
        for (MediaItem m : repo.all) {
            if (m.path.contains("/.Galerie-coffre")) continue;
            if (all) { if (!ScreenSortActivity.isCaptureFolder(m.path)) items.add(m); continue; }
            File p = new File(m.path).getParentFile();
            if (p != null && p.getAbsolutePath().equals(src)) items.add(m);
        }
        if (items.isEmpty()) { toast("Aucun média dans ce dossier"); return; }
        final Map<String, String> existing = new java.util.HashMap<>();   // nom exact (minuscules, sans @) → dossier
        for (MediaRepo.Album a : repo.albums) {
            if (a.path.contains("/.Galerie-coffre") || a.path.equals(src)) continue;
            String k = ScreenSort.strictKey(a.name);
            String prev = existing.get(k);
            if (prev == null || (src != null && !prev.startsWith(new File(src).getParent() + "/") && a.path.startsWith(new File(src).getParent() + "/")))
                existing.put(k, a.path);
        }
        final File pictures = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES);
        final File base = all || src == null || new File(src).getParentFile() == null ? pictures : new File(src).getParentFile();
        final List<String> known = KeywordRename.words(this);
        final List<PRow> rows = new ArrayList<>();
        final int[] noPseudo = {0}, few = {0};
        runWithProgress("Lecture des noms…", items.size(), tick -> {
            Map<String, PRow> by = new LinkedHashMap<>();
            int i = 0;
            for (MediaItem m : items) {
                String ps = ScreenSort.pseudoFromName(m.path, known);
                if (++i % 500 == 0) tick.accept(i);
                if (ps == null) { noPseudo[0]++; continue; }
                String k = ScreenSort.strictKey(ps);
                PRow r = by.get(k);
                if (r == null) {
                    r = new PRow();
                    String folder = ps.replaceAll("[\\\\/:*?\"<>|]", "_").replaceAll("^[@.\\s]+", "").trim();
                    if (folder.isEmpty()) { noPseudo[0]++; continue; }
                    String ex = existing.get(k);
                    File nf = new File(base, folder);
                    r.exists = ex != null || nf.isDirectory();
                    r.dest = ex != null ? ex : nf.getAbsolutePath();
                    r.name = new File(r.dest).getName();
                    by.put(k, r);
                }
                if (new File(m.path).getParent().equals(r.dest)) continue;   // déjà dans son dossier
                r.items.add(m);
            }
            for (PRow r : by.values()) {
                if (r.items.isEmpty()) continue;
                int n = r.items.size();
                boolean keep = min == 0 ? r.exists : min <= 10 ? n == min : min == 11 ? n >= 10 : true;
                if (!keep) { few[0] += n; continue; }   // pas dans ce choix : reste en place
                rows.add(r);
            }
            Collections.sort(rows, (a, b) -> {
                int d = b.items.size() - a.items.size();
                return d != 0 ? d : a.name.compareToIgnoreCase(b.name);
            });
        }, () -> {
            if (rows.isEmpty()) {
                toast("Rien à ranger pour « " + modeLabel(min) + " »");
                return;
            }
            pseudoFoldersShow(rows, min, noPseudo[0], few[0]);
        });
    }

    /** 3) Liste à cocher, comme « Regrouper les petits dossiers ». */
    private static String modeLabel(int mode) {
        if (mode == 0) return "dossiers déjà créés";
        if (mode == 1) return "1 seul média";
        if (mode <= 10) return mode + " médias seulement";
        if (mode == 11) return "10 médias et plus";
        return "tous les pseudos";
    }

    private void pseudoFoldersShow(final List<PRow> rows, final int min, int noPseudo, int few) {
        final Set<String> off = new HashSet<>();
        final List<PRow> shown = new ArrayList<>(rows);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), 0);
        TextView expl = new TextView(this);
        StringBuilder e = new StringBuilder("Choix : " + modeLabel(min) + ". Pseudo identique à 100 % → son dossier existant ; sinon un nouveau dossier est créé.");
        if (min == 0) e.append(" Aucun nouveau dossier.");
        if (few > 0) e.append(" Autres pseudos laissés en place : ").append(few).append(" média(s).");
        if (noPseudo > 0) e.append(" Sans pseudo dans le nom : ").append(noPseudo).append(" (pas touchés).");
        expl.setText(e);
        expl.setTextColor(Ui.MUTED);
        expl.setTextSize(13);
        box.addView(expl);
        final TextView renumV = new TextView(this);
        renumV.setTextSize(14);
        renumV.setTextColor(Ui.TEXT);
        renumV.setPadding(0, dp(10), 0, 0);
        final Runnable renumLabel = () -> renumV.setText((prefs().getBoolean("ss_renum", true) ? "☑" : "☐") + "  Renommer en « pseudo (00001) » (mots-clés gardés)");
        renumLabel.run();
        renumV.setOnClickListener(v -> { prefs().edit().putBoolean("ss_renum", !prefs().getBoolean("ss_renum", true)).apply(); renumLabel.run(); });
        box.addView(renumV);
        final EditText find = new EditText(this);
        find.setSingleLine(true);
        find.setHint("🔍  Chercher un pseudo…");
        find.setTextSize(14);
        box.addView(find, new LinearLayout.LayoutParams(-1, -2));
        final TextView allV = new TextView(this);
        allV.setTextColor(Ui.ACCENT);
        allV.setTextSize(14);
        allV.setPadding(0, dp(8), 0, dp(6));
        box.addView(allV);
        final Runnable[] update = new Runnable[1];
        final androidx.recyclerview.widget.RecyclerView rv = new androidx.recyclerview.widget.RecyclerView(this);
        rv.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this));
        rv.setItemAnimator(null);
        final androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder> ad =
                new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            @Override public int getItemCount() { return shown.size(); }
            @Override public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(android.view.ViewGroup parent, int type) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, dp(4));
                TextView cb = new TextView(MainActivity.this);
                cb.setTextSize(22);
                cb.setGravity(Gravity.CENTER);
                row.addView(cb, new LinearLayout.LayoutParams(dp(36), dp(44)));
                ImageView iv = new ImageView(MainActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.rect(MainActivity.this, Ui.CARD, 8));
                iv.setClipToOutline(true);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(44), dp(44));
                ip.setMargins(dp(4), 0, dp(10), 0);
                row.addView(iv, ip);
                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView nm = new TextView(MainActivity.this);
                nm.setTextColor(Ui.TEXT);
                nm.setTextSize(15);
                nm.setSingleLine(true);
                nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                col.addView(nm);
                TextView sub = new TextView(MainActivity.this);
                sub.setTextColor(Ui.MUTED);
                sub.setTextSize(12);
                col.addView(sub);
                row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
                row.setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, -2));
                return new androidx.recyclerview.widget.RecyclerView.ViewHolder(row) { };
            }
            @Override public void onBindViewHolder(androidx.recyclerview.widget.RecyclerView.ViewHolder hd, int pos) {
                final PRow r = shown.get(pos);
                LinearLayout row = (LinearLayout) hd.itemView;
                TextView cb = (TextView) row.getChildAt(0);
                ImageView iv = (ImageView) row.getChildAt(1);
                LinearLayout col = (LinearLayout) row.getChildAt(2);
                boolean c = !off.contains(r.dest);
                cb.setText(c ? "☑" : "☐");
                cb.setTextColor(c ? Ui.ACCENT : Ui.MUTED);
                ((TextView) col.getChildAt(0)).setText(r.name + "  ·  " + r.items.size());
                ((TextView) col.getChildAt(1)).setText(r.exists ? "→ dossier existant" : "→ nouveau dossier");
                iv.setImageDrawable(null);
                thumbs.load(r.items.get(0), iv);
                row.setOnClickListener(v -> {
                    if (!off.remove(r.dest)) off.add(r.dest);
                    notifyItemChanged(hd.getAdapterPosition());
                    update[0].run();
                });
                iv.setOnClickListener(v -> {
                    ArrayList<String> ps = new ArrayList<>();
                    for (MediaItem x : r.items) ps.add(x.path);
                    ViewerActivity.sPaths = ps;
                    Intent it = new Intent(MainActivity.this, ViewerActivity.class);
                    it.putExtra("index", 0);
                    it.putExtra("random", false);
                    startActivity(it);
                });
            }
        };
        rv.setAdapter(ad);
        box.addView(rv, new LinearLayout.LayoutParams(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.42f)));
        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Dossiers selon le pseudo (" + rows.size() + ")")
                .setView(box)
                .setPositiveButton("Ranger", null)
                .setNegativeButton("Annuler", null)
                .create();
        update[0] = () -> {
            int on = 0, files = 0;
            for (PRow r : rows) if (!off.contains(r.dest)) { on++; files += r.items.size(); }
            boolean anyOn = false;
            for (PRow r : shown) if (!off.contains(r.dest)) { anyOn = true; break; }
            allV.setText((anyOn ? "Tout décocher" : "Tout cocher") + (shown.size() == rows.size() ? "" : " (" + shown.size() + " trouvés)")
                    + "  ·  " + on + " / " + rows.size() + " dossiers");
            if (d.getButton(AlertDialog.BUTTON_POSITIVE) != null) d.getButton(AlertDialog.BUTTON_POSITIVE).setText("Ranger " + files);
        };
        allV.setOnClickListener(v -> {
            boolean anyOn = false;
            for (PRow r : shown) if (!off.contains(r.dest)) { anyOn = true; break; }
            for (PRow r : shown) { if (anyOn) off.add(r.dest); else off.remove(r.dest); }
            ad.notifyDataSetChanged();
            update[0].run();
        });
        find.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence q, int a, int b, int c) {}
            public void onTextChanged(CharSequence q, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable ed) {
                String q = ed.toString().trim().toLowerCase(java.util.Locale.ROOT);
                shown.clear();
                for (PRow r : rows) if (q.isEmpty() || r.name.toLowerCase(java.util.Locale.ROOT).contains(q)) shown.add(r);
                ad.notifyDataSetChanged();
                update[0].run();
            }
        });
        d.setOnShowListener(x -> {
            update[0].run();
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                List<PRow> work = new ArrayList<>();
                for (PRow r : rows) if (!off.contains(r.dest)) work.add(r);
                if (work.isEmpty()) { toast("Rien de coché"); return; }
                d.dismiss();
                pseudoFoldersMove(work);
            });
        });
        d.show();
    }

    /** 4) Rangement (annulable : « ↩ Annuler un rangement »). */
    private void pseudoFoldersMove(final List<PRow> work) {
        int total = 0;
        for (PRow r : work) total += r.items.size();
        final boolean renum = prefs().getBoolean("ss_renum", true);
        final List<String> known = KeywordRename.words(this);
        final List<MediaItem> moved = new ArrayList<>(), gone = new ArrayList<>();
        final List<String> olds = new ArrayList<>(), news = new ArrayList<>();
        final int[] failed = {0};
        runWithProgress("Rangement…", total, tick -> {
            int i = 0;
            for (PRow r : work) {
                File dest = new File(r.dest);
                if (!dest.isDirectory() && !dest.mkdirs()) { failed[0] += r.items.size(); i += r.items.size(); continue; }
                List<MediaItem> ordered = new ArrayList<>(r.items);
                if (renum) Collections.sort(ordered, (a, b) -> Long.compare(a.date, b.date));   // du plus ancien au plus récent
                int[] next = { renum ? PseudoRename.maxNumber(dest, dest.getName()) : 0 };
                for (MediaItem m : ordered) {
                    File src = new File(m.path);
                    i++;
                    if (!src.exists()) { gone.add(m); continue; }
                    File dst = renum ? PseudoRename.nextFree(dest, dest.getName(), PseudoRename.keywordSuffix(src.getName(), known),
                                    PseudoRename.ext(src.getName()), next)
                            : FileUtil.uniqueFile(dest, src.getName());
                    if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst)) {
                        moved.add(m);
                        olds.add(m.path);
                        news.add(dst.getAbsolutePath());
                    } else failed[0]++;
                    if (i % 20 == 0) tick.accept(i);
                }
            }
            ScreenSort.renameInCache(getApplicationContext(), olds, news);
            if (!olds.isEmpty()) ScreenSort.saveLastMove(getApplicationContext(), olds, news);
        }, () -> {
            for (int k = 0; k < moved.size(); k++) {
                repo.moved(moved.get(k), news.get(k));
                Favorites.rename(olds.get(k), news.get(k));
            }
            if (!gone.isEmpty()) repo.removed(this, gone);
            repo.rebuildAlbums(this);
            List<String> touched = new ArrayList<>(olds);
            touched.addAll(news);
            MediaRepo.scan(this, touched);
            repo.dirty = true;
            rebuildRows();
            toast(moved.size() + (moved.size() > 1 ? " médias rangés" : " média rangé") + " dans " + work.size() + " dossier(s)"
                    + (failed[0] > 0 ? " · " + failed[0] + " refusé(s)" : ""));
        });
    }

    /** Ouvre « Trier par pseudo » sur ce dossier (lecture du pseudo écrit sur les images). */
    private void sortFolderByPseudo(String dir) {
        Intent it = new Intent(this, ScreenSortActivity.class);
        it.putExtra("source", dir);
        startActivity(it);
    }

    // ================================================================== menu principal

    /** Écran de fusion : dossiers aux noms proches + tous les dossiers, à cocher librement. */
    private void showSimilarFolders() {
        startActivity(new android.content.Intent(this, MergeActivity.class));
    }

    /** Affichage de l'écran courant : dossiers en liste / grille 3-4-5, médias en grille 2..6 / liste. */
    private void chooseDisplay() {
        if (isFolderView()) chooseAlbumDisplay(); else chooseMediaDisplay();
    }

    private void chooseAlbumDisplay() {
        final String[] labels = {"Liste", "Grille · 3 colonnes", "Grille · 4 colonnes", "Grille · 5 colonnes"};
        int cur = albumGrid ? albumCols - 2 : 0;
        new AlertDialog.Builder(this)
                .setTitle("Affichage des dossiers")
                .setSingleChoiceItems(labels, cur, (d, w) -> {
                    albumGrid = w > 0;
                    if (w > 0) albumCols = w + 2;
                    prefs().edit().putBoolean("album_grid", albumGrid).putInt("album_cols", albumCols).apply();
                    refreshSettings();
                    adapter.notifyDataSetChanged();
                    glm.requestLayout();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    private void chooseMediaDisplay() {
        final int[] values = {2, 3, 4, 5, 6};
        final String[] labels = {"Grille · 2 par ligne", "Grille · 3 par ligne", "Grille · 4 par ligne", "Grille · 5 par ligne",
                "Grille · 6 par ligne", "Liste détaillée (nom, date, taille)"};
        int cur = 5;
        if (!mediaList) for (int i = 0; i < values.length; i++) if (values[i] == cols) cur = i;
        new AlertDialog.Builder(this)
                .setTitle("Affichage des photos et vidéos")
                .setSingleChoiceItems(labels, cur, (d, w) -> {
                    mediaList = w == 5;
                    if (w < 5) cols = values[w];
                    prefs().edit().putBoolean("media_list", mediaList).putInt("cols", cols).apply();
                    refreshSettings();
                    adapter.notifyDataSetChanged();
                    glm.requestLayout();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    private static String albumDisplayName(boolean grid, int c) { return grid ? "Grille · " + c + " colonnes" : "Liste"; }

    /** Thème : couleur de fond puis couleur d'accent ; l'écran se redessine. */
    private void chooseTheme() {
        final int[] bgPick = {Ui.themeBg(this)};
        new AlertDialog.Builder(this)
                .setTitle("Thème : fond")
                .setSingleChoiceItems(Ui.BG_NAMES, bgPick[0], (d, w) -> bgPick[0] = w)
                .setPositiveButton("Suivant", (d, w) -> chooseAccent(bgPick[0]))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void chooseAccent(final int bgIdx) {
        CharSequence[] labels = new CharSequence[Ui.ACCENTS.length];
        for (int i = 0; i < labels.length; i++) {
            android.text.SpannableString sp = new android.text.SpannableString("●  " + Ui.ACCENT_NAMES[i]);
            sp.setSpan(new android.text.style.ForegroundColorSpan(Ui.ACCENTS[i]), 0, 1, 0);
            labels[i] = sp;
        }
        final int[] pick = {Ui.themeAccent(this)};
        new AlertDialog.Builder(this)
                .setTitle("Thème : couleur")
                .setSingleChoiceItems(labels, pick[0], (d, w) -> pick[0] = w)
                .setPositiveButton("Appliquer", (d, w) -> {
                    Ui.save(this, bgIdx, pick[0]);
                    recreate();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void showMainMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        if (tab != TAB_SETTINGS) {
            if (!isFolderView()) pm.getMenu().add(0, 1, 0, "Sélectionner");
            pm.getMenu().add(0, 7, 0, "Affichage…");
            pm.getMenu().add(0, 8, 0, "Bouton ↓ : " + jumpStep + "…");
            pm.getMenu().add(0, 2, 0, "Trier par…");
            pm.getMenu().add(0, 31, 0, "Nouvel album (regroupe des dossiers)…");
            pm.getMenu().add(0, 3, 0, "Nouveau dossier");
        }
        if (tab == TAB_ALBUMS && !isFolderView()) pm.getMenu().add(0, 6, 0, "Fusionner des dossiers…");
        if (tab != TAB_SETTINGS) pm.getMenu().add(0, 9, 0, "Rechercher dans les images…");
        pm.getMenu().add(0, 41, 0, "👗 Tri rapide outfit");
        pm.getMenu().add(0, 42, 0, "⭐ Tri rapide favori");
        pm.getMenu().add(0, 5, 0, "Corbeille");
        pm.getMenu().add(0, 4, 0, "Actualiser");
        pm.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 6: showSimilarFolders(); break;
                case 7: chooseDisplay(); break;
                case 9: startActivity(new Intent(this, SearchActivity.class)); break;
                case 41: startActivity(new Intent(this, QuickSortActivity.class)); break;
                case 42: askQuickFavori(); break;
                case 8: chooseJumpStep(); break;
                case 1:
                    if (!visibleMedia.isEmpty()) {
                        int p = 0;
                        for (int i = 0; i < rows.size(); i++) if (rows.get(i).type == T_MEDIA) { p = i; break; }
                        startSelection(rows.get(p).media, p);
                    }
                    break;
                case 2: chooseSort(); break;
                case 3: createAlbum(); break;
                case 31: newAlbumGroup(); break;
                case 5: openTrash(); break;
                default: reload();
            }
            return true;
        });
        pm.show();
    }

    // ================================================================== réglages

    private static String sortName(int m, boolean rev) {
        switch (m) {
            case SORT_MODIFIED: return rev ? "Modification · plus ancien d'abord" : "Modification · plus récent d'abord";
            case SORT_SIZE: return rev ? "Taille · plus petit d'abord" : "Taille · plus grand d'abord";
            case SORT_NAME: return rev ? "Nom · Z → A" : "Nom · A → Z";
            default: return rev ? "Date · plus ancien d'abord" : "Date · plus récent d'abord";
        }
    }

    private void section(String name) {
        Setting s = new Setting();
        s.header = name;
        settings.add(s);
    }

    private void choice(String title, String desc, Supplier<String> value, Runnable action) {
        Setting s = new Setting();
        s.title = title;
        s.desc = desc;
        s.value = value;
        s.action = action;
        settings.add(s);
    }

    private void switchRow(String title, String desc, Supplier<Boolean> state, Runnable action) {
        Setting s = new Setting();
        s.title = title;
        s.desc = desc;
        s.toggle = state;
        s.action = action;
        settings.add(s);
    }

    private void actionRow(String title, String desc, Runnable action) {
        Setting s = new Setting();
        s.title = title;
        s.desc = desc;
        s.action = action;
        settings.add(s);
    }

    private void saveBool(String key, boolean v) {
        prefs().edit().putBoolean(key, v).apply();
    }

    private void buildSettings() {
        section("Affichage");
        choice("Taille de la grille", "Nombre de miniatures par ligne.",
                () -> cols + " par ligne", this::chooseColumns);
        switchRow("Miniatures entières", "Montre chaque photo en entier, sans la recadrer. Désactivé : miniatures carrées.",
                () -> thumbsOriginal, () -> {
                    thumbsOriginal = !thumbsOriginal;
                    saveBool("thumbs_original", thumbsOriginal);
                    refreshSettings();
                    adapter.notifyDataSetChanged();
                });
        choice("Trier par", "Ordre des photos, vidéos et dossiers.",
                () -> sortName(sortMode, sortRev), this::chooseSort);
        choice("Thème", "Couleur du fond et couleur des boutons.",
                () -> Ui.BG_NAMES[Math.max(0, Math.min(Ui.BG_NAMES.length - 1, Ui.themeBg(this)))] + " · "
                        + Ui.ACCENT_NAMES[Math.max(0, Math.min(Ui.ACCENT_NAMES.length - 1, Ui.themeAccent(this)))], this::chooseTheme);
        choice("Bouton ↓ (à gauche de la loupe)", "Un appui descend de ce nombre de dossiers ou d'éléments ; maintenu, ça défile en continu ; tout en bas, un appui remonte en haut.",
                () -> jumpStep + " dossiers / éléments", this::chooseJumpStep);
        choice("Affichage des dossiers", "Liste, ou grille de 3, 4 ou 5 colonnes. Aussi dans le menu ⋮ → Affichage.",
                () -> albumDisplayName(albumGrid, albumCols), this::chooseAlbumDisplay);
        switchRow("Photos et vidéos en liste", "Liste détaillée (nom, date, taille) au lieu de la grille de miniatures.",
                () -> mediaList, () -> {
                    mediaList = !mediaList;
                    saveBool("media_list", mediaList);
                    refreshSettings();
                    adapter.notifyDataSetChanged();
                });

        switchRow("Un dossier dans plusieurs albums", "Désactivé (par défaut) : un dossier n'est que dans un album, et pour remplir un album on ne voit que les dossiers encore libres. Activé : un même dossier peut être dans plusieurs albums.",
                () -> AlbumGroups.multi(this), () -> {
                    prefs().edit().putBoolean("groups_multi", !AlbumGroups.multi(this)).apply();
                    refreshSettings();
                });
        switchRow("Cacher les dossiers rangés dans un album", "Activé : un dossier mis dans un album n'apparaît que dans cet album. Désactivé : il reste aussi dans la liste « Dossiers ».",
                () -> prefs().getBoolean("groups_hide_members", true), () -> {
                    prefs().edit().putBoolean("groups_hide_members", !prefs().getBoolean("groups_hide_members", true)).apply();
                    refreshSettings();
                    rebuildRows();
                });

        section("Lecture des photos et vidéos");
        switchRow("Mode aléatoire", "« Suivant », la fin d'une vidéo et le passage automatique ouvrent un média au hasard. Activable aussi avec le bouton aléatoire du lecteur.",
                () -> randomOn, () -> setRandom(!randomOn));
        choice("Contenu de l'aléatoire", "Ce que le mode aléatoire ouvre : seulement des vidéos, seulement des photos, ou les deux. Dans le lecteur : appui long sur le bouton aléatoire.",
                () -> randomKindName(randomKind), this::chooseRandomKind);
        choice("Passage automatique des images", "Délai avant de passer à la photo suivante. Une vidéo passe à la suite quand elle se termine.",
                () -> photoDelay == 0 ? "Désactivé" : photoDelay + " secondes", this::chooseDelay);
        choice("Double-tap à gauche", "Double-tap sur la moitié gauche de l'écran du lecteur : favori, ou aller de l'avant.",
                () -> Taps.shortLabel(tapLeft), () -> chooseTap(true));
        choice("Double-tap à droite", "Double-tap sur la moitié droite de l'écran du lecteur : favori, ou aller de l'avant. Les secondes en moins / en plus d'une vidéo sont dans la barre du bas.",
                () -> Taps.shortLabel(tapRight), () -> chooseTap(false));
        actionRow("Inverser gauche et droite", "Échange les deux actions : par exemple gauche = favori et droite = média suivant.",
                this::swapTaps);

        section("Rogner et couper");
        choice("Enregistrement", "Quand vous rognez une photo ou coupez une vidéo : demander chaque fois, toujours faire une copie, ou toujours remplacer l'original (l'ancien va dans la corbeille 30 jours).",
                () -> MediaEdit.saveModeName(MediaEdit.saveMode(this)), this::chooseEditSave);

        section("Captures d'écran");
        actionRow("Trier par pseudo", "Devine le pseudo affiché sur chaque capture d'écran et range les captures dans un dossier par pseudo. Continue en arrière-plan ; vous validez avant tout déplacement.",
                () -> startActivity(new android.content.Intent(this, ScreenSortActivity.class)));

        section("Recherche");
        choice("Moteur de recherche", "⚡ Rapide : texte lu, contenu, couleurs (analyse rapide). 👗 Mode (IA) : phrases précises sur les tenues (analyse plus lente).",
                () -> ClipModel.engine(this) == 1 ? "👗 Mode (IA)" : "⚡ Rapide", () -> {
                    final String[] l = {"⚡ Rapide", "👗 Mode (IA)"};
                    new AlertDialog.Builder(this)
                            .setTitle("Moteur de recherche")
                            .setSingleChoiceItems(l, ClipModel.engine(this), (d, w) -> {
                                if (w == 1 && !ClipModel.available(this)) { toast("Modèle mode absent de cette version"); return; }
                                ClipModel.setEngine(this, w);
                                refreshSettings();
                                d.dismiss();
                            })
                            .setNegativeButton("Fermer", null)
                            .show();
                });
        actionRow("🔎 Rechercher dans les images", "Retrouvez une image par un mot écrit dessus, par son contenu (plage, chien, voiture…) ou à partir d'une autre image. Analyse faite sur le téléphone, sans Internet.",
                () -> startActivity(new Intent(this, SearchActivity.class)));

        section("Renommer");
        actionRow("Mots-clés de renommage", "Vos mots pour renommer : amine_72847282.mp4 → amine_plage_soiree.mp4 (si le nom est pris : _1, _2…). En sélection : ⋮ → « Renommer avec des mots-clés… ».",
                () -> KeywordRename.manage(this));

        section("Coffre-fort");
        actionRow("🔒 Coffre-fort", "Photos, vidéos et dossiers masqués. S'ouvre avec le code, le schéma ou le mot de passe de déverrouillage du téléphone. Pour masquer : appui long → ⋮ → « Masquer (coffre-fort) ».",
                () -> startActivity(new Intent(this, VaultActivity.class)));

        section("Dossiers");
        actionRow("Trouver les doublons", "Cherche les photos et vidéos présentes en plusieurs exemplaires (même contenu, même si le nom change). Vous choisissez quoi garder ; le reste va dans la corbeille (30 jours).",
                () -> startActivity(new Intent(this, DuplicatesActivity.class)));
        actionRow("Fusionner des dossiers / en album", "Tous vos dossiers, les noms proches en haut (même début ou même fin sur 5 lettres, ou ressemblance de 75 %). Cochez-les, puis « Fusionner » (un seul dossier sur le téléphone) ou « 📚 Album » (regroupés dans un album, rien n'est déplacé).",
                this::showSimilarFolders);
        actionRow("👗 Tri rapide outfit", "Toute la galerie, un média à la fois : double tap à droite = outfit (« outfit » ajouté au nom du fichier, ça entraîne aussi la recherche), à gauche = pas outfit. Un média trié ne revient plus ; « 👗 Collection » pour revoir les outfits. ↩ annule.",
                () -> startActivity(new Intent(this, QuickSortActivity.class)));
        actionRow("⭐ Tri rapide favori", "Même principe que l'outfit, avec son propre espace : double tap à droite = « favori » ajouté au nom du fichier, à gauche = non. Vous choisissez photos / vidéos / les deux, au hasard ou du plus récent. Un média trié ne revient plus dans ce tri ; « ⭐ Collection » pour les revoir.",
                this::askQuickFavori);
        actionRow("Inspo : médias sans personne", "Tous les médias de tous les dossiers (sauf épinglés) où il n'y a aucune personne. Vous sélectionnez ce que vous voulez, puis 📁 pour les déplacer. Aussi en tapant « inspo » dans Rechercher dans les images.",
                () -> {
                    Intent it = new Intent(this, SearchActivity.class);
                    it.putExtra("query", "inspo");
                    startActivity(it);
                });
        actionRow("Regrouper les petits dossiers", "Dossiers de 1 à 10 médias (au choix) réunis dans un même dossier (« Divers » par défaut, ou un dossier existant). Épinglés et dossiers d'applis jamais touchés ; vous décochez ceux à garder.",
                this::regroupSingles);
        actionRow("Renommer selon le dossier « pseudo (00001) »", "Tous vos dossiers de pseudos : chaque média prend le nom de son dossier (amine (00001)_plage.jpg, mots-clés gardés). Les dossiers d'applis (DownAll, WhatsApp, Instagram, Snap, Screen…, Camera, Download…) et les dossiers épinglés ne sont pas touchés. Aperçu et cases à décocher avant.",
                this::renameAllPseudoFolders);
        actionRow("Annuler le dernier renommage « (00001) »", "Remet les noms d'avant le dernier « Renommer en « dossier (00001) » » (Albums → appui long → ⋮).",
                this::undoNumbered);
        actionRow("Nettoyer les noms (@, « (1) », ahatik_)", "Dossiers : « @amine6273 », « amine6273 (1) » et « ahatik_amine6273 » deviennent « amine6273 » (contenu réuni s'il existe ; chiffres et symboles du pseudo gardés). Fichiers : « @amine_12.jpg » / « ahatik_amine_12.jpg » → « amine_12.jpg » (nom pris : _1, _2…). Dossiers d'applis et épinglés jamais touchés.",
                this::stripAtFolders);
        actionRow("Enlever « ahatik_ » au début des fichiers", "« ahatik_amine6273.jpg » → « amine6273.jpg », « ahatik__amine.jpg » → « _amine.jpg ». Toute la galerie (sauf coffre) ; aperçu avant, nom pris : _1, _2…",
                this::stripAppPrefixFiles);
        actionRow("Créer des dossiers selon le pseudo", "Toute la galerie ou un dossier : le pseudo est pris dans le nom de chaque photo et vidéo (ahatik_amine6273.jpg → amine6273, _amine27732.mp4 → _amine27732, amine_72847282.mp4 → amine). Chiffres et symboles du pseudo gardés ; « ahatik_ » et le @ enlevés. Les noms sans pseudo (IMG, Snapchat…) et les captures / enregistrements d'écran ne sont jamais touchés. Rangé dans le dossier exact du pseudo (ou créé), renommé « amine (00001)_plage » en gardant vos mots-clés ; vous vérifiez avant.",
                this::pickFolderByName);

        section("Onglets");
        switchRow("Vidéos dans l'onglet Photos", "Affiche aussi les vidéos avec les photos.",
                () -> includeVideos, () -> {
                    includeVideos = !includeVideos;
                    saveBool("inc_video", includeVideos);
                    refreshSettings();
                });
        switchRow("Photos classées par dossiers", "L'onglet Photos montre vos dossiers au lieu d'une grille de toutes les photos.",
                () -> photosFolders, () -> {
                    photosFolders = !photosFolders;
                    saveBool("photos_folders", photosFolders);
                    refreshSettings();
                });
        switchRow("Vidéos classées par dossiers", "L'onglet Vidéos montre vos dossiers au lieu d'une grille de toutes les vidéos.",
                () -> videosFolders, () -> {
                    videosFolders = !videosFolders;
                    saveBool("videos_folders", videosFolders);
                    refreshSettings();
                });

        section("Organisation");
        actionRow("Nouvel album", "Un album regroupe plusieurs de vos dossiers ; il s'affiche tout en haut, dans « Mes albums ». Rien n'est déplacé.", this::newAlbumGroup);
        actionRow("Nouveau dossier", "Crée un vrai dossier dans « Images ».", this::createAlbum);
        actionRow("Corbeille", trashSummary(), this::openTrash);
        settings.get(settings.size() - 1).descSup = this::trashSummary;   // recompté à chaque retour (vider → 0)
        actionRow("Actualiser la bibliothèque", "Relit toutes les photos et vidéos du téléphone.", this::reload);

        section("Aide");
        actionRow("Boutons et gestes", "Comment utiliser la galerie et le lecteur.", () -> Guide.show(this));
        actionRow("Journal de diagnostic", "En cas de problème : copiez-le et envoyez-le au développeur.", this::showJournal);
        actionRow("À propos", "Version et confidentialité.", this::showAbout);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(4), 0, dp(24));

        // recherche dans les réglages
        final EditText ss = new EditText(this);
        ss.setHint("🔍  Rechercher un réglage");
        ss.setHintTextColor(Ui.MUTED);
        ss.setTextColor(Ui.TEXT);
        ss.setTextSize(15);
        ss.setSingleLine(true);
        ss.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        ss.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        ss.setBackground(Ui.rect(this, Ui.CARD, 22));
        ss.setPadding(dp(18), dp(12), dp(18), dp(12));
        ss.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { filterSettings(e.toString()); }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(12), dp(10), dp(12), dp(2));
        list.addView(ss, sp);
        settingsNoResult = new TextView(this);
        settingsNoResult.setTextColor(Ui.MUTED);
        settingsNoResult.setTextSize(14);
        settingsNoResult.setPadding(dp(24), dp(20), dp(24), 0);
        settingsNoResult.setVisibility(View.GONE);
        list.addView(settingsNoResult);

        Setting curSection = null;
        for (final Setting s : settings) {
            if (s.header != null) {
                curSection = s;
                // dossier de réglages : une ligne, toucher = ouvrir / fermer
                LinearLayout hr = new LinearLayout(this);
                hr.setGravity(Gravity.CENTER_VERTICAL);
                hr.setPadding(dp(18), dp(14), dp(16), dp(14));
                hr.setBackground(Ui.rect(this, Ui.CARD, 16));
                TextView h = new TextView(this);
                h.setText("📁  " + s.header);
                h.setTextColor(Ui.TEXT);
                h.setTextSize(16);
                h.setTypeface(null, Typeface.BOLD);
                hr.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
                s.headerCount = new TextView(this);
                s.headerCount.setTextColor(Ui.MUTED);
                s.headerCount.setTextSize(14);
                hr.addView(s.headerCount);
                final Setting sec = s;
                hr.setOnClickListener(v -> {
                    if (!openSections.remove(sec.header)) openSections.add(sec.header);
                    prefs().edit().putStringSet("settings_open", new java.util.HashSet<>(openSections)).apply();
                    filterSettings(settingsFilter);
                });
                LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
                hl.setMargins(dp(12), dp(8), dp(12), dp(4));
                list.addView(hr, hl);
                s.view = hr;
                continue;
            }
            if (curSection != null) curSection.count++;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(18), dp(14), dp(16), dp(14));
            row.setBackground(Ui.rect(this, Ui.CARD, 16));
            row.setOnClickListener(v -> s.action.run());
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView t = new TextView(this);
            t.setText(s.title);
            t.setTextColor(Ui.TEXT);
            t.setTextSize(16);
            col.addView(t);
            if (s.desc != null) {
                TextView d = new TextView(this);
                d.setText(s.desc);
                d.setTextColor(Ui.MUTED);
                d.setTextSize(13);
                d.setPadding(0, dp(3), 0, 0);
                col.addView(d);
                s.descView = d;
            }
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            if (s.toggle != null) {
                s.sw = new Switch(this);
                s.sw.setClickable(false);
                s.sw.setFocusable(false);
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
                sl.leftMargin = dp(12);
                row.addView(s.sw, sl);
            } else if (s.value != null) {
                s.valueView = new TextView(this);
                s.valueView.setTextColor(Ui.ACCENT);
                s.valueView.setTextSize(14);
                s.valueView.setGravity(Gravity.END);
                s.valueView.setMaxWidth(dp(130));
                s.valueView.setPadding(dp(12), 0, 0, 0);
                row.addView(s.valueView, new LinearLayout.LayoutParams(-2, -2));
            } else {
                TextView chev = new TextView(this);
                chev.setText("›");
                chev.setTextColor(Ui.MUTED);
                chev.setTextSize(24);
                chev.setPadding(dp(12), 0, 0, 0);
                row.addView(chev);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(dp(12), dp(4), dp(12), dp(4));
            list.addView(row, lp);
            s.view = row;
            s.section = curSection;
        }
        settingsView.addView(list);
        openSections.clear();
        openSections.addAll(prefs().getStringSet("settings_open", new java.util.HashSet<>()));
        filterSettings("");
        refreshSettings();
    }

    /** Filtre les réglages (titre, description, nom de section ; sans accents ni majuscules). */
    private void filterSettings(String q) {
        settingsFilter = q;
        String f = ScreenSort.fold(q.trim());
        java.util.Set<Setting> shownSections = new java.util.HashSet<>();
        int shown = 0;
        for (Setting s : settings) {
            if (s.header != null || s.view == null) continue;
            boolean secMatch = s.section != null && ScreenSort.fold(s.section.header).contains(f);
            boolean ok;
            if (f.isEmpty()) ok = s.section == null || openSections.contains(s.section.header);   // dossier fermé : caché
            else ok = secMatch || ScreenSort.fold(s.title + " " + (s.desc != null ? s.desc : "")).contains(f);
            s.view.setVisibility(ok ? View.VISIBLE : View.GONE);
            if (ok) { shown++; if (s.section != null) shownSections.add(s.section); }
        }
        for (Setting s : settings) {
            if (s.header != null && s.view != null) {
                s.view.setVisibility(f.isEmpty() || shownSections.contains(s) ? View.VISIBLE : View.GONE);
                boolean open = !f.isEmpty() || openSections.contains(s.header);
                if (s.headerCount != null) s.headerCount.setText(s.count + "  " + (open ? "▾" : "›"));
            }
        }
        settingsNoResult.setText("Aucun réglage pour « " + q.trim() + " »");
        settingsNoResult.setVisibility(!f.isEmpty() && shown == 0 ? View.VISIBLE : View.GONE);
    }

    private void refreshSettings() {
        for (Setting s : settings) {
            if (s.sw != null) s.sw.setChecked(s.toggle.get());
            if (s.valueView != null) s.valueView.setText(s.value.get());
            if (s.descView != null && s.descSup != null) s.descView.setText(s.descSup.get());
        }
    }

    private void showAbout() {
        String v = "";
        try {
            v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) { }
        new AlertDialog.Builder(this)
                .setTitle("Galerie")
                .setMessage("Version " + v + "\n\nVos photos et vidéos restent sur votre téléphone : "
                        + "l'application n'envoie aucune donnée et n'utilise pas Internet.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void chooseColumns() {
        final int[] values = {2, 3, 4, 5, 6};
        String[] labels = new String[values.length];
        int checked = 2;
        for (int i = 0; i < values.length; i++) {
            labels[i] = values[i] + " par ligne";
            if (values[i] == cols) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Taille de la grille")
                .setSingleChoiceItems(labels, checked, (d, w) -> {
                    cols = values[w];
                    prefs().edit().putInt("cols", cols).apply();
                    refreshSettings();
                    rebuildRows();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    static String randomKindName(int k) {
        return k == 0 ? "Vidéos seulement" : k == 1 ? "Photos seulement" : "Photos et vidéos";
    }

    private void chooseEditSave() {
        final String[] labels = {MediaEdit.saveModeName(0), MediaEdit.saveModeName(1), MediaEdit.saveModeName(2)};
        new AlertDialog.Builder(this)
                .setTitle("Rogner et couper : enregistrement")
                .setSingleChoiceItems(labels, MediaEdit.saveMode(this), (d, w) -> {
                    prefs().edit().putInt("edit_save", w).apply();
                    refreshSettings();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    private void chooseRandomKind() {
        final String[] labels = {"Vidéos seulement", "Photos seulement", "Photos et vidéos (les deux)"};
        new AlertDialog.Builder(this)
                .setTitle("L'aléatoire ouvre…")
                .setSingleChoiceItems(labels, randomKind, (d, w) -> {
                    randomKind = w;
                    prefs().edit().putInt("random_kind", w).apply();
                    refreshSettings();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    private void chooseSort() {
        final String[] labels = new String[8];
        for (int i = 0; i < 8; i++) labels[i] = sortName(i / 2, i % 2 == 1);
        new AlertDialog.Builder(this)
                .setTitle("Trier par")
                .setSingleChoiceItems(labels, sortMode * 2 + (sortRev ? 1 : 0), (d, w) -> {
                    sortMode = w / 2;
                    sortRev = w % 2 == 1;
                    prefs().edit().putInt("sort_mode", sortMode).putBoolean("sort_rev", sortRev).apply();
                    refreshSettings();
                    rebuildRows();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    private void chooseDelay() {
        final int[] values = {0, 5, 10};
        int checked = photoDelay == 5 ? 1 : photoDelay == 10 ? 2 : 0;
        new AlertDialog.Builder(this)
                .setTitle("Passage automatique des images")
                .setSingleChoiceItems(new String[]{"Désactivé", "5 secondes", "10 secondes"}, checked, (d, w) -> {
                    photoDelay = values[w];
                    prefs().edit().putInt("photo_delay", photoDelay).apply();
                    refreshSettings();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    private void chooseTap(final boolean left) {
        String[] labels = new String[Taps.COUNT];
        for (int i = 0; i < Taps.COUNT; i++) labels[i] = Taps.label(i);
        new AlertDialog.Builder(this)
                .setTitle(left ? "Double-tap à gauche" : "Double-tap à droite")
                .setSingleChoiceItems(labels, left ? tapLeft : tapRight, (d, w) -> {
                    if (left) tapLeft = w; else tapRight = w;
                    Taps.save(prefs(), tapLeft, tapRight);
                    refreshSettings();
                    d.dismiss();
                })
                .setNegativeButton("Fermer", null)
                .show();
    }

    private void swapTaps() {
        int t = tapLeft;
        tapLeft = tapRight;
        tapRight = t;
        Taps.save(prefs(), tapLeft, tapRight);
        refreshSettings();
        toast("Gauche : " + Taps.shortLabel(tapLeft) + " · Droite : " + Taps.shortLabel(tapRight));
    }

    private void showJournal() {
        final String txt = CrashLog.read();
        TextView tv = new TextView(this);
        tv.setText(txt);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(16), dp(8), dp(16), dp(8));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("Journal de diagnostic")
                .setView(sv)
                .setPositiveButton("Copier", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("journal", txt));
                    toast("Copié");
                })
                .setNeutralButton("Effacer", (d, w) -> CrashLog.clear())
                .setNegativeButton("Fermer", null)
                .show();
    }

    // ================================================================== grille

    private static class SquareFrame extends FrameLayout {
        SquareFrame(Context c) { super(c); }

        @Override
        protected void onMeasure(int w, int h) { super.onMeasure(w, w); }
    }

    private static class HeaderVH extends RecyclerView.ViewHolder {
        TextView text, act;
        HeaderVH(View v) { super(v); }
    }

    private static class MediaVH extends RecyclerView.ViewHolder {
        ImageView image;
        TextView badge, check;
        ImageView fav;
        View dim;
        TextView name, info;   // liste détaillée seulement
        MediaVH(View v) { super(v); }
    }

    private static class AlbumVH extends RecyclerView.ViewHolder {
        ImageView image, more;
        TextView name, count;
        AlbumVH(View v) { super(v); }
    }

    private final SimpleDateFormat fmtList = new SimpleDateFormat("d MMM yyyy", Locale.FRANCE);

    // ---- actions communes (grille et liste)

    private void onAlbumClick(int p) {
        if (p < 0 || p >= rows.size()) return;
        if (rows.get(p).group != null) { openGroupView(rows.get(p).group); return; }
        if (selectingAlbums) { toggleAlbum(rows.get(p).album.path, p); return; }
        // depuis une recherche : le retour ramènera là où l'on était avant de chercher
        listStateBeforeAlbum = searchBar.getVisibility() == View.VISIBLE ? listStateBeforeSearch : glm.onSaveInstanceState();
        listStateBeforeSearch = null;
        openAlbum = rows.get(p).album.path;
        filter = F_ALL;
        if (searchBar.getVisibility() == View.VISIBLE) closeSearchQuiet();
        rebuildRows();
        glm.scrollToPosition(0);
    }

    /** Sélection de dossiers : ouvre la grille complète du dossier, les dossiers restent cochés (retour = liste). */
    private void peekAlbum(int p) {
        if (p < 0 || p >= rows.size()) return;
        MediaRepo.Album a = rows.get(p).album;
        if (a.items.isEmpty()) { toast("Dossier vide"); return; }
        listStateBeforeAlbum = searchBar.getVisibility() == View.VISIBLE ? listStateBeforeSearch : glm.onSaveInstanceState();
        listStateBeforeSearch = null;
        if (searchBar.getVisibility() == View.VISIBLE) closeSearchQuiet();
        showBar(BAR_SELECT);
        openAlbum = a.path;
        filter = F_ALL;
        rebuildRows();
        glm.scrollToPosition(0);
        updateSelCount();
    }

    private void onAlbumLong(int p) {
        if (p < 0 || p >= rows.size()) return;
        if (rows.get(p).group != null) { openGroupView(rows.get(p).group); return; }
        if (selecting && !selectingAlbums) { onAlbumClick(p); return; } // photos en cours de sélection : on ouvre le dossier
        if (!selectingAlbums) startAlbumSelection(rows.get(p).album.path);
        else toggleAlbum(rows.get(p).album.path, p);
    }

    private void onMediaClick(int p) {
        if (p < 0 || p >= rows.size()) return;
        MediaItem m = rows.get(p).media;
        if (selecting) toggle(m, p);
        else openViewer(visibleMedia, Math.max(0, visibleMedia.indexOf(m)));
    }

    /** Appui long : sélectionne, puis on peut glisser le doigt pour cocher (ou décocher) d'autres éléments. */
    private void onMediaLong(int p) {
        if (p < 0 || p >= rows.size()) return;
        if (selectingAlbums) { toast("Revenez à la liste pour continuer la sélection de dossiers"); return; }
        MediaItem m = rows.get(p).media;
        if (!selecting) {
            startSelection(m, p);
            startDrag(p, true);
        } else {
            rv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            startDrag(p, !selected.contains(m));
        }
    }

    private class GridAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        @Override
        public int getItemViewType(int position) {
            int t = rows.get(position).type;
            if (t == T_ALBUM && albumGrid) return T_ALBUM_GRID;
            if (t == T_MEDIA && mediaList) return T_MEDIA_LIST;
            return t;
        }

        @Override
        public int getItemCount() { return rows.size(); }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            if (type == T_HEADER) return makeHeader();
            if (type == T_GROUPS) return makeGroupsBand();
            if (type == T_ALBUM) return makeAlbumRow();
            if (type == T_ALBUM_GRID) return makeAlbumTile();
            if (type == T_MEDIA_LIST) return makeMediaRow();
            return makeMediaTile();
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            Row r = rows.get(position);
            if (holder instanceof GroupsVH) bindGroupsBand((GroupsVH) holder, r);
            else if (holder instanceof HeaderVH) bindHeader((HeaderVH) holder, r, position);
            else if (holder instanceof AlbumVH) bindAlbum((AlbumVH) holder, r);
            else if (holder instanceof MediaVH) bindMedia((MediaVH) holder, r);
        }
    }

    // ------------------------------------------------------------------ bande « Mes albums » (groupes)

    private static final class GroupsVH extends RecyclerView.ViewHolder {
        LinearLayout strip;
        GroupsVH(View v) { super(v); }
    }

    private GroupsVH makeGroupsBand() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        col.setPadding(0, dp(10), 0, dp(26));   // espace avant les autres dossiers
        TextView t = new TextView(this);
        t.setText("Mes albums");
        t.setTextColor(Ui.TEXT);
        t.setTextSize(22);
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(dp(16), 0, dp(16), dp(10));
        col.addView(t);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setPadding(dp(10), 0, dp(10), 0);
        hs.addView(strip);
        col.addView(hs);
        GroupsVH vh = new GroupsVH(col);
        vh.strip = strip;
        return vh;
    }

    private void bindGroupsBand(GroupsVH vh, Row r) {
        vh.strip.removeAllViews();
        int side = dp(116);
        for (final Row g : r.groups) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(6), 0, dp(6), 0);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.rect(this, Ui.CARD, 18));
            iv.setClipToOutline(true);
            if (g.cover != null) thumbs.load(g.cover, iv);
            else { iv.setImageResource(R.drawable.ic_folder); iv.setColorFilter(Ui.MUTED); iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE); }
            card.addView(iv, new LinearLayout.LayoutParams(side, side));
            TextView nm = new TextView(this);
            nm.setText(g.group);
            nm.setTextColor(Ui.ACCENT);
            nm.setTextSize(15);
            nm.setTypeface(null, Typeface.BOLD);
            nm.setSingleLine(true);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            nm.setMaxWidth(side);
            nm.setPadding(dp(2), dp(6), 0, 0);
            card.addView(nm);
            TextView ct = new TextView(this);
            ct.setText(g.text);
            ct.setTextColor(Ui.MUTED);
            ct.setTextSize(12);
            ct.setPadding(dp(2), 0, 0, 0);
            card.addView(ct);
            card.setOnClickListener(v -> openGroupView(g.group));
            card.setOnLongClickListener(v -> { groupMenu(v, g.group); return true; });
            vh.strip.addView(card);
        }
        LinearLayout add = new LinearLayout(this);   // « + » : comment ajouter un album
        add.setOrientation(LinearLayout.VERTICAL);
        add.setPadding(dp(6), 0, dp(6), 0);
        TextView plus = new TextView(this);
        plus.setText("+");
        plus.setTextSize(36);
        plus.setTextColor(Ui.MUTED);
        plus.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable dg = Ui.rect(this, 0x00000000, 18);
        dg.setStroke(dp(2), 0xFF3A3F49);
        plus.setBackground(dg);
        add.addView(plus, new LinearLayout.LayoutParams(side, side));
        TextView an = new TextView(this);
        an.setText("Nouvel album");
        an.setTextColor(Ui.MUTED);
        an.setTextSize(14);
        an.setPadding(dp(2), dp(6), 0, 0);
        add.addView(an);
        add.setOnClickListener(v -> newAlbumGroup());   // nom, puis les dossiers à cocher
        vh.strip.addView(add);
    }

    private HeaderVH makeHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(14), dp(4), dp(4));
        row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        final HeaderVH vh = new HeaderVH(row);
        vh.text = new TextView(this);
        vh.text.setTextColor(Ui.TEXT);
        vh.text.setTextSize(14);
        vh.text.setTypeface(null, Typeface.BOLD);
        row.addView(vh.text, new LinearLayout.LayoutParams(0, -2, 1));
        vh.act = new TextView(this);
        vh.act.setTextSize(13);
        vh.act.setPadding(dp(12), dp(8), dp(8), dp(8));
        vh.act.setOnClickListener(v -> {
            int p = vh.getBindingAdapterPosition();
            if (p >= 0 && p < rows.size()) toggleSection(p);
        });
        row.addView(vh.act);
        return vh;
    }

    private void bindHeader(HeaderVH vh, Row r, int position) {
        vh.text.setText(r.text);
        if (!r.selectable) { vh.act.setVisibility(View.GONE); return; }
        vh.act.setVisibility(View.VISIBLE);
        boolean all = selecting && !sectionItems(position).isEmpty() && selected.containsAll(sectionItems(position));
        vh.act.setText(all ? "✓ Tout coché" : "Sélectionner");
        vh.act.setTextColor(all ? Ui.ACCENT : Ui.MUTED);
    }

    private AlbumVH makeAlbumRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(6), dp(0), dp(6));
        row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        final AlbumVH vh = new AlbumVH(row);
        vh.image = new ImageView(this);
        vh.image.setBackground(Ui.rect(this, Ui.CARD, 14));
        vh.image.setClipToOutline(true);
        row.addView(vh.image, new LinearLayout.LayoutParams(dp(72), dp(72)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), 0, dp(8), 0);
        vh.name = new TextView(this);
        vh.name.setTextColor(Ui.TEXT);
        vh.name.setTextSize(16);
        vh.name.setSingleLine(true);
        vh.name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(vh.name);
        vh.count = new TextView(this);
        vh.count.setTextColor(Ui.MUTED);
        vh.count.setTextSize(13);
        vh.count.setSingleLine(true);
        col.addView(vh.count);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        vh.more = new ImageView(this);
        vh.more.setImageResource(R.drawable.ic_more);
        vh.more.setColorFilter(0xFFB6BBC4);
        vh.more.setPadding(dp(12), dp(14), dp(12), dp(14));
        row.addView(vh.more, new LinearLayout.LayoutParams(dp(48), dp(52)));
        wireAlbum(vh, row);
        return vh;
    }

    /** Dossier en tuile (grille) : miniature carrée, nom et nombre dessous, ⋮ dans le coin. */
    private AlbumVH makeAlbumTile() {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(4), dp(4), dp(4), dp(8));
        tile.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        final AlbumVH vh = new AlbumVH(tile);
        SquareFrame sq = new SquareFrame(this);
        vh.image = new ImageView(this);
        vh.image.setBackground(Ui.rect(this, Ui.CARD, 12));
        vh.image.setClipToOutline(true);
        sq.addView(vh.image, new FrameLayout.LayoutParams(-1, -1));
        vh.more = new ImageView(this);
        vh.more.setImageResource(R.drawable.ic_more);
        vh.more.setColorFilter(Color.WHITE);
        vh.more.setBackground(Ui.rect(this, 0x66000000, 12));
        vh.more.setPadding(dp(4), dp(4), dp(4), dp(4));
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.TOP | Gravity.END);
        ml.setMargins(0, dp(4), dp(4), 0);
        sq.addView(vh.more, ml);
        tile.addView(sq, new LinearLayout.LayoutParams(-1, -2));
        vh.name = new TextView(this);
        vh.name.setTextColor(Ui.TEXT);
        vh.name.setTextSize(albumCols >= 5 ? 12 : 14);
        vh.name.setSingleLine(true);
        vh.name.setEllipsize(TextUtils.TruncateAt.END);
        vh.name.setPadding(dp(2), dp(4), dp(2), 0);
        tile.addView(vh.name);
        vh.count = new TextView(this);
        vh.count.setTextColor(Ui.MUTED);
        vh.count.setTextSize(11);
        vh.count.setSingleLine(true);
        vh.count.setEllipsize(TextUtils.TruncateAt.END);
        vh.count.setPadding(dp(2), 0, dp(2), 0);
        tile.addView(vh.count);
        wireAlbum(vh, tile);
        return vh;
    }

    private void wireAlbum(final AlbumVH vh, View clickable) {
        clickable.setOnClickListener(v -> onAlbumClick(vh.getBindingAdapterPosition()));
        clickable.setOnLongClickListener(v -> { onAlbumLong(vh.getBindingAdapterPosition()); return true; });
        // miniature : pendant une sélection de dossiers, voir le contenu sans perdre la sélection
        vh.image.setOnClickListener(v -> {
            int p = vh.getBindingAdapterPosition();
            if (p < 0 || p >= rows.size()) return;
            if (p >= 0 && p < rows.size() && rows.get(p).group != null) { openGroupView(rows.get(p).group); return; }
            if (selectingAlbums) peekAlbum(p); else onAlbumClick(p);
        });
        vh.image.setOnLongClickListener(v -> { onAlbumLong(vh.getBindingAdapterPosition()); return true; });
        vh.more.setOnClickListener(v -> {
            int p = vh.getBindingAdapterPosition();
            if (p >= 0 && p < rows.size()) {
                if (rows.get(p).group != null) groupMenu(vh.more, rows.get(p).group);
                else albumMenu(vh.more, rows.get(p).album);
            }
        });
    }

    private void bindAlbum(AlbumVH vh, Row r) {
        boolean asel = r.group == null && selectingAlbums && selectedAlbums.contains(r.album.path);
        String nm = r.group != null ? "📁 " + r.group : Pins.is(this, r.album.path) ? "📌 " + r.album.name : r.album.name;
        vh.name.setText(selectingAlbums && r.group == null ? (asel ? "☑  " : "☐  ") + nm : nm);
        vh.itemView.setBackground(asel ? Ui.rect(this, Ui.accentA(0x33), 12) : null);
        vh.more.setVisibility(selectingAlbums ? View.INVISIBLE : View.VISIBLE);
        vh.count.setText(r.text);
        vh.count.setTextColor(Ui.MUTED);
        if (selecting && !selected.isEmpty()) {
            // combien de photos / vidéos de ce dossier sont déjà cochées
            int n = 0;
            String pre = r.album.path + "/";
            for (MediaItem m : selected) if (m.path.startsWith(pre) && m.path.indexOf('/', pre.length()) < 0) n++;
            if (n > 0) {
                vh.count.setText("✓ " + n + (n > 1 ? " cochés" : " coché") + "  ·  " + r.text);
                vh.count.setTextColor(Ui.ACCENT);
                vh.itemView.setBackground(Ui.rect(this, Ui.accentA(0x22), 12));
            }
        }
        if (r.cover != null) {
            boolean grid = albumGrid;
            vh.image.setScaleType(thumbsOriginal && !grid ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            vh.image.clearColorFilter();
            thumbs.load(r.cover, vh.image);
        } else {
            vh.image.setTag(null);
            vh.image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            vh.image.setImageResource(R.drawable.ic_folder);
            vh.image.setColorFilter(Ui.MUTED);
        }
    }

    private MediaVH makeMediaTile() {
        SquareFrame sq = new SquareFrame(this);
        sq.setPadding(dp(2), dp(2), dp(2), dp(2));
        sq.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        final MediaVH vh = new MediaVH(sq);
        vh.image = new ImageView(this);
        vh.image.setBackground(Ui.rect(this, Ui.CARD, 8));
        vh.image.setClipToOutline(true);
        sq.addView(vh.image, new FrameLayout.LayoutParams(-1, -1));
        vh.dim = new View(this);
        android.graphics.drawable.GradientDrawable dg = Ui.rect(this, Ui.accentA(0x66), 8);
        dg.setStroke(dp(2), Ui.ACCENT);
        vh.dim.setBackground(dg);
        sq.addView(vh.dim, new FrameLayout.LayoutParams(-1, -1));
        vh.badge = new TextView(this);
        vh.badge.setTextColor(Color.WHITE);
        vh.badge.setTextSize(11);
        vh.badge.setBackground(Ui.rect(this, 0x99000000, 10));
        vh.badge.setPadding(dp(6), dp(2), dp(7), dp(2));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        bl.setMargins(0, 0, dp(6), dp(6));
        sq.addView(vh.badge, bl);
        vh.check = makeCheck();
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.START);
        cl.setMargins(dp(6), dp(6), 0, 0);
        sq.addView(vh.check, cl);
        vh.fav = makeFav();
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP | Gravity.END);
        fl.setMargins(0, dp(6), dp(6), 0);
        sq.addView(vh.fav, fl);
        wireMedia(vh, sq);
        return vh;
    }

    /** Média en liste détaillée : case, miniature, nom, date · taille · durée. */
    private MediaVH makeMediaRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(4), dp(8), dp(4));
        row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        final MediaVH vh = new MediaVH(row);
        vh.check = makeCheck();
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(24), dp(24));
        cl.setMargins(dp(4), 0, dp(8), 0);
        row.addView(vh.check, cl);
        FrameLayout thumb = new FrameLayout(this);
        vh.image = new ImageView(this);
        vh.image.setBackground(Ui.rect(this, Ui.CARD, 8));
        vh.image.setClipToOutline(true);
        thumb.addView(vh.image, new FrameLayout.LayoutParams(-1, -1));
        vh.dim = new View(this);
        vh.dim.setBackground(Ui.rect(this, Ui.accentA(0x66), 8));
        thumb.addView(vh.dim, new FrameLayout.LayoutParams(-1, -1));
        row.addView(thumb, new LinearLayout.LayoutParams(dp(60), dp(60)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, dp(6), 0);
        vh.name = new TextView(this);
        vh.name.setTextColor(Ui.TEXT);
        vh.name.setTextSize(14);
        vh.name.setSingleLine(true);
        vh.name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(vh.name);
        vh.info = new TextView(this);
        vh.info.setTextColor(Ui.MUTED);
        vh.info.setTextSize(12);
        vh.info.setSingleLine(true);
        col.addView(vh.info);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        vh.badge = new TextView(this);   // non affiché en liste (la durée est dans la 2e ligne)
        vh.fav = makeFav();
        row.addView(vh.fav, new LinearLayout.LayoutParams(dp(20), dp(20)));
        wireMedia(vh, row);
        return vh;
    }

    private TextView makeCheck() {
        TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        return t;
    }

    private ImageView makeFav() {
        ImageView f = new ImageView(this);
        f.setImageResource(R.drawable.ic_heart_filled);
        f.setColorFilter(0xFFFF5A6E);
        f.setBackground(Ui.rect(this, 0x66000000, 10));
        f.setPadding(dp(3), dp(3), dp(3), dp(3));
        return f;
    }

    private void wireMedia(final MediaVH vh, View clickable) {
        clickable.setOnClickListener(v -> onMediaClick(vh.getBindingAdapterPosition()));
        clickable.setOnLongClickListener(v -> { onMediaLong(vh.getBindingAdapterPosition()); return true; });
    }

    private void bindMedia(MediaVH vh, Row r) {
        MediaItem m = r.media;
        boolean list = vh.name != null;
        vh.image.setScaleType(thumbsOriginal && !list ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        thumbs.load(m, vh.image);
        if (list) {
            vh.name.setText(m.name());
            String info = fmtList.format(new java.util.Date(dateOf(m))) + "  ·  " + FileUtil.formatSize(m.size());
            if (m.video) info += "  ·  ▶ " + (m.duration > 0 ? FileUtil.formatTime((int) m.duration) : "vidéo");
            vh.info.setText(info);
        } else if (m.video) {
            vh.badge.setVisibility(View.VISIBLE);
            vh.badge.setText(m.duration > 0 ? "▶ " + FileUtil.formatTime((int) m.duration) : "▶");
        } else vh.badge.setVisibility(View.GONE);
        vh.fav.setVisibility(Favorites.is(m.path) ? View.VISIBLE : list ? View.INVISIBLE : View.GONE);
        boolean sel = selected.contains(m);
        vh.dim.setVisibility(sel ? View.VISIBLE : View.GONE);
        if (list) vh.itemView.setBackground(sel ? Ui.rect(this, Ui.accentA(0x22), 10) : null);
        if (selecting) {
            vh.check.setVisibility(View.VISIBLE);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(sel ? Ui.ACCENT : 0x55000000);
            g.setStroke(dp(2), Color.WHITE);
            vh.check.setBackground(g);
            vh.check.setText(sel ? "✓" : "");
        } else vh.check.setVisibility(list ? View.GONE : View.GONE);
    }
}
