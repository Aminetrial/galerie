package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Coffre-fort : s'ouvre après le code / schéma / mot de passe de déverrouillage du téléphone.
 * Se reverrouille dès qu'on quitte l'écran (sauf pour regarder une photo du coffre).
 */
public class VaultActivity extends Activity {
    private static final int REQ_UNLOCK = 71;
    private static final int COLS = 3;
    private final Handler h = new Handler(Looper.getMainLooper());

    private static final class Cell {
        final String header;   // titre de dossier, sinon null
        final File file;
        final MediaItem media;
        final List<File> group;

        Cell(String header, List<File> group) { this.header = header; this.file = null; this.media = null; this.group = group; }
        Cell(File f, List<File> group) {
            this.header = null;
            this.file = f;
            this.group = group;
            this.media = new MediaItem(-1, f.getAbsolutePath(), f.lastModified(), FileUtil.isVideo(f), 0);
        }
    }

    private ThumbLoader thumbs;
    private RecyclerView grid;
    private TextView statusView;
    private ProgressBar progress;
    private LinearLayout selBar;
    private TextView selCount;
    private final List<Cell> cells = new ArrayList<>();
    private final Set<File> selected = new LinkedHashSet<>();
    private boolean unlocked = false;
    private boolean leavingForChild = false;
    private boolean busy = false;
    private final Adapter adapter = new Adapter();

    private int dp(int v) { return Ui.dp(this, v); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashLog.start(this);
        // pas de capture d'écran ni d'aperçu dans les applis récentes
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(Ui.BAR);
        getWindow().setNavigationBarColor(Ui.BAR);
        thumbs = new ThumbLoader(this);
        buildUi();
        askUnlock();
    }

