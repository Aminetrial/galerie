package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tri des captures d'écran par pseudo : l'utilisateur associe des pseudos à des dossiers, puis lance l'analyse. */
public class ScreenSortActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private final List<ScreenSort.Rule> rules = new ArrayList<>();
    private LinearLayout ruleBox, resultBox;
    private TextView statusView;
    private ProgressBar progress;
    private Button analyzeBtn, cancelBtn, moveBtn;
    private volatile boolean cancel = false;
    private TextView sourceView;
    private String sourceDir; // null = automatique (dossiers « Screenshots » / « Capture »)
    private boolean busy = false;
    /** dossier -> captures à y ranger (résultat de la dernière analyse) */
    private final Map<String, List<MediaItem>> plan = new LinkedHashMap<>();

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
        top.addView(Ui.iconButton(this, R.drawable.ic_back, v -> onBackPressed()), new LinearLayout.LayoutParams(dp(48), dp(56)));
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

        TextView info = card("L'appli lit le texte de chaque capture d'écran (sur le téléphone, sans Internet). "
                + "Si un de vos pseudos y apparaît en entier, la capture est rangée dans le dossier associé, après votre confirmation. "
                + "Seules les images du dossier à analyser sont concernées.");
        col.addView(info, lp());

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

        col.addView(sectionTitle("Pseudos et dossiers"), lp());
        ruleBox = new LinearLayout(this);
        ruleBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(ruleBox, lp());
        Button add = button("+ Ajouter un pseudo", false);
        add.setOnClickListener(v -> askPseudo());
        col.addView(add, lp(48));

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
        cancelBtn.setOnClickListener(v -> cancel = true);
        col.addView(cancelBtn, lp(44));

        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(resultBox, lp());
        moveBtn = button("Déplacer", true);
        moveBtn.setVisibility(View.GONE);
        moveBtn.setOnClickListener(v -> movePlan());
        col.addView(moveBtn, lp(48));

        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        rules.addAll(ScreenSort.loadRules(this));
        refreshRules();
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

    private void updateSourceLabel() {
        if (sourceDir == null) {
            sourceView.setText("Automatique : dossiers « Screenshots » / « Capture »\n(toucher pour choisir un autre dossier)");
        } else {
            File d = new File(sourceDir);
            File pd = d.getParentFile();
            sourceView.setText("📁 " + (pd != null ? pd.getName() + "/" : "") + d.getName() + "\n(toucher pour changer)");
        }
    }

    private void saveSource(String dir) {
        sourceDir = dir;
        android.content.SharedPreferences.Editor e = getSharedPreferences("galerie", MODE_PRIVATE).edit();
        if (dir == null) e.remove("ss_source"); else e.putString("ss_source", dir);
        e.apply();
        updateSourceLabel();
        clearResults();
    }

    private void chooseSource() {
        if (busy) return;
        new AlertDialog.Builder(this)
                .setTitle("Dossier à analyser")
                .setItems(new String[]{"Choisir un dossier…", "Automatique (Screenshots / Capture)"}, (d, which) -> {
                    if (which == 1) { saveSource(null); return; }
                    File start = sourceDir != null ? new File(sourceDir).getParentFile() : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
                    FolderPicker.show(this, start, "Dossier à analyser", dest -> saveSource(dest.getAbsolutePath()));
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    // ------------------------------------------------------------------ pseudos

    private void refreshRules() {
        ruleBox.removeAllViews();
        if (rules.isEmpty()) {
            ruleBox.addView(card("Aucun pseudo pour l'instant. Ajoutez-en un, puis choisissez le dossier où ranger ses captures."), lp());
            return;
        }
        for (final ScreenSort.Rule r : rules) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(6), dp(4), dp(6));
            row.setBackground(Ui.rect(this, Ui.CARD, 12));
            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            TextView a = new TextView(this);
            a.setText(r.pseudo);
            a.setTextColor(Ui.TEXT);
            a.setTextSize(16);
            a.setTypeface(null, Typeface.BOLD);
            txt.addView(a);
            TextView b = new TextView(this);
            File d = new File(r.dir);
            File pd = d.getParentFile();
            b.setText("→ " + (pd != null ? pd.getName() + "/" : "") + d.getName());
            b.setTextColor(Ui.MUTED);
            b.setTextSize(13);
            txt.addView(b);
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(Ui.iconButton(this, R.drawable.ic_close, v -> {
                rules.remove(r);
                ScreenSort.saveRules(this, rules);
                refreshRules();
                clearResults();
            }), new LinearLayout.LayoutParams(dp(48), dp(48)));
            ruleBox.addView(row, lp());
        }
    }

    private void askPseudo() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("Pseudo exact, tel qu'il s'affiche");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = dp(20);
        FrameLayoutHolder holder = new FrameLayoutHolder(et, pad);
        new AlertDialog.Builder(this)
                .setTitle("Nouveau pseudo")
                .setView(holder.view)
                .setPositiveButton("Choisir le dossier", (d, w) -> {
                    final String p = et.getText().toString().trim();
                    if (p.length() < 2) {
                        Toast.makeText(this, "Pseudo trop court", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    for (ScreenSort.Rule r : rules) {
                        if (r.folded.equals(ScreenSort.fold(p))) {
                            Toast.makeText(this, "Ce pseudo existe déjà", Toast.LENGTH_SHORT).show();
                            return;
                        }
                    }
                    File start = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
                    FolderPicker.show(this, start, "Dossier pour « " + p + " »", dest -> {
                        rules.add(new ScreenSort.Rule(p, dest.getAbsolutePath()));
                        ScreenSort.saveRules(this, rules);
                        refreshRules();
                        clearResults();
                    });
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** Petit conteneur pour donner des marges au champ de texte d'une boîte de dialogue. */
    private static final class FrameLayoutHolder {
        final View view;

        FrameLayoutHolder(EditText et, int pad) {
            LinearLayout l = new LinearLayout(et.getContext());
            l.setPadding(pad, pad / 2, pad, 0);
            l.addView(et, new LinearLayout.LayoutParams(-1, -2));
            view = l;
        }
    }

    // ------------------------------------------------------------------ analyse

    private void clearResults() {
        plan.clear();
        resultBox.removeAllViews();
        moveBtn.setVisibility(View.GONE);
        statusView.setText("");
    }

    private void setBusy(boolean b) {
        busy = b;
        analyzeBtn.setEnabled(!b);
        cancelBtn.setVisibility(b ? View.VISIBLE : View.GONE);
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
    }

    private void analyze() {
        if (busy) return;
        if (rules.isEmpty()) {
            Toast.makeText(this, "Ajoutez d'abord un pseudo", Toast.LENGTH_SHORT).show();
            return;
        }
        MediaRepo repo = MediaRepo.get();
        if (!repo.loaded) {
            Toast.makeText(this, "La galerie n'est pas encore chargée, réessayez dans un instant", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<MediaItem> items = new ArrayList<>();
        final String src = sourceDir;
        for (MediaItem m : new ArrayList<>(repo.all)) {
            if (m.video) continue;
            if (src == null ? ScreenSort.isScreenshot(m) : m.path.startsWith(src + "/")) items.add(m);
        }
        if (items.isEmpty()) {
            statusView.setText(src == null ? "Aucune capture d'écran trouvée (dossier « Screenshots » ou « Capture »). Choisissez le dossier à analyser ci-dessus." : "Aucune image dans ce dossier.");
            return;
        }
        clearResults();
        cancel = false;
        setBusy(true);
        progress.setMax(items.size());
        progress.setProgress(0);
        statusView.setText("Lecture des captures… 0 / " + items.size());
        final List<ScreenSort.Rule> rs = new ArrayList<>(rules);

        bg.execute(() -> {
            final Map<String, String[]> cache = ScreenSort.loadCache(this);
            final Map<String, List<MediaItem>> found = new LinkedHashMap<>();
            final Map<String, Integer> perPseudo = new HashMap<>();
            int unread = 0, none = 0, ambiguous = 0, already = 0;
            TextRecognizer rec = null;
            boolean cacheDirty = false;
            try {
                int done = 0;
                for (MediaItem m : items) {
                    if (cancel) break;
                    done++;
                    File f = new File(m.path);
                    String mod = Long.toString(f.lastModified());
                    String[] ce = cache.get(m.path);
                    String text;
                    if (ce != null && ce[0].equals(mod)) {
                        text = ce[1];
                    } else {
                        text = null;
                        try {
                            if (rec == null) rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
                            String raw = ScreenSort.ocr(rec, f);
                            if (raw != null) {
                                text = ScreenSort.fold(raw);
                                cache.put(m.path, new String[]{mod, text});
                                cacheDirty = true;
                            }
                        } catch (Throwable t) {
                            text = null;
                        }
                    }
                    if (text == null) {
                        unread++;
                    } else {
                        boolean[] amb = {false};
                        ScreenSort.Rule r = ScreenSort.match(text, rs, amb);
                        if (r == null) {
                            if (amb[0]) ambiguous++; else none++;
                        } else {
                            File parent = f.getParentFile();
                            if (parent != null && parent.getAbsolutePath().equals(r.dir)) {
                                already++;
                            } else {
                                List<MediaItem> l = found.get(r.dir);
                                if (l == null) { l = new ArrayList<>(); found.put(r.dir, l); }
                                l.add(m);
                            }
                        }
                    }
                    if (done % 5 == 0 || done == items.size()) {
                        final int d = done;
                        h.post(() -> {
                            progress.setProgress(d);
                            statusView.setText("Lecture des captures… " + d + " / " + items.size());
                        });
                    }
                }
            } finally {
                if (rec != null) { try { rec.close(); } catch (Throwable ignored) { } }
                if (cacheDirty) ScreenSort.saveCache(this, cache);
            }
            final boolean wasCancelled = cancel;
            final int fUnread = unread, fNone = none, fAmb = ambiguous, fAlready = already;
            h.post(() -> {
                setBusy(false);
                showResults(found, items.size(), fNone, fAmb, fUnread, fAlready, wasCancelled);
            });
        });
    }

    private void showResults(Map<String, List<MediaItem>> found, int total, int none, int amb, int unread, int already, boolean cancelled) {
        plan.clear();
        plan.putAll(found);
        resultBox.removeAllViews();
        int n = 0;
        for (Map.Entry<String, List<MediaItem>> e : found.entrySet()) {
            n += e.getValue().size();
            File d = new File(e.getKey());
            File pd = d.getParentFile();
            TextView t = card(e.getValue().size() + (e.getValue().size() > 1 ? " captures" : " capture")
                    + "  →  " + (pd != null ? pd.getName() + "/" : "") + d.getName());
            t.setTextColor(Ui.TEXT);
            t.setTextSize(15);
            resultBox.addView(t, lp());
        }
        StringBuilder sb = new StringBuilder();
        sb.append(cancelled ? "Analyse arrêtée. " : "Analyse terminée. ");
        sb.append(total).append(total > 1 ? " captures lues" : " capture lue");
        if (already > 0) sb.append(" · ").append(already).append(" déjà bien rangées");
        if (none > 0) sb.append(" · ").append(none).append(" sans pseudo connu");
        if (amb > 0) sb.append(" · ").append(amb).append(" avec plusieurs pseudos de dossiers différents (laissées)");
        if (unread > 0) sb.append(" · ").append(unread).append(" illisibles");
        sb.append('.');
        statusView.setText(sb.toString());
        if (n > 0) {
            moveBtn.setText("Déplacer " + n + (n > 1 ? " captures" : " capture"));
            moveBtn.setVisibility(View.VISIBLE);
        } else {
            moveBtn.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------------------ déplacement

    private void movePlan() {
        if (busy || plan.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Map.Entry<String, List<MediaItem>> e : plan.entrySet()) {
            n += e.getValue().size();
            File d = new File(e.getKey());
            sb.append("• ").append(e.getValue().size()).append("  →  ").append(d.getName()).append('\n');
        }
        new AlertDialog.Builder(this)
                .setTitle("Déplacer " + n + (n > 1 ? " captures ?" : " capture ?"))
                .setMessage(sb.toString())
                .setPositiveButton("Déplacer", (d, w) -> doMove())
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void doMove() {
        if (busy || plan.isEmpty()) return;
        setBusy(true);
        progress.setIndeterminate(true);
        statusView.setText("Déplacement…");
        moveBtn.setVisibility(View.GONE);
        final Map<String, List<MediaItem>> work = new LinkedHashMap<>(plan);
        bg.execute(() -> {
            final List<MediaItem> moved = new ArrayList<>();
            final List<String> oldPaths = new ArrayList<>();
            final List<String> newPaths = new ArrayList<>();
            int failed = 0;
            for (Map.Entry<String, List<MediaItem>> e : work.entrySet()) {
                File dest = new File(e.getKey());
                if (!dest.isDirectory() && !dest.mkdirs()) { failed += e.getValue().size(); continue; }
                for (MediaItem m : e.getValue()) {
                    File src = new File(m.path);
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
            final int fFailed = failed;
            h.post(() -> {
                MediaRepo repo = MediaRepo.get();
                for (int i = 0; i < moved.size(); i++) repo.moved(moved.get(i), newPaths.get(i));
                repo.rebuildAlbums(this);
                List<String> touched = new ArrayList<>(oldPaths);
                touched.addAll(newPaths);
                MediaRepo.scan(this, touched);
                repo.dirty = true;
                progress.setIndeterminate(false);
                setBusy(false);
                plan.clear();
                resultBox.removeAllViews();
                statusView.setText(moved.size() + (moved.size() > 1 ? " captures déplacées" : " capture déplacée")
                        + (fFailed > 0 ? " · " + fFailed + " impossible(s) à déplacer" : "") + ".");
            });
        });
    }

    @Override
    protected void onDestroy() {
        cancel = true;
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        bg.shutdown();
    }

    @Override
    public void onBackPressed() {
        if (busy) { cancel = true; return; }
        super.onBackPressed();
    }
}
