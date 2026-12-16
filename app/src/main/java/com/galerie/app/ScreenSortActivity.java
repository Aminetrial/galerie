package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tri des captures d'écran par pseudo. Seules les captures encore posées directement dans le dossier choisi sont
 * proposées (celles déjà rangées dans un sous-dossier ne reviennent pas). Le résultat est recalculé à partir des
 * lectures mémorisées : on le retrouve à chaque ouverture, sans relire les images.
 */
public class ScreenSortActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());

    /** Une ligne du résultat : un dossier de destination et les captures qui y vont. */
    private static final class Row {
        String dest;
        String label;
        boolean existing;
        boolean chosen;       // destination choisie par l'utilisateur (renommer, fusion, dossier existant)
        float conf;           // confiance moyenne de la lecture (plus haut = plus sûr)
        float scoreSum;
        int scoreN;
        final List<MediaItem> items = new ArrayList<>();
        final Set<String> keys = new HashSet<>();
        final Map<MediaItem, String> pseudoOf = new HashMap<>();   // ligne « Once » : le pseudo de chaque fichier
        boolean once;
    }

    private static final class Result {
        final List<Row> rows = new ArrayList<>();
        final List<MediaItem> toRead = new ArrayList<>();
        final List<MediaItem> unknown = new ArrayList<>();   // captures sans pseudo lisible
        final List<MediaItem> gone = new ArrayList<>();      // fichiers qui n'existent plus (galerie pas à jour)
        int total, withPseudo, none, ignored, skipped;
    }

    private TextView sourceView, statusView, autoView;
    private ProgressBar progress;
    private Button analyzeBtn, cancelBtn, moveBtn, singlesBtn, undoBtn, undoAllBtn;
    private LinearLayout resultBox;
    private ThumbLoader thumbs;
    private String sourceDir;
    private boolean moving = false, computing = false, includeSingles = false;
    private boolean recomputeAfterRun = false;
    private final Set<String> unchecked = new HashSet<>();
    private Result result;
    private int computeToken = 0;
    private String rowFilter = "";
    private int computedVersion = -1;      // version de la galerie au dernier calcul
    // liste gardée en mémoire entre deux ouvertures de l'écran (plus de « préparation » si rien n'a changé)
    private static Result sCache;
    private static String sCacheKey;
    private static int sCacheVersion = -1;

    private String cacheKey() { return sourceDir + "|" + byName + "|" + allGallery; }

    private void remember() {
        sCache = result;
        sCacheKey = cacheKey();
        sCacheVersion = computedVersion;
    }
    private int rowLimit = 40;             // lignes affichées (le reste avec « Afficher plus »)
    private boolean byName = false;        // pseudo pris dans le nom des fichiers (photos + vidéos), sans lecture
    private boolean customSource = false;
    private boolean allGallery = false;    // toute la galerie (nom des fichiers) : seuls les fichiers avec un pseudo sont concernés  // dossier choisi pour cette fois (le dossier de captures habituel ne change pas)
    private Runnable filterRun = () -> { };

    private int dp(int v) { return Ui.dp(this, v); }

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
        title.setText("Trier les captures par pseudo");
        title.setTextColor(Ui.TEXT);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(8), dp(12), dp(24));

        col.addView(sectionTitle("Dossier de vos captures"), lp());
        sourceDir = getSharedPreferences("galerie", MODE_PRIVATE).getString("ss_source", null);
        // ouvert depuis un dossier (ex. « Divers ») : on trie ce dossier-là, sans changer le dossier habituel
        String extraSrc = getIntent().getStringExtra("source");
        byName = getIntent().getBooleanExtra("by_name", false);
        allGallery = byName && getIntent().getBooleanExtra("all", false);
        if (allGallery) {   // nouveaux dossiers de pseudos dans Images
            File pics = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
            extraSrc = pics.getAbsolutePath();
            if (!pics.isDirectory()) pics.mkdirs();
        }
        if (extraSrc != null && new File(extraSrc).isDirectory()) {
            sourceDir = extraSrc;
            customSource = true;
            title.setText(allGallery ? "Toute la galerie par pseudo" : byName ? "Dossiers selon le nom des fichiers" : "Trier « " + new File(extraSrc).getName() + " » par pseudo");
        }
        sourceView = new TextView(this);
        sourceView.setTextColor(Ui.TEXT);
        sourceView.setTextSize(15);
        sourceView.setPadding(dp(14), dp(12), dp(14), dp(12));
        sourceView.setBackground(Ui.rect(this, Ui.CARD, 12));
        sourceView.setOnClickListener(v -> chooseSource());
        col.addView(sourceView, lp());

        autoView = new TextView(this);
        autoView.setTextSize(14);
        autoView.setPadding(dp(14), dp(12), dp(14), dp(12));
        autoView.setBackground(Ui.rect(this, Ui.CARD, 12));
        autoView.setOnClickListener(v -> {
            boolean on = !ScreenSortJob.enabled(this);
            getSharedPreferences("galerie", MODE_PRIVATE).edit().putBoolean("ss_auto", on).apply();
            ScreenSortJob.schedule(this);
            updateAutoLabel();
        });
        col.addView(autoView, lp());
        updateSourceLabel();
        updateAutoLabel();

        col.addView(sectionTitle("Lecture"), lp());
        analyzeBtn = button("Lire les captures", true);
        analyzeBtn.setOnClickListener(v -> analyze());
        col.addView(analyzeBtn, lp(48));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setVisibility(View.GONE);
        col.addView(progress, lp());
        statusView = new TextView(this);
        statusView.setTextColor(Ui.MUTED);
        statusView.setTextSize(14);
        statusView.setPadding(dp(4), dp(6), dp(4), dp(6));
        col.addView(statusView, lp());
        cancelBtn = button("Arrêter", false);
        cancelBtn.setVisibility(View.GONE);
        cancelBtn.setOnClickListener(v -> {
            ScreenSortService.State st = ScreenSortService.state;
            if (st != null) st.cancelled = true;
        });
        col.addView(cancelBtn, lp(44));
        TextView batt = new TextView(this);
        batt.setText("La lecture s'arrête quand vous quittez ? Touchez ici → batterie « Pas de restrictions »");
        batt.setTextColor(Ui.ACCENT);
        batt.setTextSize(13);
        batt.setPadding(dp(4), dp(4), dp(4), dp(4));
        batt.setOnClickListener(v -> openBatterySettings());
        col.addView(batt, lp());
        if (byName) {   // rien à lire : le pseudo vient du nom du fichier
            includeSingles = true;   // dans « Divers », beaucoup de pseudos n'ont qu'un média
            autoView.setVisibility(View.GONE);
            analyzeBtn.setVisibility(View.GONE);
            batt.setVisibility(View.GONE);
        }

        col.addView(sectionTitle("À ranger"), lp());
        final EditText filter = new EditText(this);
        filter.setSingleLine(true);
        filter.setHint("🔍  Chercher un pseudo…");
        filter.setHintTextColor(Ui.MUTED);
        filter.setTextColor(Ui.TEXT);
        filter.setTextSize(15);
        filter.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        filter.setBackground(Ui.rect(this, Ui.CARD, 12));
        filter.setPadding(dp(14), dp(10), dp(14), dp(10));
        filter.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence x, int a, int b, int c) {}
            public void onTextChanged(CharSequence x, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable x) {
                final String nf = SearchIndex.norm(x.toString().trim());
                h.removeCallbacks(filterRun);
                filterRun = () -> { rowFilter = nf; rowLimit = 40; showResults(); };
                h.postDelayed(filterRun, 300);
            }
        });
        col.addView(filter, lp());
        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(resultBox, lp());
        singlesBtn = button("", false);
        singlesBtn.setVisibility(View.GONE);
        singlesBtn.setOnClickListener(v -> {
            if (byName) { pickMinCount(); return; }
            includeSingles = !includeSingles;
            showResults();
        });
        col.addView(singlesBtn, lp(44));
        final TextView renumView = new TextView(this);
        renumView.setTextSize(14);
        renumView.setPadding(dp(14), dp(12), dp(14), dp(12));
        renumView.setBackground(Ui.rect(this, Ui.CARD, 12));
        final Runnable renumLabel = () -> {
            boolean on = getSharedPreferences("galerie", MODE_PRIVATE).getBoolean("ss_renum", true);
            renumView.setText((on ? "☑" : "☐") + "  En rangeant, renommer en « pseudo (00001) »");
            renumView.setTextColor(on ? Ui.TEXT : Ui.MUTED);
        };
        renumLabel.run();
        renumView.setOnClickListener(v -> {
            boolean on = getSharedPreferences("galerie", MODE_PRIVATE).getBoolean("ss_renum", true);
            getSharedPreferences("galerie", MODE_PRIVATE).edit().putBoolean("ss_renum", !on).apply();
            renumLabel.run();
        });
        col.addView(renumView, lp());
        moveBtn = button("Tout ranger", true);
        moveBtn.setVisibility(View.GONE);
        moveBtn.setOnClickListener(v -> confirmMoveAll());
        col.addView(moveBtn, lp(48));
        undoBtn = button("Annuler le dernier rangement", false);
        undoBtn.setVisibility(View.GONE);
        undoBtn.setOnClickListener(v -> undoLast());
        col.addView(undoBtn, lp(44));
        undoAllBtn = button("", false);
        undoAllBtn.setVisibility(View.GONE);
        undoAllBtn.setOnClickListener(v -> undoAll());
        col.addView(undoAllBtn, lp(44));

        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ScreenSortService.listener = () -> h.post(this::onServiceChanged);
        ScreenSortJob.schedule(this);
        if (isRunning()) {
            recomputeAfterRun = true;
            renderProgress();
        } else if (result == null && sCache != null && cacheKey().equals(sCacheKey) && sCacheVersion == MediaRepo.get().version) {
            result = sCache;                       // même écran, galerie inchangée : liste reprise tout de suite
            computedVersion = sCacheVersion;
            showResults();
        } else if (result == null || MediaRepo.get().version != computedVersion) {
            compute();   // la galerie a changé (ou premier affichage) ; sinon on garde la liste et sa position
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        ScreenSortService.listener = null;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        thumbs.shutdown();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!isRunning()) compute();
    }

    // ------------------------------------------------------------------ petits outils d'interface

    private LinearLayout.LayoutParams lp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(4), 0, dp(4));
        return p;
    }

    private LinearLayout.LayoutParams lp(int heightDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(heightDp));
        p.setMargins(0, dp(4), 0, dp(4));
        return p;
    }

    private TextView sectionTitle(String s) {
        TextView t = new TextView(this);
        t.setText(s.toUpperCase());
        t.setTextColor(Ui.ACCENT);
        t.setTextSize(12);
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(dp(4), dp(14), 0, dp(2));
        return t;
    }

    private Button button(String text, boolean primary) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(primary ? 0xFF0F1115 : Ui.TEXT);
        b.setBackground(Ui.rect(this, primary ? Ui.ACCENT : Ui.CARD, 24));
        return b;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ------------------------------------------------------------------ réglages de l'écran

    private void updateSourceLabel() {
        if (allGallery) {
            sourceView.setText("📁 Toute la galerie (Download, Pictures, DCIM…)\nSeuls les fichiers dont le nom contient un pseudo (captures et enregistrements d'écran exclus) · nouveaux dossiers dans " + new File(sourceDir).getName() + "/");
            sourceView.setOnClickListener(null);
            return;
        }
        if (sourceDir == null) {
            sourceView.setText("Aucun dossier choisi\n(toucher pour choisir le dossier de vos captures)");
        } else {
            File d = new File(sourceDir);
            File pd = d.getParentFile();
            sourceView.setText("📁 " + (pd != null ? pd.getName() + "/" : "") + d.getName() + "\n(toucher pour changer)");
        }
    }

    private void updateAutoLabel() {
        boolean on = ScreenSortJob.enabled(this);
        autoView.setText((on ? "☑  " : "☐  ") + "Lire automatiquement les nouvelles captures\n"
                + (on ? "Une notification prévient quand il y en a à ranger." : "Désactivé : lancez la lecture vous-même."));
        autoView.setTextColor(on ? Ui.TEXT : Ui.MUTED);
    }

    private void chooseSource() {
        if (isRunning() || moving) return;
        File start = sourceDir != null ? new File(sourceDir).getParentFile()
                : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        FolderPicker.show(this, start, "Dossier de vos captures", dest -> {
            sourceDir = dest.getAbsolutePath();
            if (!customSource) getSharedPreferences("galerie", MODE_PRIVATE).edit().putString("ss_source", sourceDir).apply();
            updateSourceLabel();
            ScreenSortService.state = null;
            unchecked.clear();
            ScreenSortJob.schedule(this);
            compute();
        });
    }

    private void openBatterySettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:" + getPackageName())));
            return;
        } catch (Throwable ignored) { }
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) { }
    }

    /** Renvoie true si la fenêtre « batterie » a été affichée (la lecture se lance depuis la fenêtre). */
    private boolean askBatteryOnce() {
        if (Build.VERSION.SDK_INT < 23) return false;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return false;
        android.content.SharedPreferences sp = getSharedPreferences("galerie", MODE_PRIVATE);
        if (sp.getBoolean("ss_battery_asked", false)) return false;
        sp.edit().putBoolean("ss_battery_asked", true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Continuer en arrière-plan")
                .setMessage("Pour que la lecture continue quand vous quittez l'appli, autorisez Galerie à fonctionner sans restriction de batterie.\n\n"
                        + "Sur Xiaomi : Économiseur de batterie → « Pas de restrictions ».")
                .setPositiveButton("Autoriser", (d, w) -> openBatterySettings())
                .setNegativeButton("Lancer quand même", (d, w) -> analyze())
                .show();
        return true;
    }

    // ------------------------------------------------------------------ calcul du résultat (hors fil principal)

    private static boolean isRunning() {
        ScreenSortService.State st = ScreenSortService.state;
        return st != null && st.running;
    }

    /** Recalcule la liste à partir des lectures mémorisées (rapide : aucune image n'est relue). */
    private void compute() {
        if (sourceDir == null) {
            result = null;
            statusView.setText("Choisissez le dossier de vos captures ci-dessus.");
            analyzeBtn.setText("Lire les captures");
            showResults();
            return;
        }
        if (!MediaRepo.get().loaded) {
            statusView.setText("La galerie se charge… revenez dans un instant.");
            return;
        }
        computing = true;
        final int token = ++computeToken;
        statusView.setText("Préparation de la liste…");
        // copies faites sur le fil principal (la galerie n'est modifiée que là)
        final String src = sourceDir;
        final List<MediaItem> items = new ArrayList<>();
        final boolean all = allGallery;
        // pour « Once » : combien de fois chaque pseudo apparaît dans TOUTE la galerie (nom des fichiers)
        final List<MediaItem> everything = null;   // (ancien « Once » : plus besoin de relire toute la galerie → bien plus rapide)
        for (MediaItem m : MediaRepo.get().all) {
            if (all) { if (!m.path.contains("/.Galerie-coffre") && !isCaptureFolder(m.path)) items.add(m); continue; }
            File p = new File(m.path).getParentFile();
            if (p != null && p.getAbsolutePath().equals(src)) items.add(m);
        }
        final Map<String, String> existing = new HashMap<>();
        for (MediaRepo.Album a : MediaRepo.get().albums) {
            if (a.path.equals(src)) continue;
            String k = ScreenSort.fold(a.name);
            String prev = existing.get(k);
            if (prev == null || (!prev.startsWith(src + "/") && a.path.startsWith(src + "/"))) existing.put(k, a.path);
            String sk = "\u0001" + ScreenSort.strictKey(a.name);   // clé exacte (mode nom des fichiers)
            String sp = existing.get(sk);
            if (sp == null || (!sp.startsWith(src + "/") && a.path.startsWith(src + "/"))) existing.put(sk, a.path);
        }
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            Result r = null;
            String err = null;
            try {
                r = build(app, src, items, existing, byName, all, everything);
            } catch (Throwable t) {
                err = t.toString();
            }
            final Result fr = r;
            final String ferr = err;
            h.post(() -> {
                if (token != computeToken || isFinishing()) return;
                computing = false;
                if (fr == null) {
                    statusView.setText("La liste n'a pas pu être préparée (" + ferr + ").\nTouchez « Lire les captures » ou revenez à l'écran pour réessayer.");
                    return;
                }
                if (!fr.gone.isEmpty()) {   // retirés de la galerie : plus de miniatures noires ni de rangement impossible
                    fr.total -= fr.gone.size();
                    MediaRepo.get().removed(this, fr.gone);
                    MediaRepo.get().dirty = true;
                }
                result = fr;
                computedVersion = MediaRepo.get().version;
                remember();
                showResults();
            });
        }, "tri-liste").start();
    }

    /** Dossier déjà existant dont le nom ressemble à celui-ci (exact, sinon à une lettre près pour les noms longs). */
    private static String existingFor(Map<String, String> existing, String name) {
        String k = ScreenSort.fold(name);
        String exact = existing.get(k);
        if (exact != null) return exact;
        // seulement le nom exact (sans tenir compte des majuscules, accents et @) : pas de dossier « presque pareil »
        return null;
    }

    private static String chosenExact(Map<String, String> chosen, Set<String> keys) {
        for (String k : keys) { String d = chosen.get(k); if (d != null) return d; }
        return null;
    }

    /** Destination déjà choisie pour ce pseudo (exact, sinon à une lettre près pour les noms longs). */
    private static String chosenFor(Map<String, String> chosen, Set<String> keys) {
        for (String k : keys) {
            String d = chosen.get(k);
            if (d != null) return d;
        }
        for (String k : keys) {
            int maxD = k.length() >= 10 ? 2 : k.length() >= 6 ? 1 : 0;
            if (maxD == 0) continue;
            for (Map.Entry<String, String> e : chosen.entrySet()) {
                if (Math.abs(e.getKey().length() - k.length()) <= maxD && ScreenSort.distance(e.getKey(), k) <= maxD) return e.getValue();
            }
        }
        return null;
    }

    private static Result build(android.content.Context c, String src, List<MediaItem> items, Map<String, String> existing, boolean byName, boolean all,
                                List<MediaItem> everything) {
        Result res = new Result();
        res.total = items.size();
        // nom des fichiers : pas besoin du cache de lecture des images (gros fichier)
        Map<String, String[]> cache = byName ? new HashMap<>() : ScreenSort.loadCache(c);
        Map<String, String> chosen = ScreenSort.loadDest(c);
        Set<String> ignore = ScreenSort.loadIgnore(c);
        Map<MediaItem, String> found = new HashMap<>();
        Map<MediaItem, Float> scores = new HashMap<>();
        List<String> known = KeywordRename.words(c);
        Set<String> skip = loadSkip(c);
        for (MediaItem m : items) {
            if (!byName && !new File(m.path).exists()) { res.gone.add(m); continue; }   // (nom des fichiers : vérifié au rangement)
            if (skip.contains(m.path)) { res.skipped++; continue; }   // écarté à la vérification
            if (byName) {                  // mode « nom des fichiers » : pseudo pris dans le nom
                String vp = ScreenSort.pseudoFromName(m.path, known);
                if (vp == null) { if (all) { res.total--; continue; } res.none++; res.unknown.add(m); }   // toute la galerie : sans pseudo = on ne touche pas
                else { found.put(m, vp); scores.put(m, 4f); }
                continue;
            }
            // vidéo : le filigrane TikTok « @pseudo » vu DANS la vidéo passe avant le nom du fichier.
            // Le nom ne sert que si aucun « @pseudo » n'a été trouvé dans la vidéo.
            if (m.video) {
                String[] cv = cache.get(m.path);
                if (cv == null || !cv[0].equals(Long.toString(new File(m.path).lastModified()))) { res.toRead.add(m); continue; }
                if (!cv[1].isEmpty()) {
                    found.put(m, cv[1]);
                    float sc = 4f;
                    if (cv.length > 2) { try { sc = Float.parseFloat(cv[2]); } catch (NumberFormatException ignored) { } }
                    scores.put(m, sc);
                    continue;
                }
                String vn = ScreenSort.pseudoFromName(m.path, known);
                if (vn != null) { found.put(m, vn); scores.put(m, 3f); continue; }
                res.none++;
                res.unknown.add(m);
                continue;
            }
            // photo dont le NOM contient déjà un pseudo (ahatik (00001).jpg, ahatik_plage.jpg) : pris dans le nom,
            // sans lecture de l'image (plus rapide, et juste même s'il n'y a rien d'écrit dessus)
            String np = ScreenSort.pseudoFromName(m.path, known);
            if (np != null) { found.put(m, np); scores.put(m, 4f); continue; }
            String[] ce = cache.get(m.path);
            if (ce == null || !ce[0].equals(Long.toString(new File(m.path).lastModified()))) { res.toRead.add(m); continue; }
            if (ce[1].isEmpty()) {
                res.none++;
                res.unknown.add(m);
                continue;
            }
            found.put(m, ce[1]);
            float sc = 0f;
            if (ce.length > 2) {
                try { sc = Float.parseFloat(ce[2]); } catch (NumberFormatException ignored) { }
            }
            scores.put(m, sc);
        }
        Map<String, Integer> globalCount = null;
        if (everything != null) {   // un seul dossier trié : « vu une seule fois » = dans toute la galerie
            globalCount = new HashMap<>();
            for (MediaItem m : everything) {
                if (m.path.contains("/.Galerie-coffre") || isCaptureFolder(m.path)) continue;
                String gp = ScreenSort.pseudoFromName(m.path, known);
                if (gp == null) continue;
                String k = ScreenSort.fold(gp);
                Integer n = globalCount.get(k);
                globalCount.put(k, n == null ? 1 : n + 1);
            }
        }
        // « ahatik_xxx » rejoint « ahatik » si « ahatik » existe déjà (fichier seul, dossier, ailleurs dans la galerie)
        java.util.Set<String> roots = new java.util.HashSet<>();
        for (String v : found.values()) if (!v.matches(".*[_\\-. ].*")) roots.add(ScreenSort.fold(v));
        for (String k : existing.keySet()) roots.add(k);
        if (globalCount != null) roots.addAll(globalCount.keySet());
        // (plus de fusion « amine_lea » → « amine » : un pseudo peut contenir des « _ »)
        // nom des fichiers : dossier existant seulement si le nom est EXACTEMENT le pseudo (majuscules et @ mis à part)
        Map<String, String> strictExisting = new HashMap<>();
        if (byName) for (Map.Entry<String, String> e : existing.entrySet())
            if (e.getKey().startsWith("\u0001")) strictExisting.put(e.getKey().substring(1), e.getValue());
        Map<String, Row> byDest = new LinkedHashMap<>();
        final boolean renumOn = c.getSharedPreferences("galerie", android.content.Context.MODE_PRIVATE).getBoolean("ss_renum", true);
        int alreadyDone = 0;
        for (ScreenSort.Group g : ScreenSort.group(found, !byName)) {
            boolean ignored = false;
            for (String k : g.keys) if (ignore.contains(k)) { ignored = true; break; }
            if (ignored) { res.ignored += g.items.size(); continue; }
            String dest = byName ? chosenExact(chosen, g.keys) : chosenFor(chosen, g.keys);
            boolean isChosen = dest != null;
            if (dest == null) dest = byName ? strictExisting.get(ScreenSort.strictKey(g.name)) : existingFor(existing, g.name);
            File base = new File(src);
            if (byName && !all && base.getParentFile() != null) base = base.getParentFile(); // à côté de « Divers », pas dedans
            boolean toOnce = false;   // « Once » retiré : chaque pseudo a son dossier
            if (dest == null) dest = new File(base, g.name).getAbsolutePath();
            Row r = byDest.get(dest);
            if (r == null) {
                r = new Row();
                r.dest = dest;
                r.label = new File(dest).getName();
                r.existing = new File(dest).isDirectory();
                byDest.put(dest, r);
            }
            r.chosen |= isChosen;
            r.once |= toOnce;
            for (MediaItem m : g.items) {
                File f = new File(m.path);
                String ps = toOnce ? g.name : r.label;
                // déjà dans son dossier et déjà bien nommé : rien à faire, on ne le montre pas
                if (dest.equals(f.getParent()) && (!renumOn || PseudoRename.isFormatted(f.getName(), ps))) { alreadyDone++; continue; }
                r.items.add(m);
                if (toOnce) r.pseudoOf.put(m, g.name);
            }
            r.keys.addAll(g.keys);
            for (MediaItem m : g.items) {
                Float sc = scores.get(m);
                if (sc != null) { r.scoreSum += sc; r.scoreN++; }
            }
        }
        for (java.util.Iterator<Row> it = byDest.values().iterator(); it.hasNext(); ) if (it.next().items.isEmpty()) it.remove();
        res.total -= alreadyDone;
        res.withPseudo = found.size() - res.ignored - alreadyDone;
        for (Row r : byDest.values()) r.conf = r.scoreN == 0 ? 0f : r.scoreSum / r.scoreN;
        List<Row> rows = new ArrayList<>(byDest.values());
        Collections.sort(rows, (a, b) -> {   // le plus de médias en haut
            int d = b.items.size() - a.items.size();
            return d != 0 ? d : String.valueOf(a.label).compareToIgnoreCase(String.valueOf(b.label));
        });
        res.rows.addAll(rows);
        return res;
    }

    // ------------------------------------------------------------------ lecture des images (service)

    private void analyze() {
        if (isRunning() || moving) return;
        if (sourceDir == null) { chooseSource(); return; }
        if (result == null || computing) { toast("Un instant, la liste se prépare"); return; }
        if (result.toRead.isEmpty()) { toast("Toutes les captures sont déjà lues"); return; }
        if (askBatteryOnce()) return;
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
        }
        ScreenSortService.pendingItems = new ArrayList<>(result.toRead);
        recomputeAfterRun = true;
        try {
            ScreenSortService.start(this, sourceDir);
        } catch (Throwable t) {
            toast("Impossible de lancer la lecture");
            return;
        }
        h.postDelayed(this::renderProgress, 300);
    }

    private void onServiceChanged() {
        if (isRunning()) { renderProgress(); return; }
        progress.setVisibility(View.GONE);
        cancelBtn.setVisibility(View.GONE);
        analyzeBtn.setEnabled(true);
        analyzeBtn.setAlpha(1f);
        if (recomputeAfterRun) {
            recomputeAfterRun = false;
            compute();
        }
    }

    private void renderProgress() {
        ScreenSortService.State st = ScreenSortService.state;
        if (st == null || !st.running) { onServiceChanged(); return; }
        analyzeBtn.setEnabled(false);
        analyzeBtn.setAlpha(0.5f);
        cancelBtn.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        progress.setMax(Math.max(1, st.total));
        progress.setProgress(st.done);
        statusView.setText("Lecture… " + st.done + " / " + st.total + "  ·  " + st.found.size() + " avec un pseudo\n"
                + "Vous pouvez quitter cet écran, la lecture continue.");
    }

    // ------------------------------------------------------------------ affichage

    /** Mode « nom des fichiers » : nombre minimum de médias pour créer un dossier (1 = tout). */
    private int minCount() {
        if (!byName) return includeSingles ? 1 : 2;
        return Math.max(1, Math.min(10, getSharedPreferences("galerie", MODE_PRIVATE).getInt("pseudo_min", 1)));
    }

    private boolean hidden(Row r) {
        return r.items.size() < minCount() && !r.existing && !r.chosen && !r.once;
    }

    /** Choix : créer un dossier pour tous les pseudos, ou seulement à partir de 2…10 médias (les autres restent où ils sont). */
    private void pickMinCount() {
        final String[] labels = new String[10];
        labels[0] = "Tous (même 1 seul média)";
        for (int k = 2; k <= 10; k++) labels[k - 1] = "Minimum " + k + " médias";
        new android.app.AlertDialog.Builder(this)
                .setTitle("Créer un dossier pour un pseudo…")
                .setSingleChoiceItems(labels, minCount() - 1, (d, w) -> {
                    d.dismiss();
                    getSharedPreferences("galerie", MODE_PRIVATE).edit().putInt("pseudo_min", w + 1).apply();
                    showResults();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** Dossiers de captures / enregistrements d'écran : jamais touchés par « Toute la galerie ». */
    static boolean isCaptureFolder(String path) {
        File parent = new File(path).getParentFile();
        if (parent == null) return false;
        String p = parent.getAbsolutePath().toLowerCase(java.util.Locale.ROOT).replace(' ', '_').replace('-', '_');
        String[] bad = {"screenshot", "screen_shot", "screenrecord", "screen_record", "screenrecorder", "screen_recording",
                "capture", "captures_d", "enregistrement", "record", "scrnshot", "screencast"};
        for (String b : bad) if (p.contains(b)) return true;
        return false;
    }

    private boolean matchesFilter(Row r) {
        return rowFilter.isEmpty() || SearchIndex.norm(r.label).contains(rowFilter)
                || SearchIndex.norm(new File(r.dest).getName()).contains(rowFilter);
    }

    private void showResults() {
        resultBox.removeAllViews();
        if (result == null) {
            moveBtn.setVisibility(View.GONE);
            singlesBtn.setVisibility(View.GONE);
            undoBtn.setVisibility(View.GONE);
            return;
        }
        if (!isRunning()) {
            int n = result.toRead.size();
            analyzeBtn.setText(n > 0 ? "Lire " + n + (n > 1 ? " captures pas encore lues" : " capture pas encore lue") : "Toutes les captures sont lues");
            analyzeBtn.setAlpha(n > 0 ? 1f : 0.5f);
        }
        int toMove = 0, singles = 0, shown = 0;
        for (final Row r : result.rows) {
            if (r.items.size() < (byName ? Math.max(2, minCount()) : 2) && !r.existing && !r.chosen) singles++;
            if (!rowFilter.isEmpty() ? !matchesFilter(r) : hidden(r)) continue;
            shown++;
            final boolean on = !unchecked.contains(r.dest);
            if (on && !needsChoice(r)) toMove += r.items.size();
            if (shown <= rowLimit) resultBox.addView(rowView(r, on), lp());
        }
        if (shown > rowLimit) {   // moins de lignes à la fois : miniatures qui s'affichent vite
            final int rest = shown - rowLimit;
            Button more = button("Afficher plus (" + rest + " pseudo" + (rest > 1 ? "s" : "") + " de plus)", false);
            more.setOnClickListener(v -> { rowLimit += 40; showResults(); });
            resultBox.addView(more, lp(44));
        }
        if (shown == 0 && !rowFilter.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("Aucun pseudo ne correspond.");
            none.setTextColor(Ui.MUTED);
            none.setPadding(dp(4), dp(6), dp(4), dp(6));
            resultBox.addView(none, lp());
        }
        if (!isRunning() && rowFilter.isEmpty() && !result.unknown.isEmpty()) resultBox.addView(unknownView(result.unknown), lp());
        if (!isRunning()) {
            StringBuilder sb = new StringBuilder();
            sb.append(result.total).append(result.total > 1 ? " captures à trier" : " capture à trier");
            sb.append(" · ").append(result.withPseudo).append(" avec un pseudo");
            if (result.none > 0) sb.append(" · ").append(result.none).append(" sans pseudo");
            if (result.ignored > 0) sb.append(" · ").append(result.ignored).append(" ignorée(s)");
            if (!result.toRead.isEmpty()) sb.append(" · ").append(result.toRead.size()).append(" pas encore lues");
            if (result.skipped > 0) sb.append(" · ").append(result.skipped).append(" écartée(s)");
            sb.append(shown == 0 ? "\nRien à ranger pour l'instant." : "\nToucher une carte = voir et trier · pastille → = changer de dossier · ⋮ = renommer, ignorer.");
            statusView.setText(sb.toString());
        }
        if (byName) {
            int mc = minCount();
            int small = 0;
            for (Row r : result.rows) if (r.items.size() < mc && !r.existing && !r.chosen) small++;
            singlesBtn.setText("Créer un dossier : " + (mc == 1 ? "pour tous les pseudos" : "à partir de " + mc + " médias")
                    + (small > 0 ? " · " + small + " pseudo(s) restent dans le dossier" : "") + "  ▾");
            singlesBtn.setVisibility(View.VISIBLE);
        } else if (singles > 0) {
            singlesBtn.setText(includeSingles ? "Masquer les pseudos vus une seule fois (" + singles + ")"
                    : "Afficher aussi les pseudos vus une seule fois (" + singles + ")");
            singlesBtn.setVisibility(View.VISIBLE);
        } else singlesBtn.setVisibility(View.GONE);
        if (toMove > 0) {
            moveBtn.setText("Tout ranger · " + toMove + (toMove > 1 ? " médias" : " média"));
            moveBtn.setVisibility(View.VISIBLE);
        } else moveBtn.setVisibility(View.GONE);
        undoBtn.setVisibility(!isRunning() && ScreenSort.hasLastMove(this) ? View.VISIBLE : View.GONE);
        int jn = isRunning() ? 0 : ScreenSort.journalCount(this);
        undoAllBtn.setText("Tout remettre comme avant (" + jn + (jn > 1 ? " fichiers rangés)" : " fichier rangé)"));
        undoAllBtn.setVisibility(jn > 0 ? View.VISIBLE : View.GONE);
        if (!isRunning() && result.skipped > 0) {
            Button back = button("Remettre les " + result.skipped + " médias écartés dans la liste", false);
            back.setTextSize(13);
            back.setOnClickListener(v -> { saveSkip(new HashSet<>()); compute(); });
            resultBox.addView(back, lp(44));
        }
    }

    /** Bloc des captures dont le pseudo n'a pas pu être lu : on peut les voir et les ranger à la main. */
    private View unknownView(final List<MediaItem> items) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.rect(this, Ui.CARD, 12));
        box.setPadding(dp(12), dp(8), dp(12), dp(8));
        TextView t = new TextView(this);
        t.setText("Sans pseudo lisible · " + items.size() + (items.size() > 1 ? " captures" : " capture"));
        t.setTextColor(Ui.TEXT);
        t.setTextSize(16);
        t.setTypeface(null, Typeface.BOLD);
        box.addView(t);
        TextView hint = new TextView(this);
        hint.setText("Pseudo coupé, flou ou absent (ou vidéo sans pseudo dans son nom) : regardez-les, puis rangez-les à la main.");
        hint.setTextColor(Ui.MUTED);
        hint.setTextSize(12);
        box.addView(hint);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(0, dp(6), 0, dp(6));
        for (int i = 0; i < Math.min(3, items.size()); i++) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.rect(this, Ui.BG, 6));
            iv.setClipToOutline(true);
            thumbs.load(items.get(i), iv);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(52), dp(52));
            ip.setMargins(0, 0, dp(6), 0);
            strip.addView(iv, ip);
        }
        strip.setOnClickListener(v -> openUnknownReview(items));
        box.addView(strip);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        Button see = button("Voir", false);
        see.setTextSize(13);
        see.setOnClickListener(v -> openUnknownReview(items));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, dp(38));
        sp.setMargins(0, 0, dp(8), 0);
        btns.addView(see, sp);
        Button mv = button("Ranger dans…", true);
        mv.setTextSize(13);
        mv.setOnClickListener(v -> pickUnknownDest(items));
        btns.addView(mv, new LinearLayout.LayoutParams(-2, dp(38)));
        box.addView(btns);
        return box;
    }

    /** « Sans pseudo lisible » : même écran (ouvrir, sélectionner, déplacer vers le pseudo qu'on veut). */
    private void openUnknownReview(List<MediaItem> items) {
        Row r = new Row();
        r.label = "Sans pseudo lisible";
        r.items.addAll(items);
        openReview(r);
    }

    private void pickUnknownDest(final List<MediaItem> items) {
        if (moving) { toast("Un rangement est déjà en cours, patientez"); return; }
        quickDest("Ranger les captures sans pseudo dans…", null, dest -> {
            Row r = new Row();
            r.dest = dest.getAbsolutePath();
            r.label = dest.getName();
            r.existing = dest.isDirectory();
            r.chosen = true;
            r.items.addAll(items);
            List<Row> l = new ArrayList<>();
            l.add(r);
            doMove(l);
        });
    }

    /** Carte d'un pseudo : nom + nombre, 4 miniatures, pastille du dossier (toucher = changer), bouton Ranger. */
    private View rowView(final Row r, final boolean on) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rect(this, Ui.CARD, 14));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setOnClickListener(v -> openReview(r));
        card.setOnLongClickListener(v -> { rowMenu(v, r); return true; });

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView a = new TextView(this);
        a.setText(r.label);
        a.setTextColor(Ui.TEXT);
        a.setTextSize(17);
        a.setTypeface(null, Typeface.BOLD);
        a.setSingleLine(true);
        a.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        head.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
        TextView n = new TextView(this);
        n.setText(r.items.size() + (r.items.size() > 1 ? " médias" : " média") + (r.conf > 0 && r.conf < 4f ? " · à vérifier" : ""));
        n.setTextColor(r.conf > 0 && r.conf < 4f ? 0xFFE6A23C : Ui.MUTED);
        n.setTextSize(13);
        head.addView(n);
        TextView menu = new TextView(this);
        menu.setText("⋮");
        menu.setTextColor(Ui.MUTED);
        menu.setTextSize(20);
        menu.setPadding(dp(10), 0, dp(2), 0);
        menu.setOnClickListener(v -> rowMenu(v, r));
        head.addView(menu);
        card.addView(head);

        LinearLayout strip = new LinearLayout(this);
        strip.setPadding(0, dp(8), 0, dp(8));
        int shown = Math.min(4, r.items.size());
        for (int i = 0; i < 4; i++) {
            android.widget.FrameLayout f = new android.widget.FrameLayout(this);
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, dp(66), 1);
            fp.setMargins(i == 0 ? 0 : dp(4), 0, 0, 0);
            if (i < shown) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.rect(this, Ui.BG, 8));
                iv.setClipToOutline(true);
                thumbs.load(r.items.get(i), iv);
                f.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
                if (i == 3 && r.items.size() > 4) {
                    TextView more = new TextView(this);
                    more.setText("+" + (r.items.size() - 3));
                    more.setTextColor(Color.WHITE);
                    more.setTextSize(15);
                    more.setTypeface(null, Typeface.BOLD);
                    more.setGravity(Gravity.CENTER);
                    more.setBackground(Ui.rect(this, 0x99000000, 8));
                    f.addView(more, new android.widget.FrameLayout.LayoutParams(-1, -1));
                }
            }
            strip.addView(f, fp);
        }
        card.addView(strip);

        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        TextView chip = new TextView(this);
        String dn = new File(r.dest).getName();
        final boolean choose = needsChoice(r);
        chip.setText(choose ? "→ ? Choisir le dossier (aucun « " + dn + " »)  ▾"
                : "→ " + dn + (r.existing ? "  (existe)" : "  (nouveau, choisi)") + "  ▾");
        chip.setTextSize(13);
        chip.setSingleLine(true);
        chip.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        chip.setTextColor(r.existing ? 0xFF085041 : choose ? 0xFF3A2A00 : Ui.TEXT);
        chip.setBackground(Ui.rect(this, r.existing ? 0xFFE1F5EE : choose ? 0xFFFFD27A : 0xFF2C313B, 16));
        chip.setPadding(dp(12), dp(7), dp(12), dp(7));
        chip.setOnClickListener(v -> chooseDest(r));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
        cp.setMargins(0, 0, dp(10), 0);
        foot.addView(chip, cp);
        Button one = button(choose ? "Choisir…" : "Ranger", true);
        one.setTextSize(14);
        one.setPadding(dp(16), 0, dp(16), 0);
        one.setMinWidth(0);
        one.setMinimumWidth(0);
        one.setOnClickListener(v -> {
            if (needsChoice(r)) { chooseDest(r); return; }   // pas de création automatique : on choisit d'abord
            List<Row> l = new ArrayList<>();
            l.add(r);
            doMove(l);
        });
        foot.addView(one, new LinearLayout.LayoutParams(-2, dp(40)));
        card.addView(foot);

        LinearLayout wrap = new LinearLayout(this);   // marge entre les cartes
        wrap.setPadding(0, 0, 0, dp(8));
        wrap.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    private void openItems(List<MediaItem> items) {
        ArrayList<String> paths = new ArrayList<>();
        for (MediaItem m : items) if (new File(m.path).exists()) paths.add(m.path);
        if (paths.isEmpty()) return;
        ViewerActivity.sPaths = paths;
        Intent it = new Intent(this, ViewerActivity.class);
        it.putExtra("index", 0);
        it.putExtra("random", false);
        startActivity(it);
    }

    // ------------------------------------------------------------------ vérifier avant de ranger

    private static final String SKIP_PREF = "ss_skip";

    static Set<String> loadSkip(android.content.Context c) {
        return new HashSet<>(c.getSharedPreferences("galerie", MODE_PRIVATE).getStringSet(SKIP_PREF, new HashSet<>()));
    }

    private void saveSkip(Set<String> s) {
        getSharedPreferences("galerie", MODE_PRIVATE).edit().putStringSet(SKIP_PREF, new HashSet<>(s)).apply();
    }

    /**
     * Écran plein : toutes les images et vidéos d'une ligne.
     * Toucher = ouvrir en grand · appui long = sélectionner · sélection → « Déplacer vers… » (recherche) ou « Écarter ».
     */
    private void openReview(final Row r) {
        if (r.items.isEmpty()) return;
        final List<MediaItem> items = new ArrayList<>(r.items);
        final Set<String> drop = new HashSet<>();
        final Set<String> sel = new HashSet<>();
        final boolean[] selMode = {false};   // bouton « Sélectionner » : toucher = cocher
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Ui.BAR);
        top.addView(Ui.iconButton(this, R.drawable.ic_back, v -> dlg.dismiss()), new LinearLayout.LayoutParams(dp(48), dp(56)));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(r.label);
        title.setTextColor(Ui.TEXT);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        tt.addView(title);
        TextView sub = new TextView(this);
        sub.setText(r.dest == null ? "Appui long pour sélectionner, puis « Déplacer… »"
                : "→ " + new File(r.dest).getName() + (r.existing ? " (dossier existant)" : " (nouveau dossier)"));
        sub.setTextColor(r.dest != null && r.existing ? 0xFF6FD08C : Ui.MUTED);
        sub.setTextSize(12);
        tt.addView(sub);
        top.addView(tt, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView selBtn = new TextView(this);
        selBtn.setTextSize(15);
        selBtn.setTypeface(null, Typeface.BOLD);
        selBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams sbl = new LinearLayout.LayoutParams(-2, -2);
        sbl.setMargins(0, 0, dp(10), 0);
        top.addView(selBtn, sbl);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        final TextView hint = new TextView(this);
        hint.setText("Toucher = ouvrir · appui long = sélectionner (puis déplacer ou écarter)");
        hint.setTextColor(Ui.MUTED);
        hint.setTextSize(13);
        hint.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.addView(hint);

        final int cols = 4;
        final int cell = getResources().getDisplayMetrics().widthPixels / cols;
        final androidx.recyclerview.widget.RecyclerView rv = new androidx.recyclerview.widget.RecyclerView(this);
        rv.setLayoutManager(new androidx.recyclerview.widget.GridLayoutManager(this, cols));
        rv.setHasFixedSize(true);

        final TextView info = new TextView(this);
        final Button go = button("", true);
        final Button moveSel = button("", true);
        final Button dropSel = button("", false);
        final Runnable[] update = new Runnable[1];

        final androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder> ad =
                new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            @Override
            public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(android.view.ViewGroup parent, int type) {
                android.widget.FrameLayout f = new android.widget.FrameLayout(ScreenSortActivity.this);
                f.setLayoutParams(new android.view.ViewGroup.LayoutParams(-1, cell));
                f.setPadding(dp(1), dp(1), dp(1), dp(1));
                ImageView iv = new ImageView(ScreenSortActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackgroundColor(Ui.CARD);
                f.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
                TextView badge = new TextView(ScreenSortActivity.this);
                badge.setTextColor(Color.WHITE);
                badge.setTextSize(12);
                badge.setShadowLayer(4, 0, 0, Color.BLACK);
                badge.setPadding(dp(5), dp(3), dp(5), dp(3));
                f.addView(badge, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));
                TextView mark = new TextView(ScreenSortActivity.this);   // ✕ écarté / ✓ sélectionné
                mark.setTextColor(Color.WHITE);
                mark.setTextSize(30);
                mark.setGravity(Gravity.CENTER);
                f.addView(mark, new android.widget.FrameLayout.LayoutParams(-1, -1));
                return new androidx.recyclerview.widget.RecyclerView.ViewHolder(f) { };
            }

            @Override
            public void onBindViewHolder(androidx.recyclerview.widget.RecyclerView.ViewHolder vh, int pos) {
                final MediaItem m = items.get(pos);
                android.widget.FrameLayout f = (android.widget.FrameLayout) vh.itemView;
                thumbs.load(m, (ImageView) f.getChildAt(0));
                ((TextView) f.getChildAt(1)).setText(m.video ? "▶ vidéo" : "");
                TextView mark = (TextView) f.getChildAt(2);
                if (sel.contains(m.path)) {
                    mark.setVisibility(View.VISIBLE);
                    mark.setText("✓");
                    mark.setBackgroundColor((Ui.ACCENT & 0x00FFFFFF) | 0x90000000);
                } else if (drop.contains(m.path)) {
                    mark.setVisibility(View.VISIBLE);
                    mark.setText("✕");
                    mark.setBackgroundColor(0xB0000000);
                } else mark.setVisibility(View.GONE);
                f.setOnClickListener(v -> {
                    int at = vh.getBindingAdapterPosition();
                    if (at < 0) return;
                    if (selMode[0] || !sel.isEmpty()) {     // en sélection : toucher = cocher / décocher
                        if (!sel.remove(m.path)) sel.add(m.path);
                        notifyItemChanged(at);
                        update[0].run();
                        return;
                    }
                    ArrayList<String> ps = new ArrayList<>();
                    for (MediaItem x : items) ps.add(x.path);
                    ViewerActivity.sPaths = ps;
                    Intent it = new Intent(ScreenSortActivity.this, ViewerActivity.class);
                    it.putExtra("index", at);
                    it.putExtra("random", false);
                    startActivity(it);
                });
                f.setOnLongClickListener(v -> {
                    int at = vh.getBindingAdapterPosition();
                    if (at < 0) return true;
                    selMode[0] = true;
                    if (!sel.remove(m.path)) sel.add(m.path);
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                    notifyItemChanged(at);
                    update[0].run();
                    return true;
                });
            }

            @Override
            public int getItemCount() { return items.size(); }
        };
        rv.setAdapter(ad);
        root.addView(rv, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(Ui.BAR);
        bottom.setPadding(dp(12), dp(8), dp(12), dp(10));
        info.setTextColor(Ui.TEXT);
        info.setTextSize(14);
        info.setPadding(dp(2), 0, 0, dp(6));
        bottom.addView(info);
        LinearLayout btns = new LinearLayout(this);
        final Button pickBtn = button("Choisir des médias", false);
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(48), 1);
        b1.setMargins(0, 0, dp(8), 0);
        btns.addView(pickBtn, b1);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(48), 1);
        b2.setMargins(0, 0, dp(8), 0);
        btns.addView(dropSel, b2);
        btns.addView(moveSel, new LinearLayout.LayoutParams(0, dp(48), 1));
        btns.addView(go, new LinearLayout.LayoutParams(0, dp(48), 1));
        bottom.addView(btns);
        root.addView(bottom, new LinearLayout.LayoutParams(-1, -2));

        update[0] = () -> {
            int keep = 0;
            for (MediaItem m : items) if (!drop.contains(m.path)) keep++;
            boolean selecting = selMode[0] || !sel.isEmpty();
            selBtn.setText(selecting ? "Terminé" : "Sélectionner");
            selBtn.setTextColor(selecting ? 0xFF0F1115 : Ui.ACCENT);
            selBtn.setBackground(Ui.rect(ScreenSortActivity.this, selecting ? Ui.ACCENT : 0x00000000, 18));
            if (selecting) {
                info.setText(sel.isEmpty() ? "Touchez les médias à déplacer ou à écarter" : sel.size() + " sélectionné(s)");
                hint.setText("Toucher = cocher / décocher");
            } else {
                String dn = r.dest == null ? null : new File(r.dest).getName();
                info.setText(keep + " à ranger" + (dn != null ? " dans « " + dn + " »" : "") + (drop.isEmpty() ? "" : " · " + drop.size() + " écarté(s)"));
                hint.setText("Toucher = ouvrir en grand · « Sélectionner » pour en déplacer certains ailleurs");
            }
            dropSel.setText(sel.isEmpty() ? "Écarter" : "Écarter " + sel.size());
            moveSel.setText(sel.isEmpty() ? "Déplacer vers…" : "Déplacer " + sel.size() + " vers…");
            dropSel.setAlpha(sel.isEmpty() ? 0.5f : 1f);
            moveSel.setAlpha(sel.isEmpty() ? 0.5f : 1f);
            dropSel.setVisibility(selecting ? View.VISIBLE : View.GONE);
            moveSel.setVisibility(selecting ? View.VISIBLE : View.GONE);
            pickBtn.setVisibility(selecting ? View.GONE : View.VISIBLE);
            go.setVisibility(selecting || r.dest == null ? View.GONE : View.VISIBLE);   // « sans pseudo » : pas de dossier prévu
            go.setText(keep > 0 ? "Ranger les " + keep : "Fermer");
        };
        final Runnable enterSel = () -> { selMode[0] = true; ad.notifyDataSetChanged(); update[0].run(); };
        final Runnable leaveSel = () -> { selMode[0] = false; sel.clear(); ad.notifyDataSetChanged(); update[0].run(); };
        selBtn.setOnClickListener(v -> { if (selMode[0] || !sel.isEmpty()) leaveSel.run(); else enterSel.run(); });
        pickBtn.setOnClickListener(v -> enterSel.run());
        update[0].run();

        // Écarter la sélection (✕ : reste à sa place) ; re-sélectionner un écarté puis Écarter = le remettre
        dropSel.setOnClickListener(v -> {
            if (sel.isEmpty()) { toast("Touchez d'abord les médias à écarter"); return; }
            for (String p : sel) { if (!drop.remove(p)) drop.add(p); }
            sel.clear();
            selMode[0] = false;
            ad.notifyDataSetChanged();
            update[0].run();
        });
        // Déplacer la sélection vers le pseudo / dossier qu'on veut (avec recherche)
        moveSel.setOnClickListener(v -> {
            if (moving) { toast("Un rangement est en cours, patientez"); return; }
            final List<MediaItem> chosen = new ArrayList<>();
            for (MediaItem m : items) if (sel.contains(m.path)) chosen.add(m);
            if (chosen.isEmpty()) { toast("Touchez d'abord les médias à déplacer"); return; }
            quickDest("Déplacer " + chosen.size() + (chosen.size() > 1 ? " médias" : " média") + " vers…", r.dest, dir -> {
                Row nr = new Row();
                nr.dest = dir.getAbsolutePath();
                nr.label = dir.getName();
                nr.existing = dir.isDirectory();
                nr.chosen = true;
                nr.items.addAll(chosen);
                for (MediaItem m : chosen) { items.remove(m); sel.remove(m.path); drop.remove(m.path); }
                selMode[0] = false;
                ad.notifyDataSetChanged();
                update[0].run();
                List<Row> l = new ArrayList<>();
                l.add(nr);
                doMove(l);
                if (items.isEmpty()) dlg.dismiss();
            });
        });

        // écartés = mémorisés : ils ne reviennent plus dans cette ligne (jusqu'à « les remettre »)
        final boolean[] moving2 = {false};
        dlg.setOnDismissListener(x -> {
            if (drop.isEmpty()) return;
            Set<String> s = loadSkip(this);
            s.addAll(drop);
            saveSkip(s);
            if (!moving2[0] && !moving) compute();   // sinon le rangement recalcule la liste à la fin
        });
        dlg.setOnKeyListener((d, code, ev) -> {      // retour : quitte d'abord la sélection
            if (code == android.view.KeyEvent.KEYCODE_BACK && ev.getAction() == android.view.KeyEvent.ACTION_UP && (selMode[0] || !sel.isEmpty())) {
                sel.clear();
                selMode[0] = false;
                ad.notifyDataSetChanged();
                update[0].run();
                return true;
            }
            return false;
        });
        go.setOnClickListener(v -> {
            moving2[0] = true;
            Row nr = new Row();
            nr.dest = r.dest;
            nr.label = r.label;
            nr.existing = r.existing;
            nr.chosen = r.chosen;
            nr.once = r.once;
            nr.pseudoOf.putAll(r.pseudoOf);
            for (MediaItem m : items) if (!drop.contains(m.path)) nr.items.add(m);
            dlg.dismiss();
            if (nr.items.isEmpty()) return;
            if (moving) { toast("Un rangement est en cours, réessayez dans un instant"); return; }
            if (needsChoice(r)) {   // pas de dossier existant : on choisit (existant, ou créer avec le nom voulu)
                quickDest("Ranger « " + r.label + " » dans…", r.dest, dir -> {
                    setDest(r, dir.getAbsolutePath());
                    nr.dest = dir.getAbsolutePath();
                    nr.existing = dir.isDirectory();
                    nr.chosen = true;
                    List<Row> l = new ArrayList<>();
                    l.add(nr);
                    doMove(l);
                });
                return;
            }
            List<Row> l = new ArrayList<>();
            l.add(nr);
            doMove(l);
        });
        dlg.setContentView(root);
        dlg.show();
    }

    // ------------------------------------------------------------------ corriger une ligne

    private void rowMenu(View anchor, final Row r) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Vérifier (tout voir, écarter)…");
        pm.getMenu().add(0, 2, 0, "Renommer le dossier…");
        pm.getMenu().add(0, 3, 0, "Choisir le dossier / fusionner (recherche)…");
        if (r.chosen) pm.getMenu().add(0, 5, 0, "Revenir au dossier proposé");
        pm.getMenu().add(0, 6, 0, "Ignorer ce pseudo");
        pm.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1: openReview(r); break;
                case 2: renameRow(r); break;
                case 3: chooseDest(r); break;
                case 5: setDest(r, null); break;
                case 6: ignoreRow(r); break;
            }
            return true;
        });
        pm.show();
    }

    /** Ne plus proposer ce pseudo (ses captures restent où elles sont). */
    private void ignoreRow(final Row r) {
        ScreenSort.addIgnore(this, r.keys);
        unchecked.remove(r.dest);
        toast("Pseudo ignoré : « " + r.label + " »");
        compute();
    }

    /** Mémorise la destination pour tous les pseudos de la ligne (aussi pour les prochaines lectures) ; null = oublier. */
    private void setDest(Row r, String dest) {
        Map<String, String> m = ScreenSort.loadDest(this);
        for (String k : r.keys) {
            if (dest == null) m.remove(k); else m.put(k, dest);
        }
        ScreenSort.saveDest(this, m);
        unchecked.remove(r.dest);
        if (dest == null) { compute(); return; }
        // mise à jour immédiate de la carte (plus de nouveau calcul de toute la liste : bien plus rapide)
        r.dest = dest;
        r.existing = new File(dest).isDirectory();
        r.chosen = true;
        showResults();
    }

    private void renameRow(final Row r) {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(r.label);
        et.setSelectAllOnFocus(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(et, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this)
                .setTitle("Nom du dossier")
                .setView(box)
                .setPositiveButton("OK", (d, w) -> {
                    String n = et.getText().toString().trim();
                    if (!FileUtil.isValidName(n)) { toast("Nom invalide"); return; }
                    setDest(r, new File(sourceDir, n).getAbsolutePath());
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void pickExisting(final Row r) {
        File start = new File(r.dest).isDirectory() ? new File(r.dest).getParentFile() : new File(sourceDir);
        FolderPicker.show(this, start, "Ranger « " + r.label + " » dans…", dest -> {
            if (dest.getAbsolutePath().equals(sourceDir)) { toast("Choisissez un autre dossier que celui des captures"); return; }
            setDest(r, dest.getAbsolutePath());
        });
    }

    private interface DestCb { void picked(File dir); }

    /** Choisir où ranger une ligne : autre pseudo (fusion), dossier existant, nouveau dossier — avec recherche. */
    /** Captures (pseudo lu sur l'image) : aucun dossier n'est créé tout seul. Sans dossier existant ni choix → à choisir. */
    private boolean needsChoice(Row r) {
        return !byName && !r.existing && !r.chosen;
    }

    private void chooseDest(final Row r) {
        quickDest("Ranger « " + r.label + " » dans…", r.dest, dir -> setDest(r, dir.getAbsolutePath()));
    }

    // ------------------------------------------------------------------ panneau « Déplacer vers… » (récents + recherche)

    private static final String RECENT_DEST = "ss_recent_dest";

    private List<String> recentDests() {
        String s = getSharedPreferences("galerie", MODE_PRIVATE).getString(RECENT_DEST, "");
        List<String> out = new ArrayList<>();
        for (String p : s.split("\n")) if (!p.isEmpty() && !out.contains(p)) out.add(p);
        return out;
    }

    private void pushRecentDest(String path) {
        List<String> r = recentDests();
        r.remove(path);
        r.add(0, path);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < r.size() && i < 12; i++) sb.append(r.get(i)).append('\n');
        getSharedPreferences("galerie", MODE_PRIVATE).edit().putString(RECENT_DEST, sb.toString()).apply();
    }

    private static final class DestTile {
        String name, path, sub;
        MediaItem cover;
        String icon;          // « ➕ » / « 📂 » pour les tuiles spéciales
        Runnable action;
    }

    /**
     * Panneau « Déplacer vers… » façon galerie : les dossiers en vignettes (miniature, nom, nombre),
     * récents d'abord, recherche en haut, « Créer » et « Parcourir ».
     */
    private void quickDest(String title, final String current, final DestCb cb) {
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.rect(this, 0xFF1C1F25, 18));
        box.setPadding(dp(12), dp(14), dp(12), dp(12));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Ui.TEXT);
        t.setTextSize(17);
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(dp(4), 0, 0, 0);
        box.addView(t);
        final EditText q = new EditText(this);
        q.setSingleLine(true);
        q.setHint("🔍  Chercher un pseudo ou un dossier…");
        q.setHintTextColor(Ui.MUTED);
        q.setTextColor(Ui.TEXT);
        q.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        q.setBackground(Ui.rect(this, 0xFF262A31, 10));
        q.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(-1, -2);
        ql.setMargins(0, dp(10), 0, dp(6));
        box.addView(q, ql);
        final TextView sec = new TextView(this);
        sec.setTextColor(Ui.MUTED);
        sec.setTextSize(12);
        sec.setPadding(dp(4), dp(2), 0, dp(4));
        box.addView(sec);

        final int cols = 3;
        final int tileW = (getResources().getDisplayMetrics().widthPixels - dp(24)) / cols;
        final List<DestTile> tiles = new ArrayList<>();
        final androidx.recyclerview.widget.RecyclerView rv = new androidx.recyclerview.widget.RecyclerView(this);
        rv.setLayoutManager(new androidx.recyclerview.widget.GridLayoutManager(this, cols));
        final androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder> ad =
                new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            @Override
            public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(android.view.ViewGroup parent, int type) {
                LinearLayout cell = new LinearLayout(ScreenSortActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setPadding(dp(4), dp(4), dp(4), dp(6));
                cell.setLayoutParams(new android.view.ViewGroup.LayoutParams(-1, -2));
                android.widget.FrameLayout f = new android.widget.FrameLayout(ScreenSortActivity.this);
                ImageView iv = new ImageView(ScreenSortActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.rect(ScreenSortActivity.this, 0xFF2C313B, 10));
                iv.setClipToOutline(true);
                f.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
                TextView ic = new TextView(ScreenSortActivity.this);
                ic.setTextSize(30);
                ic.setGravity(Gravity.CENTER);
                f.addView(ic, new android.widget.FrameLayout.LayoutParams(-1, -1));
                cell.addView(f, new LinearLayout.LayoutParams(-1, tileW - dp(8)));
                TextView nm = new TextView(ScreenSortActivity.this);
                nm.setTextColor(Ui.TEXT);
                nm.setTextSize(13);
                nm.setSingleLine(true);
                nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                nm.setPadding(dp(2), dp(4), 0, 0);
                cell.addView(nm);
                TextView sb = new TextView(ScreenSortActivity.this);
                sb.setTextColor(Ui.MUTED);
                sb.setTextSize(11);
                sb.setSingleLine(true);
                sb.setPadding(dp(2), 0, 0, 0);
                cell.addView(sb);
                return new androidx.recyclerview.widget.RecyclerView.ViewHolder(cell) { };
            }

            @Override
            public void onBindViewHolder(androidx.recyclerview.widget.RecyclerView.ViewHolder vh, int pos) {
                final DestTile dt = tiles.get(pos);
                LinearLayout cell = (LinearLayout) vh.itemView;
                android.widget.FrameLayout f = (android.widget.FrameLayout) cell.getChildAt(0);
                ImageView iv = (ImageView) f.getChildAt(0);
                TextView ic = (TextView) f.getChildAt(1);
                if (dt.cover != null) { thumbs.load(dt.cover, iv); ic.setText(""); }
                else { iv.setImageDrawable(null); iv.setTag(null); ic.setText(dt.icon != null ? dt.icon : "📁"); }
                ((TextView) cell.getChildAt(1)).setText(dt.name);
                ((TextView) cell.getChildAt(2)).setText(dt.sub == null ? "" : dt.sub);
                cell.setOnClickListener(v -> dt.action.run());
            }

            @Override
            public int getItemCount() { return tiles.size(); }
        };
        rv.setAdapter(ad);
        box.addView(rv, new LinearLayout.LayoutParams(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.50f)));

        // tous les dossiers possibles, préparés une fois (pseudos détectés + dossiers de la galerie)
        final List<DestTile> allTiles = new ArrayList<>();
        final java.util.Map<String, DestTile> byPath = new HashMap<>();
        final List<String> norms = new ArrayList<>();
        final DestCb pick = dir -> {
            if (dir.getAbsolutePath().equals(sourceDir) && !allGallery) { toast("Choisissez un autre dossier que celui des captures"); return; }
            d.dismiss();
            cb.picked(dir);
        };
        List<MediaRepo.Album> albs = new ArrayList<>(MediaRepo.get().albums);
        Collections.sort(albs, (x, y) -> y.items.size() - x.items.size());
        for (MediaRepo.Album al : albs) {
            if (al.path.contains("/.Galerie-coffre") || al.path.equals(current)) continue;
            DestTile dt = new DestTile();
            dt.name = al.name;
            dt.path = al.path;
            dt.cover = al.cover();
            dt.sub = al.items.size() + (al.items.size() > 1 ? " médias" : " média");
            dt.action = () -> pick.picked(new File(dt.path));
            allTiles.add(dt);
            byPath.put(dt.path, dt);
        }
        if (result != null) for (Row o : result.rows) {
            if (o.dest == null || byPath.containsKey(o.dest) || o.dest.equals(current)) continue;
            DestTile dt = new DestTile();
            dt.name = new File(o.dest).getName();
            dt.path = o.dest;
            dt.cover = o.items.isEmpty() ? null : o.items.get(0);
            dt.sub = "nouveau dossier";
            dt.action = () -> pick.picked(new File(dt.path));
            allTiles.add(dt);
            byPath.put(dt.path, dt);
        }
        for (DestTile dt : allTiles) norms.add(SearchIndex.norm(dt.name));
        final DestTile browse = new DestTile();
        browse.name = "Parcourir…";
        browse.icon = "📂";
        browse.sub = "n'importe où";
        browse.action = () -> {
            d.dismiss();
            FolderPicker.show(this, new File(sourceDir != null ? sourceDir : "/storage/emulated/0"), "Choisir le dossier", cb::picked);
        };

        final Runnable fill = () -> {
            tiles.clear();
            String typed = q.getText().toString().trim();
            String n = SearchIndex.norm(typed);
            if (n.isEmpty()) {
                List<String> rec = recentDests();
                int r0 = 0;
                for (String p : rec) {
                    DestTile dt = byPath.get(p);
                    if (dt != null && r0 < 6) { tiles.add(dt); r0++; }
                }
                sec.setText(r0 > 0 ? "Récents, puis tous les dossiers" : "Tous les dossiers (les plus remplis d'abord)");
                for (DestTile dt : allTiles) if (!tiles.contains(dt) && tiles.size() < 300) tiles.add(dt);
            } else {
                boolean exact = false;
                for (int i = 0; i < allTiles.size() && tiles.size() < 120; i++) {
                    if (!norms.get(i).contains(n)) continue;
                    if (allTiles.get(i).name.equalsIgnoreCase(typed)) exact = true;
                    tiles.add(allTiles.get(i));
                }
                sec.setText(tiles.isEmpty() ? "Aucun dossier ne contient « " + typed + " »" : tiles.size() + " dossier(s)");
                if (!exact && FileUtil.isValidName(typed)) {
                    File base = new File(sourceDir != null ? sourceDir : android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES).getAbsolutePath());
                    if (byName && !allGallery && base.getParentFile() != null) base = base.getParentFile();
                    final File nf = new File(base, typed);
                    DestTile cr = new DestTile();
                    cr.name = "Créer « " + typed + " »";
                    cr.icon = "➕";
                    cr.sub = "nouveau dossier";
                    cr.action = () -> pick.picked(nf);
                    tiles.add(0, cr);
                }
            }
            tiles.add(browse);
            ad.notifyDataSetChanged();
            rv.scrollToPosition(0);
        };
        q.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence x, int a, int b, int c) {}
            public void onTextChanged(CharSequence x, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable x) { h.removeCallbacks(fill); h.postDelayed(fill, 200); }
        });
        d.setOnDismissListener(x -> h.removeCallbacks(fill));
        fill.run();
        d.setContentView(box);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            d.getWindow().setGravity(Gravity.BOTTOM);
            d.getWindow().setLayout(-1, -2);
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
    }

    private TextView destChip(String text, boolean existing, View.OnClickListener click) {
        TextView c = new TextView(this);
        c.setText(text);
        c.setTextSize(15);
        c.setSingleLine(true);
        c.setTextColor(existing ? 0xFF085041 : Ui.TEXT);
        c.setBackground(Ui.rect(this, existing ? 0xFFE1F5EE : 0xFF2C313B, 18));
        c.setPadding(dp(14), dp(8), dp(14), dp(8));
        c.setOnClickListener(click);
        return c;
    }

    private void destDialog(String title, final Row self, final DestCb cb) {
        if (self == null && moving) { toast("Un rangement est déjà en cours, patientez"); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(4), dp(16), 0);
        TextView expl = new TextView(this);
        expl.setText("Touchez un dossier : les captures iront dedans. Tapez un nom pour chercher ou créer un dossier.");
        expl.setTextColor(Ui.MUTED);
        expl.setTextSize(13);
        expl.setPadding(0, 0, 0, dp(4));
        box.addView(expl);
        final EditText q = new EditText(this);
        q.setSingleLine(true);
        q.setHint("🔍  Pseudo ou dossier…");
        q.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(q, new LinearLayout.LayoutParams(-1, -2));
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(this);
        sc.addView(list);
        box.addView(sc, new LinearLayout.LayoutParams(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.5f)));

        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setNegativeButton("Annuler", null)
                .create();
        final DestCb pick = dir -> {
            if (dir.getAbsolutePath().equals(sourceDir)) { toast("Choisissez un autre dossier que celui des captures"); return; }
            d.dismiss();
            cb.picked(dir);
        };
        // préparé une seule fois (et pas à chaque lettre)
        final List<Row> rowsSorted = new ArrayList<>();
        final List<String> rowNorm = new ArrayList<>();
        if (result != null) {
            rowsSorted.addAll(result.rows);
            Collections.sort(rowsSorted, (x, y) -> String.valueOf(x.label).compareToIgnoreCase(String.valueOf(y.label)));
            for (Row o : rowsSorted) rowNorm.add(SearchIndex.norm(o.label) + "\n" + SearchIndex.norm(new File(o.dest).getName()));
        }
        final List<MediaRepo.Album> albs = new ArrayList<>(MediaRepo.get().albums);
        final List<String> albNorm = new ArrayList<>();
        for (MediaRepo.Album al : albs) albNorm.add(SearchIndex.norm(al.name));
        final Runnable fill = () -> {
            list.removeAllViews();
            String typed = q.getText().toString().trim();
            String n = SearchIndex.norm(typed);
            Set<String> seen = new HashSet<>();
            if (self != null) seen.add(self.dest);
            seen.add(sourceDir);
            boolean exact = false;
            // nouveau dossier avec le nom tapé
            List<View> pseudos = new ArrayList<>(), folders = new ArrayList<>();
            for (int i = 0; i < rowsSorted.size() && pseudos.size() < 15; i++) {
                final Row o = rowsSorted.get(i);
                if (o == self || seen.contains(o.dest)) continue;
                String rn = rowNorm.get(i);
                if (!n.isEmpty() && !rn.contains(n)) continue;
                if (typed.equalsIgnoreCase(new File(o.dest).getName())) exact = true;
                seen.add(o.dest);
                pseudos.add(destRow(o.items.isEmpty() ? null : o.items.get(0), o.label,
                        o.items.size() + " capture(s) · fusionner", v -> pick.picked(new File(o.dest))));
            }
            for (int i = 0; i < albs.size() && folders.size() < 25; i++) {
                final MediaRepo.Album al = albs.get(i);
                String an = albNorm.get(i);
                if (!n.isEmpty() && !an.contains(n)) continue;
                if (seen.contains(al.path)) continue;
                if (typed.equalsIgnoreCase(al.name)) exact = true;
                seen.add(al.path);
                folders.add(destRow(al.cover(), al.name,
                        al.items.size() + " média(s) · dossier existant", v -> pick.picked(new File(al.path))));
            }
            if (self != null && typed.equalsIgnoreCase(new File(self.dest).getName())) exact = true;
            if (self != null && (n.isEmpty() || SearchIndex.norm(new File(self.dest).getName()).contains(n))) {
                list.addView(destHeader("Dossier prévu"));
                list.addView(destRow(self.items.isEmpty() ? null : self.items.get(0), "✓ " + new File(self.dest).getName(),
                        (self.existing ? "dossier existant" : "nouveau dossier") + " · garder celui-ci", v -> d.dismiss()));
            }
            if (!typed.isEmpty() && !exact && FileUtil.isValidName(typed)) {
                final File nf = new File(sourceDir, typed);
                list.addView(destRow(null, "➕ Créer le dossier « " + typed + " »", "et y ranger les captures", v -> pick.picked(nf)));
            }
            if (!pseudos.isEmpty()) { list.addView(destHeader("Pseudos détectés")); for (View v : pseudos) list.addView(v); }
            if (!folders.isEmpty()) { list.addView(destHeader("Dossiers de la galerie")); for (View v : folders) list.addView(v); }
            if (pseudos.isEmpty() && folders.isEmpty()) {
                TextView e = new TextView(this);
                e.setText(typed.isEmpty() ? "Aucun autre dossier" : "Aucun autre dossier ne contient « " + typed + " »");
                e.setPadding(dp(2), dp(10), 0, dp(6));
                e.setTextColor(Ui.MUTED);
                list.addView(e);
            }
            list.addView(destRow(null, "📂 Parcourir le stockage…", "choisir n'importe quel dossier", v -> {
                d.dismiss();
                File start = self != null && new File(self.dest).isDirectory() ? new File(self.dest).getParentFile() : new File(sourceDir);
                FolderPicker.show(this, start, "Choisir le dossier", dir -> {
                    if (dir.getAbsolutePath().equals(sourceDir)) { toast("Choisissez un autre dossier que celui des captures"); return; }
                    cb.picked(dir);
                });
            }));
        };
        q.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence x, int a, int b, int c) {}
            public void onTextChanged(CharSequence x, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable x) {
                h.removeCallbacks(fill);
                h.postDelayed(fill, 250);
            }
        });
        d.setOnDismissListener(di -> h.removeCallbacks(fill));
        fill.run();
        d.show();
    }

    private TextView destHeader(String s) {
        TextView t = new TextView(this);
        t.setText(s.toUpperCase(java.util.Locale.FRENCH));
        t.setTextColor(Ui.ACCENT);
        t.setTextSize(12);
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(dp(2), dp(12), 0, dp(4));
        return t;
    }

    private View destRow(MediaItem cover, String name, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        row.setOnClickListener(click);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(Ui.rect(this, Ui.CARD, 8));
        iv.setClipToOutline(true);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(44), dp(44));
        ip.setMargins(0, 0, dp(10), 0);
        if (cover != null) {
            thumbs.load(cover, iv);
            row.addView(iv, ip);
        } else {
            String icon = name.startsWith("➕") ? "➕" : name.startsWith("📂") ? "📂" : "📁";
            if (name.startsWith("➕") || name.startsWith("📂")) name = name.substring(name.indexOf(' ') + 1);
            TextView ic = new TextView(this);
            ic.setText(icon);
            ic.setTextSize(22);
            ic.setGravity(Gravity.CENTER);
            ic.setBackground(Ui.rect(this, Ui.CARD, 8));
            row.addView(ic, ip);
        }
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView a = new TextView(this);
        a.setText(name);
        a.setTextColor(Ui.TEXT);
        a.setTextSize(16);
        a.setSingleLine(true);
        a.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        txt.addView(a);
        TextView b = new TextView(this);
        b.setText(sub);
        b.setTextColor(Ui.MUTED);
        b.setTextSize(12);
        txt.addView(b);
        row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    // ------------------------------------------------------------------ rangement

    private void confirmMoveAll() {
        if (result == null) return;
        final List<Row> work = new ArrayList<>();
        int n = 0;
        StringBuilder sb = new StringBuilder();
        int toChoose = 0;
        for (Row r : result.rows) {
            if (hidden(r) || unchecked.contains(r.dest)) continue;
            if (needsChoice(r)) { toChoose++; continue; }   // sans dossier : rien n'est créé tout seul
            work.add(r);
            n += r.items.size();
            if (sb.length() < 1500) sb.append("• ").append(r.items.size()).append("  →  ").append(r.label).append('\n');
        }
        if (work.isEmpty()) {
            if (toChoose > 0) toast(toChoose + " pseudo(s) sans dossier : touchez « Choisir… » sur chaque carte");
            return;
        }
        if (toChoose > 0) sb.append("\n").append(toChoose).append(" pseudo(s) sans dossier existant ne bougent pas : choisissez d'abord leur dossier (« Choisir… »).");
        new AlertDialog.Builder(this)
                .setTitle("Ranger " + n + (n > 1 ? " captures ?" : " capture ?"))
                .setMessage(sb.toString())
                .setPositiveButton("Ranger", (d, w) -> doMove(work))
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** Une erreur pendant un rangement ne ferme plus l'appli : message, état remis à zéro, liste recalculée. */
    private Runnable safe(final Runnable body) {
        return () -> {
            try {
                body.run();
            } catch (Throwable t) {
                try { CrashLog.note("Trier par pseudo : " + android.util.Log.getStackTraceString(t)); } catch (Throwable ignored) { }
                h.post(() -> {
                    moving = false;
                    progress.setIndeterminate(false);
                    progress.setVisibility(View.GONE);
                    toast("Erreur pendant le rangement (" + t.getClass().getSimpleName() + "). Rien n'est supprimé ; la liste est recalculée.");
                    MediaRepo.get().dirty = true;
                    compute();
                });
            }
        };
    }

    /** Copie des lignes à ranger (la liste affichée peut changer pendant le déplacement). */
    private static List<Row> copyRows(List<Row> in) {
        List<Row> out = new ArrayList<>();
        for (Row r : in) {
            Row c = new Row();
            c.dest = r.dest;
            c.label = r.label;
            c.existing = r.existing;
            c.chosen = r.chosen;
            c.once = r.once;
            c.items.addAll(r.items);
            c.keys.addAll(r.keys);
            c.pseudoOf.putAll(r.pseudoOf);
            out.add(c);
        }
        return out;
    }

    private void doMove(final List<Row> work0) {
        if (moving) { toast("Un rangement est déjà en cours, patientez"); return; }
        final List<Row> work = copyRows(work0);   // copie AVANT de retirer les cartes de l'écran
        moving = true;
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(true);
        // les cartes rangées disparaissent tout de suite (le déplacement continue en arrière-plan)
        if (result != null) {
            final Set<MediaItem> going = new HashSet<>();
            for (Row r : work) going.addAll(r.items);
            for (java.util.Iterator<Row> it = result.rows.iterator(); it.hasNext(); ) {
                Row r = it.next();
                r.items.removeAll(going);
                if (r.items.isEmpty()) it.remove();
            }
            result.unknown.removeAll(going);
            showResults();
        }
        statusView.setText("Rangement…");
        final android.content.Context app = getApplicationContext();
        final boolean renum = getSharedPreferences("galerie", MODE_PRIVATE).getBoolean("ss_renum", true);
        final List<String> knownWords = KeywordRename.words(this);
        new Thread(safe(() -> {
            final List<MediaItem> moved = new ArrayList<>();
            final List<String> oldPaths = new ArrayList<>();
            final List<String> newPaths = new ArrayList<>();
            int failed = 0;
            final List<MediaItem> gone = new ArrayList<>();
            final List<String> why = new ArrayList<>();
            for (Row r : work) {
                File dest = new File(r.dest);
                if (!dest.isDirectory() && !dest.mkdirs()) {
                    failed += r.items.size();
                    why.add("Impossible de créer le dossier « " + dest.getAbsolutePath() + " »"
                            + (dest.getParentFile() != null && !dest.getParentFile().canWrite() ? " (Android refuse d'écrire dans " + dest.getParentFile().getName() + ")" : ""));
                    continue;
                }
                // « pseudo (00001) » : on continue après le plus grand numéro déjà dans le dossier, du plus ancien au plus récent
                Map<String, int[]> nextBy = new HashMap<>();   // un compteur par pseudo (dossier « Once » : plusieurs pseudos)
                List<MediaItem> ordered = new ArrayList<>(r.items);
                if (renum) Collections.sort(ordered, (a, b) -> Long.compare(a.date, b.date));
                for (MediaItem m : ordered) {
                    File src = new File(m.path);
                    if (!src.exists()) { gone.add(m); continue; }
                    String pseudo = r.pseudoOf.containsKey(m) ? r.pseudoOf.get(m) : dest.getName();
                    boolean sameDir = dest.equals(src.getParentFile());
                    // déjà dans le bon dossier et (renommage coupé, ou déjà « pseudo (00001) ») : rien à faire
                    if (sameDir && (!renum || PseudoRename.isFormatted(src.getName(), pseudo))) continue;
                    int[] next = nextBy.get(pseudo.toLowerCase(java.util.Locale.ROOT));
                    if (next == null) {
                        next = new int[]{ renum ? PseudoRename.maxNumber(dest, pseudo) : 0 };
                        nextBy.put(pseudo.toLowerCase(java.util.Locale.ROOT), next);
                    }
                    File dst = renum ? PseudoRename.nextFree(dest, pseudo, PseudoRename.keywordSuffix(src.getName(), knownWords),
                                    PseudoRename.ext(src.getName()), next)
                            : FileUtil.uniqueFile(dest, src.getName());
                    if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst)) {
                        moved.add(m);
                        oldPaths.add(m.path);
                        newPaths.add(dst.getAbsolutePath());
                    } else {
                        failed++;
                        if (why.size() < 3) why.add("Refusé : " + src.getName() + " → " + dest.getName()
                                + (!src.canRead() ? " (fichier illisible)" : !dest.canWrite() ? " (dossier non modifiable)" : ""));
                    }
                }
            }
            final List<String> usedDests = new ArrayList<>();
            for (Row r : work) if (!usedDests.contains(r.dest)) usedDests.add(r.dest);
            h.post(() -> { for (int k = usedDests.size() - 1; k >= 0; k--) pushRecentDest(usedDests.get(k)); });
            for (Row r : work) {
                if (r.items.isEmpty()) continue;
                MediaRepo.markRecentDest(app, r.dest);
                File d = new File(r.dest);
                if (d.isDirectory()) d.setLastModified(System.currentTimeMillis());
            }
            final int fFailed = failed;
            h.post(() -> {
                MediaRepo repo = MediaRepo.get();
                for (int i = 0; i < moved.size(); i++) repo.moved(moved.get(i), newPaths.get(i));
                if (!gone.isEmpty()) repo.removed(this, gone);
                repo.rebuildAlbums(this);
                List<String> touched = new ArrayList<>(oldPaths);
                touched.addAll(newPaths);
                MediaRepo.scan(this, touched);
                repo.dirty = true;
                moving = false;
                progress.setIndeterminate(false);
                progress.setVisibility(View.GONE);
                String where = work.size() == 1 ? " dans « " + work.get(0).label + " »" : "";
                toast(moved.size() + (moved.size() > 1 ? " médias rangés" : " média rangé") + where);
                if (fFailed > 0 || !gone.isEmpty()) {
                    StringBuilder msg = new StringBuilder();
                    if (!gone.isEmpty()) msg.append(gone.size()).append(gone.size() > 1 ? " fichiers n'existaient plus" : " fichier n'existait plus")
                            .append(" à cet endroit (déjà déplacés, renommés ou supprimés ailleurs). Ils ont été retirés de la liste.\n\n");
                    if (fFailed > 0) {
                        msg.append(fFailed).append(" déplacement(s) refusé(s) :\n");
                        for (String w : why) msg.append("• ").append(w).append('\n');
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("Rangement incomplet")
                            .setMessage(msg.toString().trim())
                            .setPositiveButton("OK", null)
                            .show();
                    compute();   // quelque chose n'a pas bougé : liste recalculée pour rester juste
                } else {
                    computedVersion = MediaRepo.get().version;   // liste déjà à jour : pas de recalcul au retour
                    remember();
                    showResults();
                }
            });
            // index et historique mis à jour APRÈS l'affichage (plus d'attente à l'écran)
            ScreenSort.renameInCache(app, oldPaths, newPaths);
            if (!oldPaths.isEmpty()) ScreenSort.saveLastMove(app, oldPaths, newPaths);
            h.post(() -> { if (!moving && !isFinishing()) showResults(); });   // bouton « Annuler » à jour
        }), "rangement").start();
    }

    /** Annule le dernier rangement : chaque capture revient à son emplacement d'origine. */
    private void undoLast() {
        if (moving || isRunning()) return;
        final List<String[]> pairs = ScreenSort.loadLastMove(this);
        if (pairs.isEmpty()) { toast("Rien à annuler"); return; }
        new AlertDialog.Builder(this)
                .setTitle("Annuler le dernier rangement ?")
                .setMessage(pairs.size() + (pairs.size() > 1 ? " captures seront remises" : " capture sera remise")
                        + " à leur emplacement d'origine.")
                .setPositiveButton("Annuler le rangement", (d, w) -> doUndo(pairs))
                .setNegativeButton("Non", null)
                .show();
    }

    /** Remet TOUS les fichiers rangés (depuis le début) à leur endroit et leur nom d'origine. */
    private void undoAll() {
        if (moving || isRunning()) return;
        Map<String, String> j = ScreenSort.loadJournal(this);
        final List<String[]> pairs = new ArrayList<>();
        for (Map.Entry<String, String> e : j.entrySet()) pairs.add(new String[]{e.getValue(), e.getKey()});  // [origine, actuel]
        if (pairs.isEmpty()) { toast("Rien à remettre"); return; }
        new AlertDialog.Builder(this)
                .setTitle("Tout remettre comme avant ?")
                .setMessage(pairs.size() + (pairs.size() > 1 ? " fichiers retournent" : " fichier retourne")
                        + " à leur dossier et leur nom d'origine (avant tous les rangements). Rien n'est supprimé.")
                .setPositiveButton("Tout remettre", (d, w) -> doUndo(pairs, true))
                .setNegativeButton("Non", null)
                .show();
    }

    private void doUndo(final List<String[]> pairs) { doUndo(pairs, false); }

    private void doUndo(final List<String[]> pairs, final boolean all) {
        moving = true;
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(true);
        statusView.setText("Annulation…");
        final android.content.Context app = getApplicationContext();
        new Thread(safe(() -> {
            final List<String> fromNew = new ArrayList<>();
            final List<String> toOld = new ArrayList<>();
            int failed = 0;
            for (String[] p : pairs) {
                File now = new File(p[1]);
                if (!now.exists()) { failed++; continue; }
                File back = new File(p[0]);
                File parent = back.getParentFile();
                if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) { failed++; continue; }
                File dst = FileUtil.uniqueFile(parent, back.getName());
                if (now.renameTo(dst) || FileUtil.copyThenDelete(now, dst)) {
                    fromNew.add(p[1]);
                    toOld.add(dst.getAbsolutePath());
                } else failed++;
            }
            ScreenSort.renameInCache(app, fromNew, toOld);
            ScreenSort.clearLastMove(app);
            if (all && failed == 0) ScreenSort.clearJournal(app);
            final int fFailed = failed;
            h.post(() -> {
                MediaRepo repo = MediaRepo.get();
                Map<String, String> back = new HashMap<>();
                for (int i = 0; i < fromNew.size(); i++) back.put(fromNew.get(i), toOld.get(i));
                List<MediaItem> hit = new ArrayList<>();
                for (MediaItem m : repo.all) if (back.containsKey(m.path)) hit.add(m);
                for (MediaItem m : hit) repo.moved(m, back.get(m.path));
                repo.rebuildAlbums(this);
                List<String> touched = new ArrayList<>(fromNew);
                touched.addAll(toOld);
                MediaRepo.scan(this, touched);
                repo.dirty = true;
                moving = false;
                progress.setIndeterminate(false);
                progress.setVisibility(View.GONE);
                toast("Rangement annulé · " + fromNew.size() + " capture(s)"
                        + (fFailed > 0 ? " · " + fFailed + " impossible(s)" : ""));
                compute();
            });
        }), "annulation").start();
    }
}
