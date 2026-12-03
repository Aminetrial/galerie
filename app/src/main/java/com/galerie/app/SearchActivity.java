package com.galerie.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Recherche dans les images : par mot (texte écrit dessus, ou contenu : plage, chien…), ou à partir d'une image
 * (images qui se ressemblent). Fonctionne sur l'analyse faite par SearchIndexService.
 */
public class SearchActivity extends Activity {
    private static final int REQ_PICK = 81, COLS = 3;
    private final Handler h = new Handler(Looper.getMainLooper());

    private ThumbLoader thumbs;
    private EditText query;
    private TextView statusView, resultTitle, indexText;
    private Button indexBtn;
    private ProgressBar indexBar;
    private final List<SearchIndex.Hit> hits = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private int token = 0;
    private String similarLabel;   // titre en mode « images qui ressemblent »
    private Runnable lastAction;   // pour relancer la recherche après un renommage
    private String lastQuery;      // recherche par mot en cours (pour 👍 / 👎)
    private TextView fbView;
    private Button upB, downB;
    private final java.util.LinkedHashSet<MediaItem> sel = new java.util.LinkedHashSet<>();
    private LinearLayout selBar;
    private TextView selCount;
    private Button folderBtn;

    private int dp(int v) { return Ui.dp(this, v); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashLog.start(this);
        getWindow().setStatusBarColor(Ui.BAR);
        getWindow().setNavigationBarColor(Ui.BG);
        thumbs = new ThumbLoader(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Ui.BAR);
        top.addView(Ui.iconButton(this, R.drawable.ic_back, v -> finish()), new LinearLayout.LayoutParams(dp(48), dp(56)));
        TextView title = new TextView(this);
        title.setText("Rechercher dans les images");
        title.setTextColor(Ui.TEXT);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(12), dp(8), dp(12), dp(4));

