package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Doublons : photos et vidéos au contenu identique (même taille, puis même empreinte du contenu, même si le nom change).
 * Dans chaque groupe, la plus ancienne est gardée par défaut, les autres sont cochées. Les cochées vont à la corbeille.
 */
public class DuplicatesActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private static final int T_GROUP = 0, T_FILE = 1;

    private static final class Item {
        final int type;
        final List<MediaItem> group;   // groupe auquel appartient la ligne
        final MediaItem media;         // null pour un titre de groupe

        Item(List<MediaItem> g, MediaItem m) { type = m == null ? T_GROUP : T_FILE; group = g; media = m; }
    }

    private ThumbLoader thumbs;
    private RecyclerView list;
    private final Adapter adapter = new Adapter();
    private TextView statusView;
    private ProgressBar progress;
    private Button trashBtn;
    private final List<List<MediaItem>> groups = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();
    private final Set<MediaItem> checked = new HashSet<>();
    private volatile boolean cancelled = false;
    private boolean busy = true;
    private final SimpleDateFormat fmt = new SimpleDateFormat("d MMM yyyy HH:mm", Locale.FRANCE);

    private int dp(int v) { return Ui.dp(this, v); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashLog.start(this);
        getWindow().setStatusBarColor(Ui.BAR);
        getWindow().setNavigationBarColor(Ui.BAR);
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
        title.setText("Doublons");
        title.setTextColor(Ui.TEXT);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        statusView = new TextView(this);
        statusView.setTextColor(Ui.MUTED);
        statusView.setTextSize(13);
        statusView.setPadding(dp(16), dp(8), dp(16), dp(4));
        root.addView(statusView, new LinearLayout.LayoutParams(-1, -2));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(progress, new LinearLayout.LayoutParams(-1, -2));

        list = new RecyclerView(this);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setPadding(dp(12), 0, dp(12), dp(8));
        list.setClipToPadding(false);
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setBackgroundColor(Ui.BAR);
        bottom.setPadding(dp(12), dp(8), dp(12), dp(8));
        trashBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        trashBtn.setAllCaps(false);
        trashBtn.setTextSize(15);
        trashBtn.setTypeface(null, Typeface.BOLD);
        trashBtn.setTextColor(0xFF0F1115);
        trashBtn.setBackground(Ui.rect(this, Ui.ACCENT, 24));
        trashBtn.setOnClickListener(v -> confirmTrash());
        bottom.addView(trashBtn, new LinearLayout.LayoutParams(-1, dp(48)));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        updateBtn();
        scan();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelled = true;
        h.removeCallbacksAndMessages(null);
        thumbs.shutdown();
    }

    // ------------------------------------------------------------------ recherche

    private void scan() {
        if (!MediaRepo.get().loaded) {
            statusView.setText("La galerie se charge… revenez dans un instant.");
            progress.setVisibility(View.GONE);
            return;
        }
        busy = true;
        updateBtn();
        final List<MediaItem> all = new ArrayList<>(MediaRepo.get().all);
        statusView.setText("Recherche des doublons… (" + all.size() + " fichiers)");
        progress.setIndeterminate(true);
        new Thread(() -> {
            final List<List<MediaItem>> found = findDuplicates(all);
            h.post(() -> {
                if (isFinishing()) return;
                busy = false;
                progress.setVisibility(View.GONE);
                groups.clear();
                groups.addAll(found);
                checked.clear();
                // par défaut : on garde la plus ancienne de chaque groupe, les autres sont cochées
                for (List<MediaItem> g : groups) for (int i = 1; i < g.size(); i++) checked.add(g.get(i));
                buildItems();
            });
        }, "doublons").start();
    }

    private List<List<MediaItem>> findDuplicates(List<MediaItem> all) {
        // 1) même taille
        Map<Long, List<MediaItem>> bySize = new HashMap<>();
        for (MediaItem m : all) {
            if (cancelled) return new ArrayList<>();
            long sz = m.size();
            if (sz <= 0) continue;
            List<MediaItem> l = bySize.get(sz);
            if (l == null) { l = new ArrayList<>(); bySize.put(sz, l); }
            l.add(m);
        }
        List<List<MediaItem>> candidates = new ArrayList<>();
        int toCheck = 0;
        for (List<MediaItem> l : bySize.values()) if (l.size() > 1) { candidates.add(l); toCheck += l.size(); }
        final int total = toCheck;
        h.post(() -> {
            progress.setIndeterminate(false);
            progress.setMax(Math.max(1, total));
            statusView.setText("Comparaison du contenu de " + total + " fichiers de même taille…");
        });
        // 2) même empreinte (début + milieu + fin, ou tout le fichier s'il est petit)
        List<List<MediaItem>> out = new ArrayList<>();
        int done = 0;
        for (List<MediaItem> l : candidates) {
            Map<String, List<MediaItem>> byHash = new HashMap<>();
            for (MediaItem m : l) {
                if (cancelled) return new ArrayList<>();
                String hsh = fingerprint(new File(m.path), m.size());
                done++;
                final int d = done;
                if (d % 10 == 0) h.post(() -> progress.setProgress(d));
                if (hsh == null) continue;
                List<MediaItem> g = byHash.get(hsh);
                if (g == null) { g = new ArrayList<>(); byHash.put(hsh, g); }
                g.add(m);
            }
            for (List<MediaItem> g : byHash.values()) {
                if (g.size() < 2) continue;
                Collections.sort(g, (x, y) -> Long.compare(x.modified, y.modified)); // le plus ancien d'abord
                out.add(g);
            }
        }
        Collections.sort(out, (x, y) -> Long.compare(y.get(0).size() * (y.size() - 1), x.get(0).size() * (x.size() - 1)));
        return out;
    }

    /** Empreinte du contenu : fichier entier jusqu'à 32 Mo, sinon 8 morceaux de 256 Ko répartis. */
    private static String fingerprint(File f, long size) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[256 * 1024];
            if (size <= 32L * 1024 * 1024) {
                try (FileInputStream in = new FileInputStream(f)) {
                    int n;
                    while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
                }
            } else {
                try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
                    for (int i = 0; i < 8; i++) {
                        long pos = i == 7 ? size - buf.length : (size - buf.length) * i / 7;
                        raf.seek(Math.max(0, pos));
                        int n = raf.read(buf);
                        if (n > 0) md.update(buf, 0, n);
                    }
                }
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ liste

    private void buildItems() {
        items.clear();
        for (List<MediaItem> g : groups) {
            items.add(new Item(g, null));
            for (MediaItem m : g) items.add(new Item(g, m));
        }
        adapter.notifyDataSetChanged();
        long gain = 0;
        int copies = 0;
        for (List<MediaItem> g : groups) { copies += g.size() - 1; gain += g.get(0).size() * (g.size() - 1); }
        statusView.setText(groups.isEmpty() ? "Aucun doublon trouvé."
                : groups.size() + (groups.size() > 1 ? " groupes" : " groupe") + " · " + copies + " copies en trop · "
                + FileUtil.formatSize(gain) + " récupérables.\nLa plus ancienne est gardée ; changez les cases si besoin. Touchez une image pour la voir.");
        updateBtn();
    }

    private void updateBtn() {
        int n = checked.size();
        long sz = 0;
        for (MediaItem m : checked) sz += m.size();
        trashBtn.setText(busy ? "Recherche en cours…" : n == 0 ? "Rien de coché"
                : "Mettre " + n + (n > 1 ? " doublons" : " doublon") + " à la corbeille · " + FileUtil.formatSize(sz));
        trashBtn.setAlpha(busy || n == 0 ? 0.5f : 1f);
    }

    private void toggle(Item it) {
        if (busy) return;
        if (checked.contains(it.media)) {
            checked.remove(it.media);
        } else {
            int on = 0;
            for (MediaItem m : it.group) if (checked.contains(m)) on++;
            if (on >= it.group.size() - 1) { toast("Gardez au moins une copie"); return; }
            checked.add(it.media);
        }
        adapter.notifyDataSetChanged();
        updateBtn();
    }

    private void open(Item it) {
        ArrayList<String> paths = new ArrayList<>();
        for (MediaItem m : it.group) paths.add(m.path);
        ViewerActivity.sPaths = paths;
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra("index", Math.max(0, it.group.indexOf(it.media)));
        i.putExtra("random", false);
        startActivity(i);
    }

    private void confirmTrash() {
        if (busy || checked.isEmpty()) return;
        final List<MediaItem> work = new ArrayList<>(checked);
        new AlertDialog.Builder(this)
                .setTitle("Mettre " + work.size() + (work.size() > 1 ? " doublons" : " doublon") + " à la corbeille ?")
                .setMessage("Une copie de chaque groupe est gardée. Les fichiers restent 30 jours dans la corbeille.")
                .setPositiveButton("Mettre à la corbeille", (d, w) -> doTrash(work))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void doTrash(final List<MediaItem> work) {
        busy = true;
        updateBtn();
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(false);
        progress.setMax(work.size());
        progress.setProgress(0);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            final List<MediaItem> done = new ArrayList<>();
            final List<String> paths = new ArrayList<>();
            for (int i = 0; i < work.size(); i++) {
                MediaItem m = work.get(i);
                File f = new File(m.path);
                if (Trash.moveToTrash(f) || !f.exists()) {
                    MediaRepo.deleteFromMediaStore(app, m);
                    done.add(m);
                    paths.add(m.path);
                }
                final int p = i + 1;
                if (p % 5 == 0 || p == work.size()) h.post(() -> progress.setProgress(p));
            }
            h.post(() -> {
                MediaRepo repo = MediaRepo.get();
                repo.removed(this, done);
                MediaRepo.scan(this, paths);
                repo.dirty = true;
                busy = false;
                progress.setVisibility(View.GONE);
                Set<MediaItem> gone = new HashSet<>(done);
                checked.removeAll(gone);
                List<List<MediaItem>> keep = new ArrayList<>();
                for (List<MediaItem> g : groups) {
                    List<MediaItem> ng = new ArrayList<>();
                    for (MediaItem m : g) if (!gone.contains(m)) ng.add(m);
                    if (ng.size() > 1) keep.add(ng);
                }
                groups.clear();
                groups.addAll(keep);
                buildItems();
                toast(done.size() + (done.size() > 1 ? " doublons mis à la corbeille" : " doublon mis à la corbeille"));
            });
        }, "doublons-corbeille").start();
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemCount() { return items.size(); }

        @Override public int getItemViewType(int pos) { return items.get(pos).type; }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            View v = type == T_GROUP ? makeHeader() : makeRow();
            v.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new RecyclerView.ViewHolder(v) { };
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder vh, int pos) {
            Item it = items.get(pos);
            if (it.type == T_GROUP) {
                MediaItem f = it.group.get(0);
                ((TextView) vh.itemView).setText(it.group.size() + " copies · " + FileUtil.formatSize(f.size()) + " chacune · " + f.name());
            } else bindRow((LinearLayout) vh.itemView, it);
        }
    }

    private TextView makeHeader() {
        TextView t = new TextView(this);
        t.setTextColor(Ui.ACCENT);
        t.setTextSize(12);
        t.setTypeface(null, Typeface.BOLD);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(4), dp(14), dp(4), dp(4));
        return t;
    }

    private LinearLayout makeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), dp(8), dp(4));
        TextView box = new TextView(this);
        box.setTextSize(24);
        box.setGravity(Gravity.CENTER);
        row.addView(box, new LinearLayout.LayoutParams(dp(48), dp(56)));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(Ui.rect(this, Ui.BG, 8));
        iv.setClipToOutline(true);
        row.addView(iv, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, 0, 0);
        TextView a = new TextView(this);
        a.setTextColor(Ui.TEXT);
        a.setTextSize(14);
        a.setSingleLine(true);
        a.setEllipsize(android.text.TextUtils.TruncateAt.START);
        col.addView(a);
        TextView b = new TextView(this);
        b.setTextColor(Ui.MUTED);
        b.setTextSize(12);
        col.addView(b);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private void bindRow(LinearLayout row, final Item it) {
        final boolean on = checked.contains(it.media);
        RecyclerView.LayoutParams lp = (RecyclerView.LayoutParams) row.getLayoutParams();
        lp.setMargins(0, dp(2), 0, dp(2));
        row.setBackground(Ui.rect(this, on ? 0xFF3A2026 : Ui.CARD, 12));
        TextView box = (TextView) row.getChildAt(0);
        box.setText(on ? "☑" : "☐");
        box.setTextColor(on ? 0xFFFF6B6B : Ui.MUTED);
        ImageView iv = (ImageView) row.getChildAt(1);
        thumbs.load(it.media, iv);
        LinearLayout col = (LinearLayout) row.getChildAt(2);
        File f = new File(it.media.path);
        File p = f.getParentFile();
        ((TextView) col.getChildAt(0)).setText((p != null ? p.getName() + "/" : "") + f.getName());
        ((TextView) col.getChildAt(1)).setText((on ? "→ corbeille" : "✓ gardée") + "  ·  " + fmt.format(new java.util.Date(it.media.modified)));
        ((TextView) col.getChildAt(1)).setTextColor(on ? 0xFFFF8A8A : 0xFF6FD08C);
        box.setOnClickListener(v -> toggle(it));
        col.setOnClickListener(v -> toggle(it));
        iv.setOnClickListener(v -> open(it));
    }
}
