package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Tri automatique des captures d'écran par pseudo (le pseudo est deviné sur chaque image). */
public class ScreenSortActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());

    private TextView sourceView, statusView;
    private ProgressBar progress;
    private Button analyzeBtn, cancelBtn, moveBtn, singlesBtn;
    private LinearLayout resultBox;
    private String sourceDir;
    private boolean moving = false;
    private boolean includeSingles = false;
    private final Set<String> unchecked = new HashSet<>();
    private List<ScreenSort.Group> groups = new ArrayList<>();
    private int shownForDone = -1;
    /** Dossiers déjà présents dans la galerie : nom simplifié -> chemin. */
    private final Map<String, String> existingDirs = new HashMap<>();

    private int dp(int v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashLog.start(this);
        getWindow().setStatusBarColor(Ui.BAR);
        getWindow().setNavigationBarColor(Ui.BG);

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
        col.setPadding(dp(12), dp(12), dp(12), dp(24));

        col.addView(card("L'appli lit chaque capture (sur le téléphone, sans Internet) et devine le pseudo affiché en haut "
                + "(ou en bas pour les vidéos). Les pseudos identiques ou à une lettre près sont regroupés, un dossier par pseudo. "
                + "Vous pouvez faire autre chose pendant l'analyse : elle continue, avec une notification. Rien ne bouge avant votre confirmation."), lp());

        col.addView(sectionTitle("Dossier à analyser"), lp());
        sourceDir = getSharedPreferences("galerie", MODE_PRIVATE).getString("ss_source", null);
        sourceView = new TextView(this);
        sourceView.setTextColor(Ui.TEXT);
        sourceView.setTextSize(15);
        sourceView.setPadding(dp(14), dp(12), dp(14), dp(12));
        sourceView.setBackground(Ui.rect(this, Ui.CARD, 12));
        sourceView.setOnClickListener(v -> chooseSource());
        col.addView(sourceView, lp());
        updateSourceLabel();

        col.addView(sectionTitle("Analyse"), lp());
        analyzeBtn = button("Analyser les captures", true);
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
        batt.setText("L'analyse s'arrête quand vous quittez ? Touchez ici → batterie « Pas de restrictions »");
        batt.setTextColor(Ui.ACCENT);
        batt.setTextSize(13);
        batt.setPadding(dp(4), dp(6), dp(4), dp(6));
        batt.setOnClickListener(v -> openBatterySettings());
        col.addView(batt, lp());

        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(resultBox, lp());
        singlesBtn = button("", false);
        singlesBtn.setVisibility(View.GONE);
        singlesBtn.setOnClickListener(v -> {
            includeSingles = !includeSingles;
            showResults();
        });
        col.addView(singlesBtn, lp(44));
        moveBtn = button("Ranger", true);
        moveBtn.setVisibility(View.GONE);
        moveBtn.setOnClickListener(v -> confirmMove());
        col.addView(moveBtn, lp(48));

        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ScreenSortService.listener = () -> h.post(this::render);
        shownForDone = -1;
        render();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ScreenSortService.listener = null;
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

    private TextView card(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Ui.MUTED);
        t.setTextSize(13);
        t.setLineSpacing(0, 1.1f);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setBackground(Ui.rect(this, Ui.CARD, 12));
        return t;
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

    // ------------------------------------------------------------------ dossier analysé

    private void updateSourceLabel() {
        if (sourceDir == null) {
            sourceView.setText("Aucun dossier choisi\n(toucher pour choisir le dossier de vos captures)");
        } else {
            File d = new File(sourceDir);
            File pd = d.getParentFile();
            sourceView.setText("📁 " + (pd != null ? pd.getName() + "/" : "") + d.getName() + "\n(toucher pour changer)");
        }
    }

    private void chooseSource() {
        if (isRunning() || moving) return;
        File start = sourceDir != null ? new File(sourceDir).getParentFile()
                : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        FolderPicker.show(this, start, "Dossier à analyser", dest -> {
            sourceDir = dest.getAbsolutePath();
            getSharedPreferences("galerie", MODE_PRIVATE).edit().putString("ss_source", sourceDir).apply();
            updateSourceLabel();
            ScreenSortService.state = null;
            render();
        });
    }

    // ------------------------------------------------------------------ analyse

    private static boolean isRunning() {
        ScreenSortService.State st = ScreenSortService.state;
        return st != null && st.running;
    }

    private void analyze() {
        if (isRunning() || moving) return;
        if (sourceDir == null) {
            Toast.makeText(this, "Choisissez d'abord le dossier de vos captures", Toast.LENGTH_SHORT).show();
            chooseSource();
            return;
        }
        if (!MediaRepo.get().loaded) {
            Toast.makeText(this, "La galerie n'est pas encore chargée, réessayez dans un instant", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
        }
        if (askBatteryOnce()) return;
        final List<MediaItem> items = new ArrayList<>();
        for (MediaItem m : MediaRepo.get().all) {
            if (!m.video && m.path.startsWith(sourceDir + "/")) items.add(m);
        }
        if (items.isEmpty()) {
            statusView.setText("Aucune image dans ce dossier. Touchez le dossier ci-dessus pour en choisir un autre.");
            return;
        }
        ScreenSortService.pendingItems = items;
        unchecked.clear();
        includeSingles = false;
        groups = new ArrayList<>();
        try {
            ScreenSortService.start(this, sourceDir);
        } catch (Throwable t) {
            Toast.makeText(this, "Impossible de lancer l'analyse", Toast.LENGTH_LONG).show();
        }
        h.postDelayed(this::render, 300);
    }

    /**
     * Les téléphones (Xiaomi surtout) gèlent les applis quittées pour économiser la batterie.
     * Renvoie true si une fenêtre a été affichée (l'analyse sera lancée depuis la fenêtre).
     */
    private boolean askBatteryOnce() {
        if (Build.VERSION.SDK_INT < 23) return false;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return false;
        final android.content.SharedPreferences sp = getSharedPreferences("galerie", MODE_PRIVATE);
        if (sp.getBoolean("ss_battery_asked", false)) return false;
        sp.edit().putBoolean("ss_battery_asked", true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Continuer en arrière-plan")
                .setMessage("Pour que l'analyse continue quand vous quittez l'appli, autorisez Galerie à fonctionner sans restriction de batterie.\n\n"
                        + "Sur Xiaomi : Économiseur de batterie → « Pas de restrictions ».")
                .setPositiveButton("Autoriser", (d, w) -> openBatterySettings())
                .setNegativeButton("Lancer quand même", (d, w) -> analyze())
                .show();
        return true;
    }

    private void openBatterySettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:" + getPackageName()));
            startActivity(i);
            return;
        } catch (Throwable ignored) { }
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) { }
    }

    /** Met l'écran à jour d'après l'état de l'analyse (appelé souvent pendant la lecture). */
    private void render() {
        ScreenSortService.State st = ScreenSortService.state;
        boolean running = st != null && st.running;
        analyzeBtn.setEnabled(!running && !moving);
        analyzeBtn.setAlpha(running || moving ? 0.5f : 1f);
        cancelBtn.setVisibility(running ? View.VISIBLE : View.GONE);
        progress.setVisibility(running ? View.VISIBLE : View.GONE);
        if (moving) return;
        if (st == null) {
            statusView.setText("");
            resultBox.removeAllViews();
            moveBtn.setVisibility(View.GONE);
            singlesBtn.setVisibility(View.GONE);
            return;
        }
        if (running) {
            progress.setMax(Math.max(1, st.total));
            progress.setProgress(st.done);
            statusView.setText("Lecture des captures… " + st.done + " / " + st.total
                    + "  ·  " + st.found.size() + " avec un pseudo\nVous pouvez quitter cet écran, l'analyse continue.");
            resultBox.removeAllViews();
            moveBtn.setVisibility(View.GONE);
            singlesBtn.setVisibility(View.GONE);
            return;
        }
        if (st.finished && shownForDone != st.done) {
            shownForDone = st.done;
            Map<MediaItem, String> copy;
            synchronized (st.found) { copy = new HashMap<>(st.found); }
            groups = ScreenSort.group(copy);
            buildExistingDirs();
            final List<ScreenSort.Group> ordered = new ArrayList<>();
            for (ScreenSort.Group g : groups) if (existingFor(g) != null) ordered.add(g);
            for (ScreenSort.Group g : groups) if (existingFor(g) == null) ordered.add(g);
            groups = ordered;
            showResults();
        }
    }

    private void buildExistingDirs() {
        existingDirs.clear();
        for (MediaRepo.Album a : MediaRepo.get().albums) {
            if (a.path.equals(sourceDir)) continue;
            String k = ScreenSort.fold(a.name);
            String prev = existingDirs.get(k);
            // à nom égal, on préfère un dossier rangé dans le dossier analysé
            if (prev == null || (!prev.startsWith(sourceDir + "/") && a.path.startsWith(sourceDir + "/"))) existingDirs.put(k, a.path);
        }
    }

    /** Dossier existant qui porte ce pseudo (même nom, ou à une lettre près pour les noms longs), sinon null. */
    private String existingFor(ScreenSort.Group g) {
        String k = ScreenSort.fold(g.name);
        String exact = existingDirs.get(k);
        if (exact != null) return exact;
        int maxD = k.length() >= 10 ? 2 : k.length() >= 6 ? 1 : 0;
        if (maxD == 0) return null;
        for (Map.Entry<String, String> e : existingDirs.entrySet()) {
            String n = e.getKey();
            if (Math.abs(n.length() - k.length()) <= maxD && ScreenSort.distance(n, k) <= maxD) return e.getValue();
        }
        return null;
    }

    /** Un pseudo vu une seule fois est masqué, sauf s'il a déjà son dossier. */
    private boolean hiddenSingle(ScreenSort.Group g) {
        return g.items.size() < 2 && !includeSingles && existingFor(g) == null;
    }

    private File destFor(ScreenSort.Group g) {
        String ex = existingFor(g);
        return ex != null ? new File(ex) : new File(sourceDir, g.name);
    }

    private void showResults() {
        ScreenSortService.State st = ScreenSortService.state;
        if (st == null) return;
        resultBox.removeAllViews();
        int toMove = 0, singles = 0, already = 0, shownGroups = 0;
        for (final ScreenSort.Group g : groups) {
            if (g.items.size() < 2 && existingFor(g) == null) { singles++; if (!includeSingles) continue; }
            File dest = destFor(g);
            int movable = 0;
            for (MediaItem m : g.items) {
                File p = new File(m.path).getParentFile();
                if (p != null && p.equals(dest)) already++; else movable++;
            }
            if (movable == 0) continue;
            shownGroups++;
            final boolean on = !unchecked.contains(g.name);
            if (on) toMove += movable;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.rect(this, Ui.CARD, 12));
            TextView box = new TextView(this);
            box.setText(on ? "☑" : "☐");
            box.setTextSize(24);
            box.setTextColor(on ? Ui.ACCENT : Ui.MUTED);
            box.setGravity(Gravity.CENTER);
            box.setOnClickListener(v -> {
                if (on) unchecked.add(g.name); else unchecked.remove(g.name);
                showResults();
            });
            row.addView(box, new LinearLayout.LayoutParams(dp(52), dp(56)));
            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.setPadding(0, dp(8), dp(12), dp(8));
            TextView a = new TextView(this);
            a.setText(g.name + "  ·  " + movable + (movable > 1 ? " captures" : " capture"));
            a.setTextColor(on ? Ui.TEXT : Ui.MUTED);
            a.setTextSize(16);
            a.setTypeface(null, Typeface.BOLD);
            txt.addView(a);
            TextView b = new TextView(this);
            final String ex = existingFor(g);
            if (ex != null) {
                b.setText("→ dossier existant « " + new File(ex).getName() + " » · toucher pour vérifier");
                b.setTextColor(0xFF6FD08C);
            } else {
                b.setText("→ nouveau dossier · toucher pour vérifier");
                b.setTextColor(Ui.MUTED);
            }
            b.setTextSize(12);
            txt.addView(b);
            txt.setOnClickListener(v -> openViewer(g));
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            Button one = button("Ranger", true);
            one.setTextSize(13);
            one.setPadding(dp(12), 0, dp(12), 0);
            one.setMinWidth(0);
            one.setMinimumWidth(0);
            one.setOnClickListener(v -> moveOne(g));
            LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-2, dp(38));
            op.setMargins(0, 0, dp(10), 0);
            row.addView(one, op);
            resultBox.addView(row, lp());
        }

        StringBuilder sb = new StringBuilder();
        sb.append(st.cancelled ? "Analyse arrêtée. " : "Analyse terminée. ");
        sb.append(st.done).append(" captures lues : ").append(st.found.size()).append(" avec un pseudo");
        if (st.none > 0) sb.append(", ").append(st.none).append(" sans pseudo trouvé");
        if (st.unread > 0) sb.append(", ").append(st.unread).append(" illisibles");
        sb.append('.');
        if (already > 0) sb.append(" ").append(already).append(" déjà dans le bon dossier.");
        if (shownGroups == 0) sb.append("\nRien à ranger.");
        else sb.append("\nRangez dossier par dossier avec « Ranger », ou tout ce qui est coché avec le bouton du bas.");
        statusView.setText(sb.toString());

        if (singles > 0) {
            singlesBtn.setText(includeSingles ? "Masquer les pseudos vus une seule fois, sans dossier (" + singles + ")"
                    : "Afficher aussi les pseudos vus une seule fois, sans dossier (" + singles + ")");
            singlesBtn.setVisibility(View.VISIBLE);
        } else {
            singlesBtn.setVisibility(View.GONE);
        }
        if (toMove > 0) {
            moveBtn.setText("Tout ranger (cochés) · " + toMove + (toMove > 1 ? " captures" : " capture"));
            moveBtn.setVisibility(View.VISIBLE);
        } else {
            moveBtn.setVisibility(View.GONE);
        }
    }

    private void openViewer(ScreenSort.Group g) {
        ArrayList<String> paths = new ArrayList<>();
        for (MediaItem m : g.items) if (new File(m.path).exists()) paths.add(m.path);
        if (paths.isEmpty()) return;
        ViewerActivity.sPaths = paths;
        Intent it = new Intent(this, ViewerActivity.class);
        it.putExtra("index", 0);
        it.putExtra("random", false);
        startActivity(it);
    }

    // ------------------------------------------------------------------ rangement

    /** Groupes cochés -> {dossier, captures à déplacer} */
    private List<Object[]> selectedWork() {
        List<Object[]> work = new ArrayList<>();
        for (ScreenSort.Group g : groups) {
            if (hiddenSingle(g)) continue;
            if (unchecked.contains(g.name)) continue;
            File dest = destFor(g);
            List<MediaItem> l = new ArrayList<>();
            for (MediaItem m : g.items) {
                File p = new File(m.path).getParentFile();
                if (p == null || !p.equals(dest)) l.add(m);
            }
            if (!l.isEmpty()) work.add(new Object[]{dest, l});
        }
        return work;
    }

    @SuppressWarnings("unchecked")
    private void confirmMove() {
        final List<Object[]> work = selectedWork();
        if (work.isEmpty()) return;
        int n = 0;
        StringBuilder sb = new StringBuilder();
        for (Object[] w : work) {
            List<MediaItem> l = (List<MediaItem>) w[1];
            n += l.size();
            if (sb.length() < 1500) sb.append("• ").append(l.size()).append("  →  ").append(((File) w[0]).getName()).append('\n');
        }
        new AlertDialog.Builder(this)
                .setTitle("Ranger " + n + (n > 1 ? " captures ?" : " capture ?"))
                .setMessage("Un dossier par pseudo, dans « " + new File(sourceDir).getName() + " » :\n\n" + sb)
                .setPositiveButton("Ranger", (d, w) -> doMove(work))
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** Range un seul pseudo ; les autres restent dans la liste. */
    private void moveOne(ScreenSort.Group g) {
        if (moving) return;
        File dest = destFor(g);
        List<MediaItem> l = new ArrayList<>();
        for (MediaItem m : g.items) {
            File p = new File(m.path).getParentFile();
            if (p == null || !p.equals(dest)) l.add(m);
        }
        if (l.isEmpty()) return;
        List<Object[]> work = new ArrayList<>();
        work.add(new Object[]{dest, l});
        doMove(work, g);
    }

    private void doMove(final List<Object[]> work) {
        doMove(work, null);
    }

    @SuppressWarnings("unchecked")
    private void doMove(final List<Object[]> work, final ScreenSort.Group single) {
        if (moving) return;
        moving = true;
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(true);
        statusView.setText("Rangement…");
        moveBtn.setVisibility(View.GONE);
        singlesBtn.setVisibility(View.GONE);
        resultBox.removeAllViews();
        new Thread(() -> {
            final List<MediaItem> moved = new ArrayList<>();
            final List<String> oldPaths = new ArrayList<>();
            final List<String> newPaths = new ArrayList<>();
            int failed = 0;
            for (Object[] w : work) {
                File dest = (File) w[0];
                List<MediaItem> l = (List<MediaItem>) w[1];
                if (!dest.isDirectory() && !dest.mkdirs()) { failed += l.size(); continue; }
                for (MediaItem m : l) {
                    File src = new File(m.path);
                    if (!src.exists()) { failed++; continue; }
                    File dst = FileUtil.uniqueFile(dest, src.getName());
                    if (src.renameTo(dst) || FileUtil.copyThenDelete(src, dst)) {
                        moved.add(m);
                        oldPaths.add(m.path);
                        newPaths.add(dst.getAbsolutePath());
                    } else {
                        failed++;
                    }
                }
            }
            ScreenSort.renameInCache(getApplicationContext(), oldPaths, newPaths);
            final int fFailed = failed;
            h.post(() -> {
                MediaRepo repo = MediaRepo.get();
                for (int i = 0; i < moved.size(); i++) repo.moved(moved.get(i), newPaths.get(i));
                repo.rebuildAlbums(this);
                List<String> touched = new ArrayList<>(oldPaths);
                touched.addAll(newPaths);
                MediaRepo.scan(this, touched);
                repo.dirty = true;
                moving = false;
                progress.setIndeterminate(false);
                String msg = moved.size() + (moved.size() > 1 ? " captures rangées" : " capture rangée")
                        + (fFailed > 0 ? " · " + fFailed + " impossible(s) à déplacer" : "");
                if (single != null) {
                    progress.setVisibility(View.GONE);
                    groups.remove(single);
                    showResults();
                    Toast.makeText(this, msg + " dans « " + single.name + " »", Toast.LENGTH_SHORT).show();
                    return;
                }
                ScreenSortService.state = null;
                groups = new ArrayList<>();
                render();
                statusView.setText(moved.size() + (moved.size() > 1 ? " captures rangées" : " capture rangée")
                        + (fFailed > 0 ? " · " + fFailed + " impossible(s) à déplacer" : "") + ".");
            });
        }, "rangement").start();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        shownForDone = -1;
        render();
    }
}