        query = new EditText(this);
        query.setHint("🔍  Un mot : plage, rouge, chien, un pseudo, un texte écrit…");
        query.setHintTextColor(Ui.MUTED);
        query.setTextColor(Ui.TEXT);
        query.setTextSize(16);
        query.setSingleLine(true);
        query.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setBackground(Ui.rect(this, Ui.CARD, 22));
        query.setPadding(dp(18), dp(12), dp(18), dp(12));
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                h.removeCallbacks(runSearch);
                h.postDelayed(runSearch, 300);
            }
        });
        head.addView(query, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(-1, -2);
        el.setMargins(0, dp(8), 0, 0);
        head.addView(engineSwitch(), el);

        Button pick = new Button(this, null, android.R.attr.borderlessButtonStyle);
        pick.setText("🖼  Chercher avec une image…");
        pick.setAllCaps(false);
        pick.setTextSize(15);
        pick.setTypeface(null, Typeface.BOLD);
        pick.setTextColor(0xFF0F1115);
        pick.setBackground(Ui.rect(this, Ui.ACCENT, 22));
        pick.setOnClickListener(v -> pickImage());
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, dp(46));
        pl.setMargins(0, dp(8), 0, 0);
        head.addView(pick, pl);

        // état de l'analyse
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rect(this, Ui.CARD, 14));
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        indexText = new TextView(this);
        indexText.setTextColor(Ui.TEXT);
        indexText.setTextSize(13);
        card.addView(indexText);
        indexBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        indexBar.setVisibility(View.GONE);
        card.addView(indexBar, new LinearLayout.LayoutParams(-1, -2));
        indexBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        indexBtn.setAllCaps(false);
        indexBtn.setTextSize(14);
        indexBtn.setTextColor(Ui.ACCENT);
        indexBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        indexBtn.setPadding(0, 0, 0, 0);
        indexBtn.setOnClickListener(v -> toggleIndex());
        card.addView(indexBtn, new LinearLayout.LayoutParams(-1, dp(40)));
        folderBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        folderBtn.setAllCaps(false);
        folderBtn.setTextSize(14);
        folderBtn.setTextColor(Ui.TEXT);
        folderBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        folderBtn.setPadding(0, 0, 0, 0);
        folderBtn.setText("📁 Analyser seulement des dossiers…");
        folderBtn.setOnClickListener(v -> chooseFolders());
        card.addView(folderBtn, new LinearLayout.LayoutParams(-1, dp(40)));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.setMargins(0, dp(8), 0, 0);
        head.addView(card, cl);

        resultTitle = new TextView(this);
        resultTitle.setTextColor(Ui.ACCENT);
        resultTitle.setTextSize(13);
        resultTitle.setTypeface(null, Typeface.BOLD);
        resultTitle.setPadding(dp(4), dp(12), dp(4), dp(2));
        head.addView(resultTitle);
        fbView = new TextView(this);
        fbView.setTextColor(Ui.ACCENT);
        fbView.setTextSize(13);
        fbView.setPadding(dp(4), dp(2), dp(4), dp(2));
        fbView.setVisibility(View.GONE);
        fbView.setOnClickListener(v -> {
            if (lastQuery == null) return;
            new android.app.AlertDialog.Builder(this)
                    .setMessage("Oublier les exemples 👍 / 👎 donnés pour « " + lastQuery + " » ?")
                    .setPositiveButton("Oublier", (d, w) -> { ClipFeedback.reset(this, lastQuery); search(); })
                    .setNegativeButton("Annuler", null)
                    .show();
        });
        head.addView(fbView);
        statusView = new TextView(this);
        statusView.setTextColor(Ui.MUTED);
        statusView.setTextSize(13);
        statusView.setPadding(dp(4), 0, dp(4), dp(4));
        head.addView(statusView);
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new GridLayoutManager(this, COLS));
        rv.setPadding(dp(8), 0, dp(8), dp(8));
        rv.setClipToPadding(false);
        rv.setItemAnimator(null);
        rv.setAdapter(adapter);
        root.addView(rv, new LinearLayout.LayoutParams(-1, 0, 1));

        selBar = new LinearLayout(this);
        selBar.setOrientation(LinearLayout.HORIZONTAL);
        selBar.setGravity(Gravity.CENTER_VERTICAL);
        selBar.setBackgroundColor(Ui.BAR);
        selBar.setPadding(dp(12), dp(8), dp(12), dp(8));
        selCount = new TextView(this);
        selCount.setTextColor(Ui.TEXT);
        selCount.setTextSize(14);
        selCount.setTypeface(null, Typeface.BOLD);
        selBar.addView(selCount, new LinearLayout.LayoutParams(0, -2, 1));
        Button allB = smallButton("Tout", false);
        allB.setOnClickListener(v -> {
            for (SearchIndex.Hit x : hits) sel.add(x.item);
            refreshSel();
        });
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, dp(42));
        ap.setMargins(0, 0, dp(8), 0);
        selBar.addView(allB, ap);
        upB = smallButton("👍", false);
        upB.setOnClickListener(v -> markSelected(true));
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(-2, dp(42));
        up.setMargins(0, 0, dp(6), 0);
        selBar.addView(upB, up);
        downB = smallButton("👎", false);
        downB.setOnClickListener(v -> markSelected(false));
        LinearLayout.LayoutParams dn = new LinearLayout.LayoutParams(-2, dp(42));
        dn.setMargins(0, 0, dp(8), 0);
        selBar.addView(downB, dn);
        Button words = smallButton("Mots…", true);
        words.setOnClickListener(v -> {
            if (sel.isEmpty()) return;
            KeywordRename.show(this, new ArrayList<>(sel), this::applyRename);
        });
        selBar.addView(words, new LinearLayout.LayoutParams(-2, dp(42)));
        selBar.setVisibility(View.GONE);
        root.addView(selBar, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);

        String q = getIntent().getStringExtra("query");
        String sim = getIntent().getStringExtra("similar_path");
        if (q != null) query.setText(q);
        if (sim != null) similarTo(sim);
        else statusView.setText("Tapez un mot (français ou anglais), ou choisissez une image.");
    }

    private Button smallButton(String t, boolean primary) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(null, Typeface.BOLD);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setTextColor(primary ? 0xFF0F1115 : Ui.TEXT);
        b.setBackground(Ui.rect(this, primary ? Ui.ACCENT : Ui.CARD, 22));
        return b;
    }

    /** 👍 bon exemple / 👎 pas ça, pour la recherche en cours. */
    private void markSelected(boolean good) {
        if (lastQuery == null || sel.isEmpty()) { toast("Faites d'abord une recherche par mot"); return; }
        List<String> paths = new ArrayList<>();
        for (MediaItem m : sel) paths.add(m.path);
        ClipFeedback.mark(this, lastQuery, paths, good);
        toast(paths.size() + (good ? " bon(s) exemple(s) 👍" : " écarté(s) 👎") + " pour « " + lastQuery + " »");
        sel.clear();
        refreshSel();
        search();
    }

    private void showFeedbackLine() {
        if (lastQuery == null) { fbView.setVisibility(View.GONE); return; }
        ClipFeedback.Ex ex = ClipFeedback.get(this, lastQuery);
        if (ex.pos.isEmpty() && ex.neg.isEmpty()) {
            fbView.setText("Astuce : appui long sur des images → 👍 bons exemples / 👎 pas ça, pour affiner « " + lastQuery + " ».");
            fbView.setTextColor(Ui.MUTED);
        } else {
            fbView.setText("Exemples pour « " + lastQuery + " » : " + ex.pos.size() + " 👍 · " + ex.neg.size() + " 👎   (toucher pour oublier)");
            fbView.setTextColor(Ui.ACCENT);
        }
        fbView.setVisibility(View.VISIBLE);
    }

    private void refreshSel() {
        adapter.notifyDataSetChanged();
        selBar.setVisibility(sel.isEmpty() ? View.GONE : View.VISIBLE);
        upB.setVisibility(lastQuery != null ? View.VISIBLE : View.GONE);
        downB.setVisibility(lastQuery != null ? View.VISIBLE : View.GONE);
        selCount.setText(sel.size() + (sel.size() > 1 ? " sélectionnés" : " sélectionné"));
    }

    @Override
    public void onBackPressed() {
        if (!sel.isEmpty()) { sel.clear(); refreshSel(); return; }
        super.onBackPressed();
    }

    /** Renomme les images choisies (mots-clés), met la galerie à jour, puis relance la recherche. */
    private void applyRename(final List<String[]> plan) {
        statusView.setText("Renommage de " + plan.size() + " fichier(s)…");
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            final List<String[]> done = new ArrayList<>();
            for (String[] p : plan) {
                File src = new File(p[0]), dst = new File(p[1]);
                if (!dst.exists() && src.renameTo(dst)) done.add(p);
            }
            h.post(() -> {
                MediaRepo repo = MediaRepo.get();
                java.util.Map<String, MediaItem> byPath = new java.util.HashMap<>();
                for (MediaItem m : repo.all) byPath.put(m.path, m);
                List<String> olds = new ArrayList<>(), news = new ArrayList<>(), touched = new ArrayList<>();
                for (String[] p : done) {
                    MediaItem m = byPath.get(p[0]);
                    if (m != null) repo.moved(m, p[1]);
                    Favorites.rename(p[0], p[1]);
                    SearchIndex.moved(app, p[0], p[1]);
                    olds.add(p[0]);
                    news.add(p[1]);
                    touched.add(p[0]);
                    touched.add(p[1]);
                }
                ScreenSort.renameInCache(app, olds, news);
                MediaRepo.scan(app, touched);
                repo.dirty = true;
                new Thread(() -> SearchIndex.save(app), "index-sauver").start();
                sel.clear();
                refreshSel();
                toast(done.size() + (done.size() > 1 ? " fichiers renommés" : " fichier renommé"));
                if (lastAction != null) lastAction.run();
            });
        }, "renommage-recherche").start();
    }

    /** Analyser seulement les dossiers choisis (plus rapide que tout). */
    private void chooseFolders() {
        if (SearchIndexService.isRunning()) { toast("Une analyse est déjà en cours"); return; }
        final List<MediaRepo.Album> albums = new ArrayList<>(MediaRepo.get().albums);
        java.util.Collections.sort(albums, (a, b) -> a.name.compareToIgnoreCase(b.name));
        if (albums.isEmpty()) return;
        final String[] names = new String[albums.size()];
        for (int i = 0; i < names.length; i++) names[i] = albums.get(i).name + "  (" + albums.get(i).items.size() + ")";
        final boolean[] on = new boolean[names.length];
        new android.app.AlertDialog.Builder(this)
                .setTitle("Analyser quels dossiers ?")
                .setMultiChoiceItems(names, on, (d, w, c) -> on[w] = c)
                .setPositiveButton("Analyser", (d, w) -> {
                    final List<MediaItem> chosen = new ArrayList<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) chosen.addAll(albums.get(i).items);
                    if (chosen.isEmpty()) { toast("Aucun dossier choisi"); return; }
                    startIndex(chosen);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SearchIndexService.listener = () -> h.post(this::updateIndexCard);
        updateIndexCard();
    }

    @Override
    protected void onPause() {
        super.onPause();
        SearchIndexService.listener = null;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        thumbs.shutdown();
    }

    // ------------------------------------------------------------------ analyse

    private boolean clip() { return ClipModel.use(this); }

    private void prepareClip() {
        if (clip()) { if (SearchIndex.clipIdx == null) SearchIndex.clipIdx = ClipIndex.load(getApplicationContext()); }
        else SearchIndex.clipIdx = null;   // moteur rapide : le vecteur mode n'est pas demandé
    }

    private TextView engFast, engMode;

    /** Deux boutons : ⚡ Rapide / 👗 Mode (IA). */
    private View engineSwitch() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        engFast = new TextView(this);
        engMode = new TextView(this);
        for (TextView t : new TextView[]{engFast, engMode}) {
            t.setGravity(Gravity.CENTER);
            t.setTextSize(14);
            t.setTypeface(null, Typeface.BOLD);
            t.setPadding(0, dp(9), 0, dp(9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(2), 0, dp(2), 0);
            row.addView(t, lp);
        }
        engFast.setText("⚡ Rapide");
        engMode.setText("👗 Mode (IA)");
        engFast.setOnClickListener(v -> setEngine(0));
        engMode.setOnClickListener(v -> {
            if (!ClipModel.available(this)) { toast("Modèle mode absent de cette version"); return; }
            setEngine(1);
        });
        paintEngine();
        return row;
    }

    private void paintEngine() {
        boolean m = ClipModel.engine(this) == 1 && ClipModel.available(this);
        engFast.setBackground(Ui.rect(this, m ? Ui.CARD : Ui.ACCENT, 14));
        engFast.setTextColor(m ? Ui.TEXT : 0xFF0F1115);
        engMode.setBackground(Ui.rect(this, m ? Ui.ACCENT : Ui.CARD, 14));
        engMode.setTextColor(m ? 0xFF0F1115 : (ClipModel.available(this) ? Ui.TEXT : Ui.MUTED));
    }

    private void setEngine(int e) {
        ClipModel.setEngine(this, e);
        paintEngine();
        prepareClip();
        updateIndexCard();
        if (lastAction != null) lastAction.run();
    }

    private List<MediaItem> toAnalyze(Map<String, SearchIndex.Entry> idx) {
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem m : MediaRepo.get().all) if (!SearchIndex.isFresh(idx, m)) out.add(m);
        return out;
    }

    private void updateIndexCard() {
        if (isFinishing()) return;
        SearchIndexService.State st = SearchIndexService.state;
        if (st != null && st.running) {
            indexText.setText("Analyse en cours… " + st.done + " / " + st.total
                    + "\nVous pouvez quitter : elle continue (notification). Les résultats s'enrichissent au fur et à mesure.");
            indexBar.setVisibility(View.VISIBLE);
            indexBar.setMax(Math.max(1, st.total));
            indexBar.setProgress(st.done);
            indexBtn.setText("Arrêter l'analyse");
            return;
        }
        indexBar.setVisibility(View.GONE);
        if (!MediaRepo.get().loaded) { indexText.setText("La galerie se charge…"); indexBtn.setText(""); return; }
        new Thread(() -> {
            prepareClip();
            Map<String, SearchIndex.Entry> idx = SearchIndex.load(getApplicationContext());
            final int todo = toAnalyze(idx).size(), total = MediaRepo.get().all.size();
            h.post(() -> {
                if (isFinishing() || SearchIndexService.isRunning()) return;
                String mode = clip() ? "\n👗 Modèle mode actif : tapez une phrase (« robe rouge en cuir », « baskets blanches », « ongles french »)."
                        : "\n⚡ Moteur rapide : nom des fichiers, texte lu, contenu et couleurs.";
                if (todo == 0) {
                    indexText.setText("✓ Toutes vos images sont analysées (" + total + ")." + mode);
                    indexBtn.setText("");
                } else {
                    indexText.setText((total - todo) + " / " + total + " images analysées. "
                            + "L'analyse lit le texte et reconnaît le contenu de chaque image, sur le téléphone (sans Internet)." + mode);
                    indexBtn.setText("▶ Analyser " + todo + (todo > 1 ? " images" : " image") + (total - todo == 0 ? " (la première fois, ça peut prendre un moment)" : ""));
                }
            });
        }, "index-compte").start();
    }

    private void toggleIndex() {
        SearchIndexService.State st = SearchIndexService.state;
        if (st != null && st.running) { st.cancelled = true; return; }
        if (!MediaRepo.get().loaded) return;
        startIndex(new ArrayList<>(MediaRepo.get().all));
    }

    /** Lance l'analyse des éléments donnés qui ne sont pas encore analysés (les plus récents d'abord). */
    private void startIndex(final List<MediaItem> all) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 78);
        }
        new Thread(() -> {
            prepareClip();
            Map<String, SearchIndex.Entry> idx = SearchIndex.load(getApplicationContext());
            List<MediaItem> todo = new ArrayList<>();
            for (MediaItem m : all) if (!SearchIndex.isFresh(idx, m)) todo.add(m);
            // les plus récentes d'abord : ce sont souvent celles qu'on cherche
            java.util.Collections.sort(todo, (a, b) -> Long.compare(b.date, a.date));
            h.post(() -> {
                if (todo.isEmpty()) { toast("Déjà analysé"); updateIndexCard(); return; }
                try {
                    SearchIndexService.start(this, todo);
                } catch (Throwable t) {
                    toast("Impossible de lancer l'analyse");
                }
                h.postDelayed(this::updateIndexCard, 400);
            });
        }, "index-lancer").start();
    }

    // ------------------------------------------------------------------ recherche par mot

    private final Runnable runSearch = this::search;

    private void search() {
        final String q = query.getText().toString().trim();
        similarLabel = null;
        if (q.isEmpty()) {
            lastQuery = null;
            if (fbView != null) fbView.setVisibility(View.GONE);
            hits.clear();
            adapter.notifyDataSetChanged();
            resultTitle.setText("");
            statusView.setText("Tapez un mot (français ou anglais), ou choisissez une image.");
            return;
        }
        lastAction = this::search;
        lastQuery = q;
        final int t = ++token;
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        statusView.setText("Recherche…");
        new Thread(() -> {
            final List<SearchIndex.Hit> r;
            if (clip()) {
                prepareClip();
                // Mode (IA) : uniquement le modèle mode (+ vos mots-clés comme références), rien des autres IA
                r = ClipSearch.search(getApplicationContext(), q, all);
            } else {
                r = SearchIndex.search(getApplicationContext(), q, all);
                ClipFeedback.Ex ex = ClipFeedback.get(getApplicationContext(), q);
                if (!ex.pos.isEmpty() || !ex.neg.isEmpty()) {
                    List<SearchIndex.Hit> kept = new ArrayList<>();
                    java.util.Set<String> inList = new java.util.HashSet<>();
                    for (SearchIndex.Hit x : r) if (!ex.neg.contains(x.item.path)) { kept.add(x); inList.add(x.item.path); }
                    List<SearchIndex.Hit> top = new ArrayList<>();
                    for (MediaItem m : all) if (ex.pos.contains(m.path)) top.add(new SearchIndex.Hit(m, 90f, "👍 exemple"));
                    for (SearchIndex.Hit x : kept) if (!ex.pos.contains(x.item.path)) top.add(x);
                    r.clear();
                    r.addAll(top);
                }
            }
            h.post(() -> {
                if (t != token || isFinishing()) return;
                hits.clear();
                hits.addAll(r);
                adapter.notifyDataSetChanged();
                resultTitle.setText(r.size() + (r.size() > 1 ? " RÉSULTATS" : " RÉSULTAT") + " POUR « " + q.toUpperCase() + " »");
                showFeedbackLine();
                statusView.setText(r.isEmpty()
                        ? "Rien trouvé. Essayez un autre mot, ou en anglais. Les images pas encore analysées ne sont pas cherchées."
                        : "Toucher = ouvrir · appui long = sélectionner (puis « Ajouter des mots… »).");
            });
        }, "recherche").start();
    }

    // ------------------------------------------------------------------ images qui ressemblent

    private void pickImage() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Choisir une image ou une capture"), REQ_PICK);
        } catch (Throwable t) {
            toast("Aucune appli pour choisir une image");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && res == RESULT_OK && data != null && data.getData() != null) similarToUri(data.getData());
    }

    /** Depuis une image de la galerie (lecteur → ⋮ → Images qui ressemblent). */
    private void similarTo(final String path) {
        lastAction = () -> similarTo(path);
        lastQuery = null;
        fbView.setVisibility(View.GONE);
        final int t = ++token;
        query.setText("");
        h.removeCallbacks(runSearch);
        resultTitle.setText("IMAGES QUI RESSEMBLENT À « " + new File(path).getName() + " »");
        statusView.setText("Comparaison…");
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        new Thread(() -> {
            SearchIndex.Entry e = SearchIndex.load(getApplicationContext()).get(path);
            long hash = 0;
            boolean has = false;
            String labels = "";
            byte[] cv = null;
            if (clip()) {
                prepareClip();
                ClipIndex.Rec cr = ClipIndex.load(getApplicationContext()).get(path);
                if (cr != null) cv = cr.v;
            }
            if (e != null && e.mtime == new File(path).lastModified() && (cv != null || !clip())) {
                hash = e.hash; has = e.hasHash; labels = e.labels;
            } else {
                MediaItem m = null;
                for (MediaItem x : all) if (x.path.equals(path)) { m = x; break; }
                if (m == null) { File f = new File(path); m = new MediaItem(-1, path, f.lastModified(), FileUtil.isVideo(f), 0); }
                Bitmap b = SearchIndexService.loadBitmap(m, 640);
                if (b != null) {
                    hash = SearchIndex.dhash(b); has = true;
                    labels = labelBitmap(b);
                    if (clip()) { float[] v = ClipModel.embedImage(getApplicationContext(), b); if (v != null) cv = ClipModel.quantize(v); }
                    b.recycle();
                }
            }
            showSimilar(t, hash, has, labels, path, all, cv);
        }, "ressemblance").start();
    }

    /** Depuis n'importe quelle image choisie (capture, photo d'une autre appli…). */
    private void similarToUri(final Uri uri) {
        lastQuery = null;
        fbView.setVisibility(View.GONE);
        final int t = ++token;
        query.setText("");
        h.removeCallbacks(runSearch);
        resultTitle.setText("IMAGES QUI RESSEMBLENT À L'IMAGE CHOISIE");
        statusView.setText("Comparaison…");
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        new Thread(() -> {
            Bitmap b = null;
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
                int s = 1;
                while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= 640) s *= 2;
                BitmapFactory.Options o2 = new BitmapFactory.Options();
                o2.inSampleSize = s;
                try (InputStream in = getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o2); }
            } catch (Throwable ignored) { }
            if (b == null) {
                h.post(() -> statusView.setText("Impossible d'ouvrir cette image."));
                return;
            }
            long hash = SearchIndex.dhash(b);
            String labels = labelBitmap(b);
            byte[] cv = null;
            if (clip()) { prepareClip(); float[] v = ClipModel.embedImage(getApplicationContext(), b); if (v != null) cv = ClipModel.quantize(v); }
            b.recycle();
            showSimilar(t, hash, true, labels, null, all, cv);
        }, "ressemblance-choix").start();
    }

    private String labelBitmap(Bitmap b) {
        ImageLabeler l = null;
        try {
            l = ImageLabeling.getClient(new ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build());
            List<ImageLabel> r = Tasks.await(l.process(InputImage.fromBitmap(b, 0)), 30, TimeUnit.SECONDS);
            return SearchIndexService.labelsToString(r);
        } catch (Throwable t) {
            return "";
        } finally {
            if (l != null) { try { l.close(); } catch (Throwable ignored) { } }
        }
    }

    private void showSimilar(final int t, long hash, boolean has, String labels, String exclude, List<MediaItem> all, byte[] cv) {
        final List<SearchIndex.Hit> base = SearchIndex.similar(getApplicationContext(), hash, has, labels, exclude, all);
        final List<SearchIndex.Hit> r = new ArrayList<>();
        if (cv != null) {
            r.addAll(ClipSearch.similar(getApplicationContext(), cv, exclude, all));   // Mode IA seul, sans mélange
        } else {
            r.addAll(base);
        }
        h.post(() -> {
            if (t != token || isFinishing()) return;
            hits.clear();
            hits.addAll(r);
            adapter.notifyDataSetChanged();
            similarLabel = "ressemble";
            statusView.setText(r.isEmpty()
                    ? "Aucune image ressemblante parmi les images analysées."
                    : r.size() + (r.size() > 1 ? " images" : " image") + " : d'abord les très ressemblantes, puis celles au même contenu. Appui long = sélectionner.");
        });
    }

    // ------------------------------------------------------------------ grille

    private void open(int pos) {
        ArrayList<String> paths = new ArrayList<>();
        for (SearchIndex.Hit x : hits) paths.add(x.item.path);
        ViewerActivity.sPaths = paths;
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra("index", pos);
        i.putExtra("random", false);
        startActivity(i);
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemCount() { return hits.size(); }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            FrameLayout sq = new FrameLayout(SearchActivity.this) {
                @Override protected void onMeasure(int w, int hh) { super.onMeasure(w, w); }
            };
            sq.setPadding(dp(2), dp(2), dp(2), dp(2));
            sq.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            ImageView iv = new ImageView(SearchActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.rect(SearchActivity.this, Ui.CARD, 8));
            iv.setClipToOutline(true);
            sq.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            TextView why = new TextView(SearchActivity.this);
            why.setTextColor(Color.WHITE);
            why.setTextSize(10);
            why.setBackground(Ui.rect(SearchActivity.this, 0x99000000, 8));
            why.setPadding(dp(5), dp(1), dp(5), dp(1));
            why.setSingleLine(true);
            FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
            wl.setMargins(dp(5), 0, 0, dp(5));
            sq.addView(why, wl);
            TextView dim = new TextView(SearchActivity.this);
            dim.setText("✓");
            dim.setTextColor(Color.WHITE);
            dim.setTextSize(28);
            dim.setTypeface(null, Typeface.BOLD);
            dim.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable dg = Ui.rect(SearchActivity.this, Ui.accentA(0x77), 8);
            dg.setStroke(dp(3), Ui.ACCENT);
            dim.setBackground(dg);
            sq.addView(dim, new FrameLayout.LayoutParams(-1, -1));
            final RecyclerView.ViewHolder vh = new RecyclerView.ViewHolder(sq) { };
            sq.setOnClickListener(v -> {
                int p = vh.getBindingAdapterPosition();
                if (p < 0 || p >= hits.size()) return;
                if (!sel.isEmpty()) {
                    MediaItem m = hits.get(p).item;
                    if (!sel.remove(m)) sel.add(m);
                    refreshSel();
                } else open(p);
            });
            sq.setOnLongClickListener(v -> {
                int p = vh.getBindingAdapterPosition();
                if (p < 0 || p >= hits.size()) return true;
                MediaItem m = hits.get(p).item;
                if (!sel.remove(m)) sel.add(m);
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                refreshSel();
                return true;
            });
            return vh;
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder vh, int pos) {
            FrameLayout sq = (FrameLayout) vh.itemView;
            SearchIndex.Hit x = hits.get(pos);
            thumbs.load(x.item, (ImageView) sq.getChildAt(0));
            TextView why = (TextView) sq.getChildAt(1);
            String w = x.why == null ? "" : x.why;
            if (x.item.video) w = "▶ " + w;
            why.setText(w);
            why.setVisibility(w.isEmpty() ? View.GONE : View.VISIBLE);
            sq.getChildAt(2).setVisibility(sel.contains(x.item) ? View.VISIBLE : View.GONE);
        }
    }
}