    private void askUnlock() {
        Intent i = Vault.unlockIntent(this);
        if (i == null) {
            new AlertDialog.Builder(this)
                    .setTitle("Coffre-fort")
                    .setMessage("Aucun verrouillage d'écran n'est configuré sur ce téléphone.\n\n"
                            + "Le coffre-fort utilise le code, le schéma ou le mot de passe de déverrouillage : "
                            + "configurez-en un dans les Paramètres du téléphone (Écran de verrouillage), puis revenez.")
                    .setPositiveButton("OK", (d, w) -> finish())
                    .setOnCancelListener(d -> finish())
                    .show();
            return;
        }
        leavingForChild = true;
        try {
            startActivityForResult(i, REQ_UNLOCK);
        } catch (Throwable t) {
            toast("Déverrouillage impossible");
            finish();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_UNLOCK) return;
        if (res == RESULT_OK) {
            unlocked = true;
            load();
        } else {
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        leavingForChild = false;
        if (unlocked && !busy) load();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // on quitte le coffre (accueil, autre appli, écran éteint) : il se referme
        if (!leavingForChild && !isChangingConfigurations()) finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        thumbs.shutdown();
    }

    @Override
    public void onBackPressed() {
        if (!selected.isEmpty()) { selected.clear(); refresh(); return; }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ interface

    private void buildUi() {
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
        title.setText("🔒 Coffre-fort");
        title.setTextColor(Ui.TEXT);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        statusView = new TextView(this);
        statusView.setTextColor(Ui.MUTED);
        statusView.setTextSize(13);
        statusView.setPadding(dp(16), dp(8), dp(16), dp(4));
        statusView.setText("Déverrouillage…");
        root.addView(statusView, new LinearLayout.LayoutParams(-1, -2));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(-1, -2));

        grid = new RecyclerView(this);
        final GridLayoutManager glm = new GridLayoutManager(this, COLS);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int p) { return p >= 0 && p < cells.size() && cells.get(p).header != null ? COLS : 1; }
        });
        grid.setLayoutManager(glm);
        grid.setPadding(dp(4), 0, dp(4), dp(8));
        grid.setClipToPadding(false);
        grid.setItemAnimator(null);
        grid.setAdapter(adapter);
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

        selBar = new LinearLayout(this);
        selBar.setOrientation(LinearLayout.HORIZONTAL);
        selBar.setGravity(Gravity.CENTER_VERTICAL);
        selBar.setBackgroundColor(Ui.BAR);
        selBar.setPadding(dp(12), dp(8), dp(12), dp(8));
        selCount = new TextView(this);
        selCount.setTextColor(Ui.TEXT);
        selCount.setTextSize(14);
        selBar.addView(selCount, new LinearLayout.LayoutParams(0, -2, 1));
        Button trash = smallButton("Corbeille", false);
        trash.setOnClickListener(v -> confirmTrash());
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, dp(44));
        tp.setMargins(0, 0, dp(8), 0);
        selBar.addView(trash, tp);
        Button back = smallButton("Remettre à sa place", true);
        back.setOnClickListener(v -> restoreSelected());
        selBar.addView(back, new LinearLayout.LayoutParams(-2, dp(44)));
        selBar.setVisibility(View.GONE);
        root.addView(selBar, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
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

    private void load() {
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            final Map<String, List<File>> m = Vault.list();
            h.post(() -> {
                if (isFinishing()) return;
                progress.setVisibility(View.GONE);
                cells.clear();
                int n = 0;
                for (Map.Entry<String, List<File>> e : m.entrySet()) {
                    cells.add(new Cell(e.getKey() + "  ·  " + e.getValue().size(), e.getValue()));
                    for (File f : e.getValue()) cells.add(new Cell(f, e.getValue()));
                    n += e.getValue().size();
                }
                Set<File> alive = new LinkedHashSet<>();
                for (Cell c : cells) if (c.file != null) alive.add(c.file);
                selected.retainAll(alive);
                statusView.setText(n == 0
                        ? "Le coffre est vide.\nPour masquer : appui long sur des photos ou des dossiers → ⋮ → « Masquer (coffre-fort) »."
                        : n + (n > 1 ? " éléments masqués" : " élément masqué")
                        + ". Appui long pour sélectionner ; toucher un nom de dossier sélectionne tout le dossier.");
                refresh();
            });
        }, "coffre").start();
    }

    private void refresh() {
        adapter.notifyDataSetChanged();
        selBar.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        int n = selected.size();
        selCount.setText(n + (n > 1 ? " sélectionnés" : " sélectionné"));
    }

    private void open(Cell c) {
        ArrayList<String> paths = new ArrayList<>();
        for (File f : c.group) paths.add(f.getAbsolutePath());
        ViewerActivity.sPaths = paths;
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra("index", Math.max(0, c.group.indexOf(c.file)));
        i.putExtra("random", false);
        leavingForChild = true;
        startActivity(i);
    }

    private void toggleGroup(List<File> g) {
        if (selected.containsAll(g)) selected.removeAll(g); else selected.addAll(g);
        refresh();
    }

    // ------------------------------------------------------------------ actions

    private void restoreSelected() {
        if (busy || selected.isEmpty()) return;
        final List<File> work = new ArrayList<>(selected);
        busy = true;
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            final List<String> back = Vault.restore(work);
            h.post(() -> {
                List<MediaItem> added = new ArrayList<>();
                List<String> paths = new ArrayList<>();
                int ok = 0;
                for (String p : back) {
                    if (p == null) continue;
                    ok++;
                    File f = new File(p);
                    MediaItem m = new MediaItem(-1, p, f.lastModified(), FileUtil.isVideo(f), 0);
                    m.size = f.length();
                    added.add(m);
                    paths.add(p);
                }
                MediaRepo.get().added(this, added);
                MediaRepo.scan(this, paths);
                busy = false;
                selected.clear();
                toast(ok + (ok > 1 ? " éléments remis à leur place" : " élément remis à sa place")
                        + (ok < work.size() ? " · " + (work.size() - ok) + " impossible(s)" : ""));
                load();
            });
        }, "coffre-restaurer").start();
    }

    private void confirmTrash() {
        if (busy || selected.isEmpty()) return;
        final List<File> work = new ArrayList<>(selected);
        new AlertDialog.Builder(this)
                .setTitle("Mettre " + work.size() + (work.size() > 1 ? " éléments" : " élément") + " à la corbeille ?")
                .setMessage("Ils restent 30 jours dans la corbeille de la galerie.")
                .setPositiveButton("Corbeille", (d, w) -> {
                    busy = true;
                    progress.setVisibility(View.VISIBLE);
                    new Thread(() -> {
                        List<File> done = new ArrayList<>();
                        for (File f : work) if (Trash.moveToTrash(f)) done.add(f);
                        Vault.forget(done);
                        for (File f : done) {
                            File p = f.getParentFile();
                            if (p != null) FolderMerge.deleteIfEmpty(p);
                        }
                        final int n = done.size();
                        h.post(() -> {
                            busy = false;
                            selected.clear();
                            toast(n + (n > 1 ? " éléments mis à la corbeille" : " élément mis à la corbeille"));
                            load();
                        });
                    }, "coffre-corbeille").start();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    // ------------------------------------------------------------------ grille

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemCount() { return cells.size(); }

        @Override public int getItemViewType(int p) { return cells.get(p).header != null ? 0 : 1; }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            final View v;
            if (type == 0) {
                TextView t = new TextView(VaultActivity.this);
                t.setTextColor(Ui.TEXT);
                t.setTextSize(14);
                t.setTypeface(null, Typeface.BOLD);
                t.setPadding(dp(8), dp(16), dp(8), dp(6));
                v = t;
            } else {
                FrameLayout sq = new FrameLayout(VaultActivity.this) {
                    @Override
                    protected void onMeasure(int w, int hh) { super.onMeasure(w, w); }
                };
                sq.setPadding(dp(2), dp(2), dp(2), dp(2));
                ImageView iv = new ImageView(VaultActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.rect(VaultActivity.this, Ui.CARD, 8));
                iv.setClipToOutline(true);
                sq.addView(iv, new FrameLayout.LayoutParams(-1, -1));
                View dim = new View(VaultActivity.this);
                android.graphics.drawable.GradientDrawable dg = Ui.rect(VaultActivity.this, Ui.accentA(0x66), 8);
                dg.setStroke(dp(2), Ui.ACCENT);
                dim.setBackground(dg);
                sq.addView(dim, new FrameLayout.LayoutParams(-1, -1));
                TextView badge = new TextView(VaultActivity.this);
                badge.setText("▶");
                badge.setTextColor(Color.WHITE);
                badge.setTextSize(11);
                badge.setBackground(Ui.rect(VaultActivity.this, 0x99000000, 10));
                badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
                bl.setMargins(0, 0, dp(6), dp(6));
                sq.addView(badge, bl);
                v = sq;
            }
            v.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            final RecyclerView.ViewHolder vh = new RecyclerView.ViewHolder(v) { };
            v.setOnClickListener(x -> {
                int p = vh.getBindingAdapterPosition();
                if (p < 0 || p >= cells.size() || busy) return;
                Cell c = cells.get(p);
                if (c.header != null) { toggleGroup(c.group); return; }
                if (!selected.isEmpty()) {
                    if (!selected.remove(c.file)) selected.add(c.file);
                    refresh();
                } else open(c);
            });
            v.setOnLongClickListener(x -> {
                int p = vh.getBindingAdapterPosition();
                if (p < 0 || p >= cells.size() || busy) return true;
                Cell c = cells.get(p);
                if (c.header != null) toggleGroup(c.group);
                else {
                    if (!selected.remove(c.file)) selected.add(c.file);
                    refresh();
                }
                return true;
            });
            return vh;
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder vh, int p) {
            Cell c = cells.get(p);
            if (c.header != null) {
                boolean all = !selected.isEmpty() && selected.containsAll(c.group);
                ((TextView) vh.itemView).setText((all ? "☑  " : "") + c.header);
                return;
            }
            FrameLayout sq = (FrameLayout) vh.itemView;
            thumbs.load(c.media, (ImageView) sq.getChildAt(0));
            sq.getChildAt(1).setVisibility(selected.contains(c.file) ? View.VISIBLE : View.GONE);
            sq.getChildAt(2).setVisibility(c.media.video ? View.VISIBLE : View.GONE);
        }
    }
}
