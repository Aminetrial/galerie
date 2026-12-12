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
    private Runnable lastAction;
    private volatile Refine.Out lastRefine;
    private volatile Learn.Out lastLearn;      // 🧠 mini-modèle du mot    // pour la ligne « exemples » (masqués / ajoutés / mot-clé)   // pour relancer la recherche après un renommage
    private String lastQuery;      // recherche par mot en cours (pour 👍 / 👎)
    private TextView fbView;
    private Button upB, downB, wordsB;
    private int viewMode = 0;   // 0 = résultats ; 1 = voir les 👍 ; 2 = voir les 👎 ; 3 = voir les semblables masqués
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
        head.setPadding(dp(10), dp(6), dp(10), dp(2));

        // ligne 1 : recherche + bouton « chercher avec une image »
        LinearLayout qrow = new LinearLayout(this);
        qrow.setOrientation(LinearLayout.HORIZONTAL);
        qrow.setGravity(Gravity.CENTER_VERTICAL);
        query = new EditText(this);
        query.setHint("🔍  robe, blanc, plage, un pseudo…");
        query.setHintTextColor(Ui.MUTED);
        query.setTextColor(Ui.TEXT);
        query.setTextSize(16);
        query.setSingleLine(true);
        query.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setBackground(Ui.rect(this, Ui.CARD, 22));
        query.setPadding(dp(16), dp(10), dp(16), dp(10));
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                h.removeCallbacks(runSearch);
                h.postDelayed(runSearch, 300);
            }
        });
        qrow.addView(query, new LinearLayout.LayoutParams(0, -2, 1));
        TextView pick = new TextView(this);
        pick.setText("🖼");
        pick.setTextSize(20);
        pick.setGravity(Gravity.CENTER);
        pick.setBackground(Ui.rect(this, Ui.CARD, 22));
        pick.setContentDescription("Chercher avec une image");
        pick.setOnClickListener(v -> pickImage());
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(46), dp(46));
        pl.setMargins(dp(8), 0, 0, 0);
        qrow.addView(pick, pl);
        TextView refresh = new TextView(this);   // 🔄 : vos mots-clés / actualiser sur toute la galerie
        refresh.setText("🔄");
        refresh.setTextSize(20);
        refresh.setGravity(Gravity.CENTER);
        refresh.setBackground(Ui.rect(this, Ui.CARD, 22));
        refresh.setContentDescription("Actualiser sur toute la galerie");
        refresh.setOnClickListener(v -> refreshAll());
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp(46), dp(46));
        rl.setMargins(dp(8), 0, 0, 0);
        qrow.addView(refresh, rl);
        head.addView(qrow, new LinearLayout.LayoutParams(-1, -2));

        // ligne 2 : moteur
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(-1, -2);
        el.setMargins(0, dp(6), 0, 0);
        head.addView(engineSwitch(), el);

        // ligne 3 : état de l'analyse, en une ligne
        LinearLayout irow = new LinearLayout(this);
        irow.setOrientation(LinearLayout.HORIZONTAL);
        irow.setGravity(Gravity.CENTER_VERTICAL);
        indexText = new TextView(this);
        indexText.setTextColor(Ui.MUTED);
        indexText.setTextSize(12);
        indexText.setSingleLine(true);
        indexText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        irow.addView(indexText, new LinearLayout.LayoutParams(0, -2, 1));
        indexBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        indexBtn.setAllCaps(false);
        indexBtn.setTextSize(13);
        indexBtn.setTypeface(null, Typeface.BOLD);
        indexBtn.setTextColor(Ui.ACCENT);
        indexBtn.setMinWidth(0);
        indexBtn.setMinimumWidth(0);
        indexBtn.setPadding(dp(8), 0, dp(8), 0);
        indexBtn.setOnClickListener(v -> toggleIndex());
        irow.addView(indexBtn, new LinearLayout.LayoutParams(-2, dp(36)));
        folderBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        folderBtn.setAllCaps(false);
        folderBtn.setTextSize(13);
        folderBtn.setTextColor(Ui.TEXT);
        folderBtn.setMinWidth(0);
        folderBtn.setMinimumWidth(0);
        folderBtn.setPadding(dp(8), 0, dp(4), 0);
        folderBtn.setText("📁 Dossiers");
        folderBtn.setOnClickListener(v -> chooseFolders());
        irow.addView(folderBtn, new LinearLayout.LayoutParams(-2, dp(36)));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(-1, -2);
        il.setMargins(dp(4), dp(2), 0, 0);
        head.addView(irow, il);
        // 🆕 : seulement les images trouvées qui n'ont pas encore le mot dans leur nom (à vérifier / nommer)
        newOnlyView = new TextView(this);
        newOnlyView.setTextSize(13);
        newOnlyView.setPadding(dp(12), dp(7), dp(12), dp(7));
        newOnlyView.setOnClickListener(v -> {
            boolean on = !getSharedPreferences("galerie", MODE_PRIVATE).getBoolean("search_only_new", false);
            getSharedPreferences("galerie", MODE_PRIVATE).edit().putBoolean("search_only_new", on).apply();
            styleNewOnly();
            String q0 = query.getText().toString().trim();
            if (q0.isEmpty()) { toast(on ? "🆕 activé : tapez un mot (ex. plage) pour voir ses nouvelles images" : "🆕 désactivé"); return; }
            toast(on ? "🆕 Seulement les images qui n'ont pas encore « " + q0 + " » dans leur nom" : "Toutes les images pour « " + q0 + " »");
            search();   // relance toujours la recherche du mot tapé
        });
        styleNewOnly();
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
        nl.setMargins(dp(2), dp(4), 0, dp(2));
        head.addView(newOnlyView, nl);
        indexBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        indexBar.setVisibility(View.GONE);
        head.addView(indexBar, new LinearLayout.LayoutParams(-1, dp(6)));

        // ligne 4 : titre des résultats + exemples (une ligne chacun)
        resultTitle = new TextView(this);
        resultTitle.setTextColor(Ui.ACCENT);
        resultTitle.setTextSize(13);
        resultTitle.setTypeface(null, Typeface.BOLD);
        resultTitle.setSingleLine(true);
        resultTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        resultTitle.setPadding(dp(4), dp(4), dp(4), 0);
        head.addView(resultTitle);
        fbView = new TextView(this);
        fbView.setTextColor(Ui.ACCENT);
        fbView.setTextSize(12);
        fbView.setMaxLines(2);
        fbView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        fbView.setPadding(dp(4), dp(1), dp(4), dp(1));
        fbView.setVisibility(View.GONE);
        fbView.setOnClickListener(v -> {
            if (lastQuery == null) return;
            if (viewMode != 0) { viewMode = 0; sel.clear(); search(); return; }   // revenir aux résultats
            ClipFeedback.Ex ex = ClipFeedback.get(this, lastQuery);
            Refine.Out ro = lastRefine;
            int hid = ro == null ? 0 : ro.hidden.size();
            int zones = RegionRefs.get(this, lastQuery).size();
            String[] items = {
                    "👍 Voir les bons exemples (" + ex.pos.size() + ")",
                    "👎 Voir les « pas ça » (" + ex.neg.size() + ")",
                    "🙈 Voir les semblables masqués (" + hid + ")",
                    "Oublier tous les exemples de « " + lastQuery + " »",
                    "✂ Voir les zones associées (" + zones + ")"};
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Exemples pour « " + lastQuery + " »")
                    .setItems(items, (d, w) -> {
                        if (w == 4) { showExamples(4); return; }
                        if (w == 3) {
                            new android.app.AlertDialog.Builder(this)
                                    .setMessage("Oublier les exemples 👍 / 👎 donnés pour « " + lastQuery + " » ?")
                                    .setPositiveButton("Oublier", (d2, w2) -> { ClipFeedback.reset(this, lastQuery); search(); })
                                    .setNegativeButton("Annuler", null)
                                    .show();
                        } else showExamples(w + 1);
                    })
                    .show();
        });
        head.addView(fbView);
        statusView = new TextView(this);
        statusView.setTextColor(Ui.MUTED);
        statusView.setTextSize(12);
        statusView.setMaxLines(2);
        statusView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusView.setPadding(dp(4), 0, dp(4), dp(2));
        head.addView(statusView);
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new GridLayoutManager(this, COLS));
        rv.setPadding(dp(6), dp(2), dp(6), dp(8));
        rv.setClipToPadding(false);
        rv.setItemAnimator(null);
        rv.setAdapter(adapter);
        root.addView(rv, new LinearLayout.LayoutParams(-1, 0, 1));

        // barre de sélection : 4 boutons de même largeur, toujours visibles en entier
        selBar = new LinearLayout(this);
        selBar.setOrientation(LinearLayout.HORIZONTAL);
        selBar.setGravity(Gravity.CENTER_VERTICAL);
        selBar.setBackgroundColor(Ui.BAR);
        selBar.setPadding(dp(8), dp(8), dp(8), dp(8));
        selCount = new TextView(this);   // « 3 ✓ · Tout » : toucher = tout sélectionner
        selCount.setTextColor(Ui.TEXT);
        selCount.setTextSize(13);
        selCount.setTypeface(null, Typeface.BOLD);
        selCount.setGravity(Gravity.CENTER);
        selCount.setBackground(Ui.rect(this, Ui.CARD, 20));
        selCount.setOnClickListener(v -> {
            for (SearchIndex.Hit x : hits) sel.add(x.item);
            refreshSel();
        });
        upB = smallButton("🏷 Mot", false);
        upB.setOnClickListener(v -> tagSelected());   // 👍 remplacé : le mot cherché est ajouté au nom des fichiers
        downB = smallButton("👎 Pas ça", false);
        downB.setOnClickListener(v -> markSelected(false));
        Button words = smallButton("🏷 Mots", true);
        wordsB = words;
        words.setOnClickListener(v -> {
            if (sel.isEmpty()) return;
            if (viewMode == 4) {   // zones : retirer celles de ces images
                List<String> ps = new ArrayList<>();
                for (MediaItem m : sel) ps.add(m.path);
                int n = RegionRefs.remove(this, lastQuery, ps);
                toast(n + " zone(s) retirée(s)");
                sel.clear();
                showExamples(4);
                return;
            }
            if (viewMode == 1 || viewMode == 2) {   // voir les exemples : « Retirer » = ni 👍 ni 👎
                List<String> ps = new ArrayList<>();
                for (MediaItem m : sel) ps.add(m.path);
                ClipFeedback.unmark(this, lastQuery, ps);
                toast(ps.size() + " retiré(s) des exemples");
                sel.clear();
                showExamples(viewMode);
                return;
            }
            KeywordRename.show(this, new ArrayList<>(sel), this::applyRename);
        });
        Button moveB = smallButton("📁", false);
        moveB.setOnClickListener(v -> moveSelected());
        for (View b : new View[]{selCount, upB, downB, words, moveB}) {
            if (b instanceof Button) { ((Button) b).setMinWidth(0); ((Button) b).setMinimumWidth(0); ((Button) b).setPadding(dp(4), 0, dp(4), 0); ((Button) b).setTextSize(13); }
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(44), 1);
            bp.setMargins(dp(3), 0, dp(3), 0);
            selBar.addView(b, bp);
        }
        selBar.setVisibility(View.GONE);
        root.addView(selBar, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);

        String q = getIntent().getStringExtra("query");
        String sim = getIntent().getStringExtra("similar_path");
        if (q != null) query.setText(q);
        if (sim != null && getIntent().getBooleanExtra("region", false)) pickRegion(sim);
        else if (sim != null) similarTo(sim);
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

    /** Les mots de la recherche, propres, prêts à mettre dans un nom de fichier. */
    private List<String> queryWords() {
        List<String> out = new ArrayList<>();
        if (lastQuery == null) return out;
        for (String w : lastQuery.trim().split("\\s+")) {
            String c = KeywordRename.clean(w);
            if (!c.isEmpty() && !out.contains(c)) out.add(c);
        }
        return out;
    }

    /**
     * « 🏷 + mot » : le mot cherché est ajouté au nom des images choisies (amine (00004) → amine (00004)_plage).
     * Elles deviennent des exemples permanents (🏷) pour ce mot, visibles partout, et le 🧠 en tient compte.
     */
    private void tagSelected() {
        final List<String> words = queryWords();
        if (words.isEmpty() || sel.isEmpty()) { toast("Faites d'abord une recherche par mot"); return; }
        List<String> known = KeywordRename.words(this);
        boolean changed = false;
        for (String w : words) {
            boolean has = false;
            for (String k : known) if (k.equalsIgnoreCase(w)) { has = true; break; }
            if (!has && known.size() < KeywordRename.MAX_WORDS) { known.add(w); changed = true; }
        }
        if (changed) KeywordRename.saveWords(this, known);   // le mot rejoint votre liste de mots-clés
        List<MediaItem> items = new ArrayList<>(sel);
        List<String> paths = new ArrayList<>();
        for (MediaItem m : items) paths.add(m.path);
        ClipFeedback.unmark(this, lastQuery, paths);          // plus un « pas ça »
        List<String[]> plan = KeywordRename.planAppend(items, words, known);
        if (plan.isEmpty()) {
            toast("Déjà nommées avec « " + android.text.TextUtils.join(" ", words) + " »");
            sel.clear();
            refreshSel();
            return;
        }
        applyRename(plan);
    }

    /** 👍 bon exemple / 👎 pas ça, pour la recherche en cours. */
    private void markSelected(boolean good) {
        if (lastQuery == null || sel.isEmpty()) { toast("Faites d'abord une recherche par mot"); return; }
        List<String> paths = new ArrayList<>();
        for (MediaItem m : sel) paths.add(m.path);
        ClipFeedback.mark(this, lastQuery, paths, good);
        toast(paths.size() + (good ? " bon(s) exemple(s) 👍 : leurs semblables remontent" : " écarté(s) 👎 : leurs semblables sont masqués aussi") + " pour « " + lastQuery + " »");
        sel.clear();
        refreshSel();
        if (viewMode == 1 || viewMode == 2) showExamples(viewMode);   // on reste sur la liste qu'on vérifie
        else search();
    }

    private void showFeedbackLine() {
        if (lastQuery == null) { fbView.setVisibility(View.GONE); return; }
        ClipFeedback.Ex ex = ClipFeedback.get(this, lastQuery);
        Refine.Out ro = lastRefine;
        StringBuilder sb = new StringBuilder();
        if (ro != null && ro.keyword != null && ro.keywordFiles > 0) sb.append("🏷 ").append(ro.keywordFiles).append(" fichier(s) « ").append(ro.keyword).append(" » en tête · ");
        int zn = RegionRefs.get(this, lastQuery).size();
        if (zn > 0) sb.append("✂ ").append(zn).append(" zone(s) · ");
        if (!ex.pos.isEmpty()) sb.append(ex.pos.size()).append(" 👍");
        if (ro != null && ro.addedSimilar > 0) sb.append(" (+").append(ro.addedSimilar).append(" semblables")
                .append(ro.moreSimilar > 0 ? ", " + ro.moreSimilar + " en attente" : "").append(")");
        if (!ex.pos.isEmpty() || (ro != null && ro.addedSimilar > 0)) sb.append(" · ");
        if (!ex.neg.isEmpty()) sb.append(ex.neg.size()).append(" 👎");
        if (ro != null && ro.hiddenSimilar > 0) sb.append(" (+").append(ro.hiddenSimilar).append(" semblables masqués)");
        if (colorDropped > 0) sb.append(sb.length() > 0 ? " · " : "").append("🎨 ").append(colorDropped).append(" pas de la bonne couleur");
        Learn.Out lo = lastLearn;
        if (lo != null && lo.trained) sb.append(sb.length() > 0 ? " · " : "").append("🧠 appris : +").append(lo.added).append(" trouvées")
                .append(lo.removed > 0 ? ", " + lo.removed + " écartées" : "");
        else if (lo != null && lo.nPos < 2 && DinoModel.available(this)) sb.append(sb.length() > 0 ? " · " : "").append("🧠 2 👍 minimum pour apprendre");
        if (ex.pos.isEmpty() && ex.neg.isEmpty()) {
            fbView.setText((sb.length() > 0 ? sb + "\n" : "") + "Appui long → 🏷 + mot (ajoute le mot au nom : exemple permanent) / 👎 Pas ça (masque ses semblables)");
            fbView.setTextColor(sb.length() > 0 ? Ui.ACCENT : Ui.MUTED);
        } else {
            fbView.setText(sb + "   (toucher pour oublier)");
            fbView.setTextColor(Ui.ACCENT);
        }
        fbView.setVisibility(View.VISIBLE);
    }

    private void refreshSel() {
        adapter.notifyDataSetChanged();
        selBar.setVisibility(sel.isEmpty() ? View.GONE : View.VISIBLE);
        upB.setVisibility(lastQuery != null ? View.VISIBLE : View.GONE);
        if (lastQuery != null) {
            String w = lastQuery.trim();
            upB.setText("🏷 + " + (w.length() > 10 ? w.substring(0, 9) + "…" : w));
        }
        downB.setVisibility(lastQuery != null ? View.VISIBLE : View.GONE);
        selCount.setText(sel.size() + " ✓ · Tout");
        if (wordsB != null) {
            wordsB.setText(viewMode == 1 || viewMode == 2 || viewMode == 4 ? "✕ Retirer" : "🏷 Mots");
            wordsB.setVisibility(viewMode == 3 ? View.GONE : View.VISIBLE);
        }
    }

    @Override
    public void onBackPressed() {
        if (!sel.isEmpty()) { sel.clear(); refreshSel(); return; }
        if (viewMode != 0) { viewMode = 0; search(); return; }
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
        if (ViewerActivity.sTaggedFromViewer) {             // mot ajouté depuis la visionneuse : liste à jour
            ViewerActivity.sTaggedFromViewer = false;
            if (lastAction != null) lastAction.run(); else if (lastQuery != null) search();
        }
        SearchIndexService.listener = () -> h.post(() -> {
            updateIndexCard();
            // Inspo : quand l'analyse avance / se termine, la liste se complète
            if (lastQuery != null && sel.isEmpty() && viewMode == 0) {
                SearchIndexService.State st = SearchIndexService.state;
                // Inspo : se complète au fil de l'analyse ; tout mot : relancé à la fin (nouvelles images prises en compte)
                if (isInspo(lastQuery) ? (st == null || !st.running || st.done % 100 == 0) : (refreshPending && (st == null || !st.running))) {
                    refreshPending = false;
                    search();
                    if (!isInspo(lastQuery)) toast("Actualisé : toutes les images analysées sont prises en compte");
                }
            }
        });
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
        // DINOv2 (ressemblance + 🧠 apprentissage) : toujours calculé s'il est dans l'appli
        if (DinoModel.available(getApplicationContext())) { if (SearchIndex.dinoIdx == null) SearchIndex.dinoIdx = DinoIndex.load(getApplicationContext()); }
        else SearchIndex.dinoIdx = null;
        if (SearchIndex.colorIdx == null) SearchIndex.colorIdx = ColorIndex.load(getApplicationContext());   // couleurs des vêtements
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
            t.setTextSize(13);
            t.setTypeface(null, Typeface.BOLD);
            t.setPadding(0, dp(6), 0, dp(6));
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
            indexText.setText("Analyse… " + st.done + " / " + st.total + " (continue en arrière-plan)");
            indexBar.setVisibility(View.VISIBLE);
            indexBar.setMax(Math.max(1, st.total));
            indexBar.setProgress(st.done);
            indexBtn.setText("■ Stop");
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
                if (todo == 0) {
                    indexText.setText("✓ " + total + " images analysées" + (clip() ? " (mode)" : ""));
                    indexBtn.setText("");
                } else {
                    indexText.setText((total - todo) + " / " + total + " analysées" + (clip() ? " (mode)" : ""));
                    indexBtn.setText("▶ Analyser");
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
        viewMode = 0;
        resultTitle.setOnClickListener(null);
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
        if (isInspo(q)) { inspoSearch(q); return; }
        final int t = ++token;
        lastRefine = null;
        lastLearn = null;
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        statusView.setText("Recherche…");
        statusView.setVisibility(View.VISIBLE);
        new Thread(() -> {
            final List<SearchIndex.Hit> r;
            int clipN = -1;
            int knownN = 0;   // images analysées (les seules qui peuvent sortir)
            {
                Map<String, SearchIndex.Entry> ix = SearchIndex.load(getApplicationContext());
                for (MediaItem m : all) if (ix.containsKey(m.path)) knownN++;
            }
            if (clip()) {
                prepareClip();
                // Mode (IA) : uniquement le modèle mode (+ vos mots-clés comme références), rien des autres IA
                // 🏷 images qui portent le mot dans leur nom : en tête et exemples (comme en Rapide)
                List<SearchIndex.Hit> ia = ClipSearch.search(getApplicationContext(), q, all);
                ClipFeedback.Ex exq = ClipFeedback.get(getApplicationContext(), q);
                List<SearchIndex.Hit> withTags = new ArrayList<>();
                java.util.Set<String> seenT = new java.util.HashSet<>();
                for (MediaItem m : TagMatch.files(q, all)) {
                    if (exq.neg.contains(m.path) || !seenT.add(m.path)) continue;
                    withTags.add(new SearchIndex.Hit(m, 950f, "🏷 " + q.trim()));
                }
                for (SearchIndex.Hit hh : ia) if (seenT.add(hh.item.path)) withTags.add(hh);
                Learn.Out lo = Learn.apply(getApplicationContext(), q, withTags, all);
                lastLearn = lo;
                r = newOnlyFilter(q, colorFilter(q, lo.hits));
                clipN = ClipIndex.load(getApplicationContext()).size();   // combien d'images le mode IA connaît
            } else {
                // vos exemples : 🏷 mot-clé et 👍 en tête (+ semblables), 👎 et semblables masqués
                prepareClip();
                Refine.Out ro = Refine.apply(getApplicationContext(), q, SearchIndex.search(getApplicationContext(), q, all), all);
                lastRefine = ro;
                Learn.Out lo = Learn.apply(getApplicationContext(), q, ro.hits, all);   // 🧠 affine avec le mini-modèle du mot
                lastLearn = lo;
                r = newOnlyFilter(q, colorFilter(q, lo.hits));
            }
            final int fClipN = clipN, allN = all.size(), fKnown = knownN;
            h.post(() -> {
                if (t != token || isFinishing()) return;
                hits.clear();
                hits.addAll(r);
                adapter.notifyDataSetChanged();
                resultTitle.setText(onlyNew()
                        ? r.size() + (r.size() > 1 ? " NOUVELLES" : " NOUVELLE") + " POUR « " + q.toUpperCase() + " » · " + alreadyTagged + " DÉJÀ NOMMÉES"
                        : r.size() + (r.size() > 1 ? " RÉSULTATS" : " RÉSULTAT") + " POUR « " + q.toUpperCase() + " »");
                showFeedbackLine();
                String msg = r.isEmpty()
                        ? "Rien trouvé. Essayez un autre mot, ou en anglais. Les images pas encore analysées ne sont pas cherchées."
                        : "";
                int known = fClipN >= 0 ? fClipN : fKnown;
                boolean partial = known < allN * 0.97f;
                if (partial)   // la vraie raison des résultats manquants : les images pas encore analysées ne peuvent pas sortir
                    msg = "⚠ Seulement " + known + " / " + allN + " images analysées" + (fClipN >= 0 ? " en mode IA" : "")
                            + " : les autres ne peuvent pas sortir. ▶ Toucher ici pour tout analyser (en arrière-plan, idéalement branché la nuit).";
                statusView.setText(msg);
                statusView.setTextColor(partial ? Ui.ACCENT : Ui.MUTED);
                statusView.setOnClickListener(partial ? v -> { if (!SearchIndexService.isRunning()) toggleIndex(); else toast("Analyse déjà en cours"); } : null);
                statusView.setMaxLines(3);
                statusView.setVisibility(msg.isEmpty() ? View.GONE : View.VISIBLE);
            });
        }, "recherche").start();
    }

    // ------------------------------------------------------------------ 🔄 actualiser / mots-clés

    private volatile boolean refreshPending;

    /**
     * 🔄 Sans mot : la liste de vos mots-clés (écrits dans les noms) pour en choisir un.
     * Avec un mot : on analyse les images qui manquent, puis la recherche est relancée sur toute la galerie.
     */
    private void refreshAll() {
        String q = query.getText().toString().trim();
        if (q.isEmpty()) { showTagList(); return; }
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        new Thread(() -> {
            prepareClip();
            Map<String, SearchIndex.Entry> idx = SearchIndex.load(getApplicationContext());
            int miss = 0;
            for (MediaItem m : all) if (!SearchIndex.isFresh(idx, m)) miss++;
            final int fMiss = miss;
            h.post(() -> {
                if (fMiss == 0 || SearchIndexService.isRunning()) {
                    search();
                    toast(SearchIndexService.isRunning() ? "Analyse en cours : la recherche se relancera à la fin" : "Actualisé sur toutes les images");
                    if (SearchIndexService.isRunning()) refreshPending = true;
                    return;
                }
                new android.app.AlertDialog.Builder(this)
                        .setTitle("Actualiser « " + q + " »")
                        .setMessage(fMiss + " images ne sont pas encore analysées : elles ne peuvent pas sortir.\n\n"
                                + "Les analyser maintenant (en arrière-plan) ? La recherche se relancera toute seule à la fin, avec vos 🏷 / 👍 / 👎 appliqués à toute la galerie.")
                        .setPositiveButton("Analyser puis actualiser", (d, w) -> { refreshPending = true; toggleIndex(); })
                        .setNeutralButton("Juste actualiser", (d, w) -> search())
                        .setNegativeButton("Annuler", null)
                        .show();
            });
        }, "actualiser").start();
    }

    /** Tous les mots écrits dans les noms de fichiers (après le pseudo), avec leur nombre : toucher = chercher. */
    private void showTagList() {
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        new Thread(() -> {
            final Map<String, Integer> count = new java.util.HashMap<>();
            for (MediaItem m : all) {
                if (m.path.contains("/.Galerie-coffre")) continue;
                for (String t : new java.util.LinkedHashSet<>(TagMatch.tags(m.path))) {
                    Integer n = count.get(t);
                    count.put(t, n == null ? 1 : n + 1);
                }
            }
            final List<String> tags = new ArrayList<>(count.keySet());
            java.util.Collections.sort(tags, (a, b) -> count.get(b) - count.get(a));
            h.post(() -> {
                if (tags.isEmpty()) { toast("Aucun mot-clé dans les noms de fichiers pour l'instant"); return; }
                String[] items = new String[Math.min(tags.size(), 200)];
                for (int i = 0; i < items.length; i++) items[i] = "🏷 " + tags.get(i) + "  ·  " + count.get(tags.get(i));
                new android.app.AlertDialog.Builder(this)
                        .setTitle("Vos mots-clés (dans les noms)")
                        .setItems(items, (d, w) -> query.setText(tags.get(w)))
                        .setNegativeButton("Fermer", null)
                        .show();
            });
        }, "mots").start();
    }

    // ------------------------------------------------------------------ voir ses exemples

    /** Affiche les 👍, les 👎 ou les semblables masqués pour vérifier (appui long → 👍 / 👎 / ✕ Retirer). */
    private void showExamples(int mode) {
        if (lastQuery == null) return;
        viewMode = mode;
        sel.clear();
        ClipFeedback.Ex ex = ClipFeedback.get(this, lastQuery);
        java.util.Map<String, MediaItem> byPath = new java.util.HashMap<>();
        for (MediaItem m : MediaRepo.get().all) byPath.put(m.path, m);
        hits.clear();
        if (mode == 1 || mode == 2) {
            for (String p : mode == 1 ? ex.pos : ex.neg) {
                MediaItem m = byPath.get(p);
                if (m != null) hits.add(new SearchIndex.Hit(m, 1f, mode == 1 ? "👍" : "👎"));
            }
        } else if (mode == 4) {   // images d'où viennent les zones cadrées
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (RegionRefs.Ref rr : RegionRefs.get(this, lastQuery)) {
                MediaItem m = byPath.get(rr.source);
                if (m != null && seen.add(m.path)) hits.add(new SearchIndex.Hit(m, 1f, "✂ zone"));
            }
        } else {
            Refine.Out ro = lastRefine;
            if (ro != null) for (MediaItem m : ro.hidden) hits.add(new SearchIndex.Hit(m, 1f, "masqué"));
        }
        adapter.notifyDataSetChanged();
        String what = mode == 1 ? "👍 BONS EXEMPLES" : mode == 2 ? "👎 « PAS ÇA »" : mode == 4 ? "✂ ZONES ASSOCIÉES" : "🙈 SEMBLABLES MASQUÉS";
        resultTitle.setText(what + " · " + hits.size() + " · « " + lastQuery.toUpperCase() + " »");
        fbView.setText(mode == 4
                ? "Images d'où viennent les zones. Appui long → ✕ Retirer la zone.   ↩ Toucher ici pour revenir"
                : mode == 3
                ? "Masquées car elles ressemblent à un 👎. Appui long → 👍 pour en garder une.   ↩ Toucher ici pour revenir"
                : "Appui long → changer en " + (mode == 1 ? "👎" : "👍") + " ou ✕ Retirer.   ↩ Toucher ici pour revenir");
        fbView.setTextColor(Ui.ACCENT);
        fbView.setVisibility(View.VISIBLE);
        statusView.setText(hits.isEmpty() ? "Aucun." : "");
        statusView.setVisibility(hits.isEmpty() ? View.VISIBLE : View.GONE);
        refreshSel();
    }

    // ------------------------------------------------------------------ Inspo : médias sans personne

    static boolean isInspo(String q) {
        String n = SearchIndex.norm(q == null ? "" : q.trim());
        return n.equals("inspo") || n.equals("inspi") || n.equals("inspiration") || n.equals("sans personne");
    }

    /** « inspo » : tous les médias sans personne, dans tous les dossiers. 👍 / 👎 affinent comme pour un mot. */
    private void inspoSearch(final String q) {
        final int t = ++token;
        lastRefine = null;
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        statusView.setText("Recherche des médias sans personne…");
        statusView.setVisibility(View.VISIBLE);
        new Thread(() -> {
            final android.content.Context app = getApplicationContext();
            List<MediaItem> found = HumanIndex.inspo(app, all);
            final int todo = HumanIndex.todo(app, all).size();
            List<SearchIndex.Hit> base = new ArrayList<>();
            for (MediaItem m : found) base.add(new SearchIndex.Hit(m, 50f, "sans personne"));
            java.util.Set<String> pinned = new java.util.HashSet<>(Pins.list(app));
            List<MediaItem> pool = new ArrayList<>();   // hors dossiers épinglés
            for (MediaItem m : all) {
                File par = new File(m.path).getParentFile();
                if (par == null || !pinned.contains(par.getAbsolutePath())) pool.add(m);
            }
            Refine.Out ro = Refine.apply(app, q, base, pool);
            lastRefine = ro;
            Learn.Out lo = Learn.apply(app, q, ro.hits, pool);
            lastLearn = lo;
            final List<SearchIndex.Hit> r = newOnlyFilter(q, lo.hits);
            h.post(() -> {
                if (t != token || isFinishing()) return;
                hits.clear();
                hits.addAll(r);
                adapter.notifyDataSetChanged();
                resultTitle.setText("INSPO · " + r.size() + " MÉDIA" + (r.size() > 1 ? "S" : "") + " SANS PERSONNE"
                        + (onlyNew() ? " · " + alreadyTagged + " DÉJÀ NOMMÉS" : ""));
                showFeedbackLine();
                boolean running = SearchIndexService.isRunning();
                if (todo > 0) {
                    statusView.setText(running ? "Analyse en cours… la liste se complète toute seule"
                            : "▶ " + todo + " médias pas encore regardés : touchez ici pour les regarder (rapide, en arrière-plan)");
                    statusView.setTextColor(running ? Ui.MUTED : Ui.ACCENT);
                    statusView.setOnClickListener(running ? null : v -> startInspoScan());
                    statusView.setVisibility(View.VISIBLE);
                } else {
                    statusView.setOnClickListener(null);
                    statusView.setTextColor(Ui.MUTED);
                    statusView.setText(r.isEmpty() ? "Aucun média sans personne." : "");
                    statusView.setVisibility(r.isEmpty() ? View.VISIBLE : View.GONE);
                }
            });
        }, "inspo").start();
    }

    private void startInspoScan() {
        if (SearchIndexService.isRunning()) { toast("Une analyse est déjà en cours"); return; }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 78);
        }
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        new Thread(() -> {
            final List<MediaItem> todo = HumanIndex.todo(getApplicationContext(), all);
            h.post(() -> {
                if (todo.isEmpty()) { toast("Tout est déjà regardé"); return; }
                try {
                    SearchIndexService.start(this, todo, true);
                    toast("Inspo : " + todo.size() + " médias à regarder, en arrière-plan");
                } catch (Throwable t) {
                    toast("Impossible de lancer l'analyse");
                }
                h.postDelayed(this::updateIndexCard, 400);
                h.postDelayed(this::search, 600);
            });
        }, "inspo-lancer").start();
    }

    // ------------------------------------------------------------------ déplacer la sélection

    private void moveSelected() {
        if (sel.isEmpty()) return;
        final List<MediaItem> items = new ArrayList<>(sel);
        File pics = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES);
        FolderPicker.show(this, pics, "Déplacer " + items.size() + (items.size() > 1 ? " médias" : " média") + " vers…", dir -> {
            statusView.setText("Déplacement…");
            statusView.setVisibility(View.VISIBLE);
            final List<String[]> moved = new ArrayList<>();
            new Thread(() -> {
                try {
                    if (!dir.isDirectory()) dir.mkdirs();
                    for (MediaItem m : items) {
                        File src = new File(m.path);
                        if (!src.exists() || dir.equals(src.getParentFile())) continue;
                        File dst = FileUtil.uniqueFile(dir, src.getName());
                        if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst)) moved.add(new String[]{src.getAbsolutePath(), dst.getAbsolutePath()});
                    }
                    List<String> o = new ArrayList<>(), n = new ArrayList<>();
                    for (String[] p : moved) { o.add(p[0]); n.add(p[1]); }
                    if (!o.isEmpty()) ScreenSort.renameInCache(getApplicationContext(), o, n);   // analyses suivent
                } catch (Throwable t) {
                    CrashLog.note("Déplacer depuis la recherche : " + t);
                }
                h.post(() -> {
                    FolderMerge.applyToRepo(this, MediaRepo.get(), moved, new ArrayList<>(), "");
                    MediaRepo.get().dirty = true;
                    sel.clear();
                    refreshSel();
                    toast(moved.size() + (moved.size() > 1 ? " médias déplacés" : " média déplacé") + " dans « " + dir.getName() + " »");
                    if (lastAction != null) lastAction.run();
                });
            }, "deplacer").start();
        });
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
        resultTitle.setText("IMAGES QUI RESSEMBLENT À « " + new File(path).getName() + " »  ·  ✂ CADRER UNE ZONE ›");
        resultTitle.setOnClickListener(v -> pickRegion(path));   // affiner : chercher seulement une partie de l'image
        statusView.setText("Comparaison…");
        statusView.setVisibility(View.VISIBLE);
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
            pendingDino = dinoOf(path, null);
            ColorIndex.Rec pcr = ColorIndex.load(getApplicationContext()).get(path);
            pendingColor = pcr != null && pcr.mtime == new File(path).lastModified() ? pcr.v : null;
            if (e != null && e.mtime == new File(path).lastModified() && (cv != null || !clip()) && (pendingDino != null || !DinoModel.available(getApplicationContext()))) {
                hash = e.hash; has = e.hasHash; labels = e.labels;
            } else {
                MediaItem m = null;
                for (MediaItem x : all) if (x.path.equals(path)) { m = x; break; }
                if (m == null) { File f = new File(path); m = new MediaItem(-1, path, f.lastModified(), FileUtil.isVideo(f), 0); }
                Bitmap b = SearchIndexService.loadBitmap(m, 640);
                if (b != null) {
                    if (pendingDino == null) pendingDino = dinoOf(null, b);
                    if (pendingColor == null) pendingColor = ColorHist.ofImage(b);
                    hash = SearchIndex.dhash(b); has = true;
                    labels = labelBitmap(b);
                    if (clip()) { float[] v = ClipModel.embedImage(getApplicationContext(), b); if (v != null) cv = ClipModel.quantize(v); }
                    b.recycle();
                }
            }
            showSimilar(t, hash, has, labels, path, all, cv);
        }, "ressemblance").start();
    }

    // ------------------------------------------------------------------ chercher une zone (cadrer)

    /** Ouvre l'image en grand avec un cadre : on entoure la partie à chercher (un sac, une tenue, un objet…). */
    private void pickRegion(final String path) {
        statusView.setText("Ouverture de l'image…");
        statusView.setVisibility(View.VISIBLE);
        new Thread(() -> {
            File f = new File(path);
            MediaItem m = null;
            for (MediaItem x : MediaRepo.get().all) if (x.path.equals(path)) { m = x; break; }
            if (m == null) m = new MediaItem(-1, path, f.lastModified(), FileUtil.isVideo(f), 0);
            final Bitmap b = SearchIndexService.loadBitmap(m, 1280);
            h.post(() -> {
                if (isFinishing()) return;
                if (b == null) { statusView.setText("Impossible d'ouvrir cette image."); return; }
                statusView.setVisibility(View.GONE);
                showRegionDialog(b, path);
            });
        }, "zone-ouvrir").start();
    }

    private void showRegionDialog(final Bitmap b, final String path) {
        final android.app.Dialog d = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);
        TextView t = new TextView(this);
        t.setText("Cadrez la partie à chercher (tirez les coins)");
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(14), dp(12), dp(10));
        root.addView(t);
        final CropView cv = new CropView(this);
        cv.setBitmap(b);
        root.addView(cv, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(dp(12), dp(10), dp(12), dp(14));
        Button cancel = smallButton("Annuler", false);
        Button whole = smallButton("Toute l'image", false);
        Button go = smallButton("🔎 Chercher cette zone", true);
        for (Button x : new Button[]{cancel, whole, go}) {
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(48), x == go ? 1.6f : 1f);
            bp.setMargins(dp(4), 0, dp(4), 0);
            bar.addView(x, bp);
        }
        root.addView(bar);
        Button tag = smallButton("🏷 Associer cette zone à un mot…", false);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, dp(46));
        tl.setMargins(dp(16), 0, dp(16), dp(14));
        root.addView(tag, tl);
        tag.setOnClickListener(v -> {
            android.graphics.RectF r = cv.normalized();
            int x0 = Math.max(0, Math.round(r.left * b.getWidth())), y0 = Math.max(0, Math.round(r.top * b.getHeight()));
            int w = Math.min(b.getWidth() - x0, Math.round(r.width() * b.getWidth()));
            int hh = Math.min(b.getHeight() - y0, Math.round(r.height() * b.getHeight()));
            if (w < 16 || hh < 16) { toast("Zone trop petite"); return; }
            final Bitmap part = Bitmap.createBitmap(b, x0, y0, w, hh);
            askWordForRegion(part, path, d);
        });
        cancel.setOnClickListener(v -> { d.dismiss(); if (hits.isEmpty()) finish(); });
        whole.setOnClickListener(v -> { d.dismiss(); similarTo(path); });
        go.setOnClickListener(v -> {
            android.graphics.RectF r = cv.normalized();
            int x0 = Math.max(0, Math.round(r.left * b.getWidth())), y0 = Math.max(0, Math.round(r.top * b.getHeight()));
            int w = Math.min(b.getWidth() - x0, Math.round(r.width() * b.getWidth()));
            int hh = Math.min(b.getHeight() - y0, Math.round(r.height() * b.getHeight()));
            if (w < 16 || hh < 16) { toast("Zone trop petite"); return; }
            Bitmap part = Bitmap.createBitmap(b, x0, y0, w, hh);
            d.dismiss();
            similarToBitmap(part, path);
        });
        d.setContentView(root);
        d.show();
    }

    /** « Cette zone = ce mot » : elle devient un exemple fort quand on cherche ce mot (et l'image passe en 👍). */
    private void askWordForRegion(final Bitmap part, final String source, final android.app.Dialog cropDialog) {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setHint("sac, robe rouge, baskets…");
        if (lastQuery != null && viewMode == 0) in.setText(lastQuery);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(6), dp(20), 0);
        box.addView(in);
        List<String> kw = KeywordRename.words(this);
        if (!kw.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText("Vos mots-clés : " + android.text.TextUtils.join(", ", kw.subList(0, Math.min(12, kw.size()))) + (kw.size() > 12 ? "…" : ""));
            hint.setTextColor(Ui.MUTED);
            hint.setTextSize(12);
            hint.setPadding(0, dp(6), 0, 0);
            box.addView(hint);
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Cette zone correspond au mot…")
                .setView(box)
                .setPositiveButton("Associer", (dd, w) -> {
                    final String word = in.getText().toString().trim();
                    if (word.isEmpty()) { toast("Écrivez un mot"); return; }
                    cropDialog.dismiss();
                    statusView.setText("Enregistrement de la zone…");
                    statusView.setVisibility(View.VISIBLE);
                    new Thread(() -> {
                        android.content.Context app = getApplicationContext();
                        String labels = labelBitmap(part);
                        String colors = SearchIndex.colors(part);
                        byte[] clipV = null;
                        try {
                            if (ClipModel.available(app)) { float[] v = ClipModel.embedImage(app, part); if (v != null) clipV = ClipModel.quantize(v); }
                        } catch (Throwable ignored) { }
                        byte[] dinoV = dinoOf(null, part);
                        byte[] histV = ColorHist.ofRegion(part);
                        part.recycle();
                        RegionRefs.add(app, word, source, labels, colors, clipV, dinoV, histV);
                        if (source != null) ClipFeedback.mark(app, word, java.util.Collections.singletonList(source), true);
                        h.post(() -> {
                            toast("Zone associée à « " + word + " » : elle sert d'exemple quand vous cherchez ce mot");
                            query.setText(word);   // montre tout de suite le résultat
                        });
                    }, "zone-mot").start();
                })
                .setNegativeButton("Annuler", (dd, w) -> part.recycle())
                .show();
    }

    /** Ressemblance avec une partie d'image : le contenu compte (l'empreinte de toute l'image n'a plus de sens). */
    private void similarToBitmap(final Bitmap part, final String exclude) {
        lastAction = null;
        lastQuery = null;
        fbView.setVisibility(View.GONE);
        final int t = ++token;
        query.setText("");
        h.removeCallbacks(runSearch);
        resultTitle.setText("IMAGES QUI RESSEMBLENT À LA ZONE CADRÉE" + (exclude != null ? "  ·  ✂ RECADRER ›" : ""));
        if (exclude != null) resultTitle.setOnClickListener(v -> pickRegion(exclude));
        statusView.setText("Comparaison…");
        statusView.setVisibility(View.VISIBLE);
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        new Thread(() -> {
            String labels = labelBitmap(part);
            pendingDino = dinoOf(null, part);   // la zone cadrée, vue par DINOv2
            pendingColor = ColorHist.ofRegion(part);   // et ses couleurs : elles doivent correspondre
            byte[] cv = null;
            if (clip()) { prepareClip(); float[] v = ClipModel.embedImage(getApplicationContext(), part); if (v != null) cv = ClipModel.quantize(v); }
            part.recycle();
            showSimilar(t, 0, false, labels, exclude, all, cv);
        }, "ressemblance-zone").start();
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
        statusView.setVisibility(View.VISIBLE);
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
            pendingDino = dinoOf(null, b);
            pendingColor = ColorHist.ofImage(b);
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

    /** Vecteur DINOv2 d'une image de la galerie (déjà calculé) ou d'une image donnée. */
    private byte[] dinoOf(String path, Bitmap b) {
        if (!DinoModel.available(getApplicationContext())) return null;
        if (path != null) {
            DinoIndex.Rec rec = DinoIndex.load(getApplicationContext()).get(path);
            if (rec != null && rec.mtime == new File(path).lastModified()) return rec.v;
        }
        if (b == null) return null;
        float[] v = DinoModel.embed(getApplicationContext(), b);
        return v == null ? null : DinoModel.quantize(v);
    }

    /** Ressemblance image ↔ image avec DINOv2 : même objet, même tenue, même scène. */
    private List<SearchIndex.Hit> dinoSimilar(byte[] q, String exclude, List<MediaItem> all) {
        List<SearchIndex.Hit> out = new ArrayList<>();
        Map<String, DinoIndex.Rec> di = DinoIndex.load(getApplicationContext());
        Map<String, ColorIndex.Rec> co = ColorIndex.load(getApplicationContext());
        byte[] qc = pendingColor;   // couleurs de l'image / de la zone comparée
        pendingColor = null;
        for (MediaItem m : all) {
            if (m.path.equals(exclude)) continue;
            DinoIndex.Rec r = di.get(m.path);
            if (r == null) continue;
            float s = DinoModel.dotBytes(q, r.v);
            if (s < 0.40f) continue;
            float cs = 0.5f;
            if (qc != null) {
                ColorIndex.Rec h = co.get(m.path);
                if (h != null) {
                    cs = ColorHist.sim(qc, h.v);
                    if (cs < 0.30f) continue;   // forme proche mais pas les mêmes couleurs : écartée
                }
            }
            float total = s * (0.45f + 0.55f * cs);   // forme ET couleurs
            out.add(new SearchIndex.Hit(m, total, "≈ " + Math.round(s * 100) + " % · couleurs " + Math.round(cs * 100) + " %"));
        }
        java.util.Collections.sort(out, (a, b) -> Float.compare(b.score, a.score));
        return out.size() > 600 ? new ArrayList<>(out.subList(0, 600)) : out;
    }

    private volatile int colorDropped;   // images écartées car pas de la couleur demandée
    private TextView newOnlyView;
    private volatile int alreadyTagged;  // images déjà nommées avec le mot (cachées en mode « nouvelles »)

    private boolean onlyNew() { return getSharedPreferences("galerie", MODE_PRIVATE).getBoolean("search_only_new", false); }

    private void styleNewOnly() {
        boolean on = onlyNew();
        newOnlyView.setText(on ? "🆕 Nouvelles seulement ✓" : "🆕 Nouvelles seulement");
        newOnlyView.setTextColor(on ? 0xFF0F1115 : Ui.TEXT);
        newOnlyView.setBackground(Ui.rect(this, on ? Ui.ACCENT : Ui.CARD, 16));
    }

    /** Mode « nouvelles » : on enlève les images qui ont déjà le mot dans leur nom (et vos exemples) ; il reste les trouvailles. */
    private List<SearchIndex.Hit> newOnlyFilter(String q, List<SearchIndex.Hit> in) {
        alreadyTagged = 0;
        if (!onlyNew() || q == null || q.trim().isEmpty()) return in;
        String[] words = SearchIndex.norm(q.trim()).split(" ");
        List<SearchIndex.Hit> out = new ArrayList<>();
        for (SearchIndex.Hit h : in) {
            if (TagMatch.matches(h.item.path, words) || (h.why != null && h.why.startsWith("👍"))) { alreadyTagged++; continue; }
            out.add(h);
        }
        return out;
    }

    /**
     * « robe rouge » : on garde les images où le rouge est vraiment sur la personne (ou au centre),
     * pas dans le décor. Vos 👍 / 🏷 restent toujours.
     */
    private List<SearchIndex.Hit> colorFilter(String q, List<SearchIndex.Hit> in) {
        colorDropped = 0;
        List<String> cols = new ArrayList<>();
        for (String w : SearchIndex.norm(q).split(" ")) { String cw = SearchIndex.colorWord(w); if (cw != null && !cols.contains(cw)) cols.add(cw); }
        if (cols.isEmpty()) return in;
        Map<String, ColorIndex.Rec> co = ColorIndex.load(getApplicationContext());
        List<SearchIndex.Hit> keep = new ArrayList<>(), top = new ArrayList<>();
        for (SearchIndex.Hit x : in) {
            if (x.score >= 900f) { top.add(x); continue; }
            ColorIndex.Rec h = co.get(x.item.path);
            if (h == null) { keep.add(x); continue; }   // couleurs pas encore mesurées : on garde
            float share = 1f;
            for (String cw : cols) share = Math.min(share, ColorHist.share(h.v, cw));
            if (share < 0.12f) { colorDropped++; continue; }
            keep.add(new SearchIndex.Hit(x.item, x.score * (0.6f + share), x.why));
        }
        java.util.Collections.sort(keep, (a, b) -> Float.compare(b.score, a.score));
        top.addAll(keep);
        return top;
    }

    private volatile byte[] pendingDino;   // vecteur DINO de l'image / zone comparée
    private volatile byte[] pendingColor;  // couleurs de l'image / zone comparée

    private void showSimilar(final int t, long hash, boolean has, String labels, String exclude, List<MediaItem> all, byte[] cv) {
        byte[] dq = pendingDino;
        pendingDino = null;
        final List<SearchIndex.Hit> r = new ArrayList<>();
        if (dq != null && !DinoIndex.load(getApplicationContext()).isEmpty()) {
            r.addAll(dinoSimilar(dq, exclude, all));   // le plus fiable pour « images qui ressemblent »
            h.post(() -> {
                if (t != token || isFinishing()) return;
                hits.clear();
                hits.addAll(r);
                adapter.notifyDataSetChanged();
                similarLabel = "ressemble";
                statusView.setText(r.isEmpty() ? "Aucune image ressemblante parmi les images analysées (DINOv2)."
                        : r.size() + " images qui ressemblent (DINOv2, les plus proches d'abord)");
                statusView.setVisibility(View.VISIBLE);
            });
            return;
        }
        final List<SearchIndex.Hit> base = SearchIndex.similar(getApplicationContext(), hash, has, labels, exclude, all);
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
                    : r.size() + (r.size() > 1 ? " images qui ressemblent" : " image qui ressemble"));
            statusView.setVisibility(View.VISIBLE);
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
        // recherche par mot (Rapide / IA, pas Inspo) : bouton « 🏷 Mettre dans « mot » » dans la visionneuse
        if (lastQuery != null && !isInspo(lastQuery) && viewMode == 0) {
            ArrayList<String> w = new ArrayList<>(queryWords());
            if (!w.isEmpty()) {
                i.putStringArrayListExtra("tag_words", w);
                i.putExtra("tag_query", lastQuery);
            }
        }
        ViewerActivity.sTaggedFromViewer = false;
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
