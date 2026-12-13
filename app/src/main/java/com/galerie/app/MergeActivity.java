package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Fusion de dossiers, au choix : on coche les dossiers que l'on veut (proposés ou non), on peut voir leur contenu,
 * puis « Fusionner » réunit tout dans le dossier dont on garde le nom.
 * En haut : les groupes aux noms proches trouvés automatiquement. En bas : tous les autres dossiers.
 */
public class MergeActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());

    private static final int T_HEADER = 0, T_FOLDER = 1;

    /** Une ligne de la liste : un titre de section, ou un dossier. */
    private static final class Item {
        final int type;
        final String title;              // pour un titre
        final FolderMerge.Group group;   // pour un titre de groupe (bouton « Ignorer »), sinon null
        final MediaRepo.Album album;     // pour un dossier
        String albumName;                // titre « à ajouter à l'album X » (bouton ➕), sinon null
        List<MediaRepo.Album> albumCands;

        Item(String title, FolderMerge.Group g) { type = T_HEADER; this.title = title; group = g; album = null; }
        Item(MediaRepo.Album a) { type = T_FOLDER; title = null; group = null; album = a; }
    }

    private ThumbLoader thumbs;
    private RecyclerView list;
    private Adapter adapter;
    private TextView statusView;
    private ProgressBar progress;
    private Button mergeBtn, albumBtn;
    private EditText search;
    private final List<Item> items = new ArrayList<>();
    private final Set<String> checked = new LinkedHashSet<>();
    private List<FolderMerge.Group> groups = new ArrayList<>();
    /** Album → dossiers hors de cet album dont le nom ressemble à l'album ou à un de ses dossiers. */
    private java.util.LinkedHashMap<String, List<MediaRepo.Album>> albumSugg = new java.util.LinkedHashMap<>();
    private boolean busy = false;
    /** Portée : null = toute la galerie, sinon le nom d'un album (seulement ses dossiers). */
    private String scope;
    private TextView scopeView;

    private List<MediaRepo.Album> scopedAlbums() {
        List<MediaRepo.Album> all = new ArrayList<>(MediaRepo.get().albums);
        if (scope == null) return all;
        List<String> mem = AlbumGroups.all(this).get(scope);
        if (mem == null) { scope = null; return all; }
        Set<String> ms = new HashSet<>(mem);
        List<MediaRepo.Album> out = new ArrayList<>();
        for (MediaRepo.Album a : all) if (ms.contains(a.path)) out.add(a);
        return out;
    }

    private void updateScopeView() {
        if (scopeView == null) return;
        scopeView.setText(scope == null ? "Comparer : 🌍 toute la galerie entre elle  ▾" : "Comparer : la galerie aux pseudos de 📚 « " + scope + " »  ▾");
    }

    private void pickScope() {
        final List<String> gs = new ArrayList<>(AlbumGroups.all(this).keySet());
        String[] labels = new String[gs.size() + 1];
        labels[0] = "🌍 Toute la galerie (tous les noms entre eux)";
        for (int i = 0; i < gs.size(); i++) labels[i + 1] = "📚 Pseudos de « " + gs.get(i) + " » (" + AlbumGroups.all(this).get(gs.get(i)).size() + ")";
        int cur = scope == null ? 0 : gs.indexOf(scope) + 1;
        new AlertDialog.Builder(this)
                .setTitle("Chercher les noms proches de…")
                .setSingleChoiceItems(labels, Math.max(0, cur), (d, w) -> {
                    d.dismiss();
                    scope = w == 0 ? null : gs.get(w - 1);
                    checked.clear();
                    updateScopeView();
                    analyze();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }
    private int token = 0;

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
        title.setText("Fusionner des dossiers");
        title.setTextColor(Ui.TEXT);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        search = new EditText(this);
        search.setHint("Chercher un dossier…");
        search.setHintTextColor(Ui.MUTED);
        search.setTextColor(Ui.TEXT);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setBackground(Ui.rect(this, Ui.CARD, 20));
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { buildItems(); }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(12), dp(8), dp(12), dp(4));
        root.addView(search, sp);

        scope = getIntent().getStringExtra("album");
        scopeView = new TextView(this);
        scopeView.setTextColor(Ui.ACCENT);
        scopeView.setTextSize(14);
        scopeView.setTypeface(null, Typeface.BOLD);
        scopeView.setPadding(dp(16), dp(6), dp(16), dp(4));
        scopeView.setOnClickListener(v -> pickScope());
        updateScopeView();
        root.addView(scopeView, new LinearLayout.LayoutParams(-1, -2));

        statusView = new TextView(this);
        statusView.setTextColor(Ui.MUTED);
        statusView.setTextSize(13);
        statusView.setPadding(dp(16), dp(2), dp(16), dp(2));
        statusView.setText("Cochez les dossiers à réunir. Touchez un dossier pour voir ce qu'il contient.");
        root.addView(statusView, new LinearLayout.LayoutParams(-1, -2));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(-1, -2));

        list = new RecyclerView(this);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setPadding(dp(12), 0, dp(12), dp(8));
        list.setClipToPadding(false);
        adapter = new Adapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setBackgroundColor(Ui.BAR);
        bottom.setPadding(dp(12), dp(8), dp(12), dp(8));
        Button clear = new Button(this, null, android.R.attr.borderlessButtonStyle);
        clear.setText("Tout décocher");
        clear.setAllCaps(false);
        clear.setTextColor(Ui.MUTED);
        clear.setOnClickListener(v -> { checked.clear(); refresh(); });
        bottom.addView(clear, new LinearLayout.LayoutParams(-2, dp(48)));
        // 📚 Album : regrouper les dossiers cochés dans un album (rien n'est déplacé)
        albumBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        albumBtn.setAllCaps(false);
        albumBtn.setTextSize(15);
        albumBtn.setTypeface(null, Typeface.BOLD);
        albumBtn.setTextColor(Ui.TEXT);
        albumBtn.setBackground(Ui.rect(this, Ui.CARD, 24));
        albumBtn.setText("📚 Album");
        albumBtn.setOnClickListener(v -> askAlbum());
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(-2, dp(48));
        abp.setMargins(dp(4), 0, 0, 0);
        bottom.addView(albumBtn, abp);
        mergeBtn = new Button(this, null, android.R.attr.borderlessButtonStyle);
        mergeBtn.setAllCaps(false);
        mergeBtn.setTextSize(15);
        mergeBtn.setTypeface(null, Typeface.BOLD);
        mergeBtn.setTextColor(0xFF0F1115);
        mergeBtn.setBackground(Ui.rect(this, Ui.ACCENT, 24));
        mergeBtn.setOnClickListener(v -> askTarget());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, dp(48), 1);
        mp.setMargins(dp(8), 0, 0, 0);
        bottom.addView(mergeBtn, mp);
        root.addView(bottom, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        updateMergeBtn();
        analyze();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        thumbs.shutdown();
    }

    // ------------------------------------------------------------------ analyse

    private void analyze() {
        if (!MediaRepo.get().loaded) {
            statusView.setText("La galerie se charge… revenez dans un instant.");
            return;
        }
        final int t = ++token;
        progress.setVisibility(View.VISIBLE);
        final List<MediaRepo.Album> albums = scopedAlbums();
        final boolean wholeGallery = scope == null;
        final List<MediaRepo.Album> gallery = new ArrayList<>(MediaRepo.get().albums);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            List<FolderMerge.Group> gs;
            try { gs = wholeGallery ? FolderMerge.groups(app, albums) : closeToAlbum(albums, gallery); } catch (Throwable e) { gs = new ArrayList<>(); }
            final List<FolderMerge.Group> fgs = gs;
            java.util.LinkedHashMap<String, List<MediaRepo.Album>> as0;
            try { as0 = wholeGallery ? albumSuggestions(app, albums) : new java.util.LinkedHashMap<>(); } catch (Throwable e) { as0 = new java.util.LinkedHashMap<>(); }
            final java.util.LinkedHashMap<String, List<MediaRepo.Album>> fas = as0;
            h.post(() -> {
                if (t != token || isFinishing()) return;
                progress.setVisibility(View.GONE);
                groups = fgs;
                albumSugg = fas;
                // ne garder cochés que les dossiers qui existent encore
                Set<String> alive = new HashSet<>();
                for (MediaRepo.Album a : MediaRepo.get().albums) alive.add(a.path);
                checked.retainAll(alive);
                buildItems();
            });
        }, "fusion-analyse").start();
    }

    /**
     * Portée « album » : pour chaque dossier (pseudo) de l'album, les dossiers de TOUTE la galerie (hors album)
     * dont le nom est proche. Un groupe = le dossier de l'album en premier + ses proches.
     */
    private static List<FolderMerge.Group> closeToAlbum(List<MediaRepo.Album> members, List<MediaRepo.Album> gallery) {
        Set<String> inAlbum = new HashSet<>();
        for (MediaRepo.Album m : members) inAlbum.add(m.path);
        List<String> gKeys = new ArrayList<>();
        for (MediaRepo.Album a : gallery) gKeys.add(FolderMerge.key(a.name));
        Set<String> used = new HashSet<>();
        List<FolderMerge.Group> out = new ArrayList<>();
        for (MediaRepo.Album m : members) {
            String mk = FolderMerge.key(m.name);
            FolderMerge.Group g = new FolderMerge.Group();
            g.albums.add(m);
            for (int i = 0; i < gallery.size(); i++) {
                MediaRepo.Album a = gallery.get(i);
                if (inAlbum.contains(a.path) || used.contains(a.path) || a.path.contains("/.Galerie-coffre")) continue;
                if (a.path.startsWith(m.path + "/") || m.path.startsWith(a.path + "/")) continue;
                if (FolderMerge.closeReason(gKeys.get(i), mk) != null) { g.albums.add(a); used.add(a.path); }
            }
            if (g.albums.size() > 1) {
                g.reason = "≈ « " + m.name + " » (album) · " + (g.albums.size() - 1) + " proche(s)";
                out.add(g);
            }
        }
        return out;
    }

    /**
     * Compare chaque dossier à TOUT le contenu de chaque album : le nom de l'album et le nom de chacun de ses dossiers.
     * Proche (même début / fin sur 5 lettres, ressemblance 75 %) → proposé pour cet album.
     */
    private static java.util.LinkedHashMap<String, List<MediaRepo.Album>> albumSuggestions(android.content.Context c, List<MediaRepo.Album> albums) {
        java.util.LinkedHashMap<String, List<MediaRepo.Album>> out = new java.util.LinkedHashMap<>();
        java.util.Map<String, List<String>> all = AlbumGroups.all(c);
        if (all.isEmpty()) return out;
        java.util.Map<String, String> nameOf = new java.util.HashMap<>();
        for (MediaRepo.Album a : albums) nameOf.put(a.path, a.name);
        Set<String> ignored = c.getSharedPreferences("galerie", android.content.Context.MODE_PRIVATE).getStringSet("album_sugg_ignore", new HashSet<>());
        boolean multi = AlbumGroups.multi(c);
        for (java.util.Map.Entry<String, List<String>> e : all.entrySet()) {
            String g = e.getKey();
            Set<String> members = new HashSet<>(e.getValue());
            List<String> refKeys = new ArrayList<>();
            refKeys.add(FolderMerge.key(g));
            for (String p : e.getValue()) { String n = nameOf.get(p); if (n != null) refKeys.add(FolderMerge.key(n)); }
            List<MediaRepo.Album> cands = new ArrayList<>();
            for (MediaRepo.Album a : albums) {
                if (members.contains(a.path) || a.path.contains("/.Galerie-coffre")) continue;
                if (!multi && AlbumGroups.groupOf(c, a.path) != null) continue;   // déjà dans un autre album
                if (ignored.contains(g + "|" + a.path)) continue;
                String k = FolderMerge.key(a.name);
                for (String rk : refKeys) if (FolderMerge.closeReason(k, rk) != null) { cands.add(a); break; }
            }
            if (!cands.isEmpty()) out.put(g, cands);
        }
        return out;
    }

    private void buildItems() {
        items.clear();
        String q = ScreenSort.fold(search.getText().toString().trim());
        Set<String> inGroups = new HashSet<>();
        if (q.isEmpty() && !albumSugg.isEmpty()) {
            int tot = 0;
            for (List<MediaRepo.Album> l : albumSugg.values()) tot += l.size();
            items.add(new Item("PROCHES DE VOS ALBUMS · " + tot, null));
            for (java.util.Map.Entry<String, List<MediaRepo.Album>> e : albumSugg.entrySet()) {
                Item h0 = new Item("📚 " + e.getKey() + " · " + e.getValue().size() + " dossier(s) proche(s)", null);
                h0.albumName = e.getKey();
                h0.albumCands = e.getValue();
                items.add(h0);
                for (MediaRepo.Album a : e.getValue()) { items.add(new Item(a)); inGroups.add(a.path); }
            }
        }
        if (q.isEmpty() && !groups.isEmpty()) {
            items.add(new Item((scope == null ? "NOMS PROCHES · " : "PROCHES DES PSEUDOS DE L'ALBUM · ") + groups.size() + (groups.size() > 1 ? " groupes" : " groupe"), null));
            for (FolderMerge.Group g : groups) {
                items.add(new Item(g.reason.isEmpty() ? "Groupe" : g.reason, g));
                for (MediaRepo.Album a : g.albums) {
                    items.add(new Item(a));
                    inGroups.add(a.path);
                }
            }
        }
        List<MediaRepo.Album> rest = new ArrayList<>();
        // album : ses autres dossiers ; une recherche, elle, cherche dans toute la galerie
        for (MediaRepo.Album a : (q.isEmpty() ? scopedAlbums() : new ArrayList<>(MediaRepo.get().albums))) {
            if (inGroups.contains(a.path)) continue;
            if (!q.isEmpty() && !ScreenSort.fold(a.name).contains(q)) continue;
            rest.add(a);
        }
        Collections.sort(rest, (x, y) -> x.name.compareToIgnoreCase(y.name));
        if (!rest.isEmpty()) {
            items.add(new Item(q.isEmpty() ? (scope == null ? "TOUS LES AUTRES DOSSIERS · " : "AUTRES DOSSIERS DE L'ALBUM · ") + rest.size() : "RÉSULTATS · " + rest.size(), null));
            for (MediaRepo.Album a : rest) items.add(new Item(a));
        }
        adapter.notifyDataSetChanged();
        updateMergeBtn();
    }

    private void refresh() {
        adapter.notifyDataSetChanged();
        updateMergeBtn();
    }

    private void updateMergeBtn() {
        int n = checked.size();
        mergeBtn.setText(n < 2 ? "Cochez au moins 2 dossiers" : "Fusionner " + n + " dossiers");
        mergeBtn.setAlpha(n < 2 || busy ? 0.5f : 1f);
        if (albumBtn != null) {
            albumBtn.setText(n < 1 ? "📚 Album" : "📚 Album (" + n + ")");
            albumBtn.setAlpha(n < 1 || busy ? 0.5f : 1f);
        }
    }

    // ------------------------------------------------------------------ voir / fusionner

    private void openFolder(MediaRepo.Album a) {
        ArrayList<String> paths = new ArrayList<>();
        for (MediaItem m : a.items) if (new File(m.path).exists()) paths.add(m.path);
        if (paths.isEmpty()) { toast("Dossier vide"); return; }
        ViewerActivity.sPaths = paths;
        Intent it = new Intent(this, ViewerActivity.class);
        it.putExtra("index", 0);
        it.putExtra("random", false);
        startActivity(it);
    }

    private void askTarget() {
        if (busy || checked.size() < 2) return;
        final List<MediaRepo.Album> sel = new ArrayList<>();
        for (String p : checked) {
            MediaRepo.Album a = MediaRepo.get().album(p);
            if (a != null) sel.add(a);
        }
        if (sel.size() < 2) { toast("Cochez au moins 2 dossiers"); return; }
        MergeDialog.show(this, thumbs, sel, (target, newName) -> {
            List<String> dirs = new ArrayList<>();
            for (MediaRepo.Album a : sel) dirs.add(a.path);
            doMerge(dirs, target, newName);
        });
    }

    /** Met les dossiers cochés dans un album (nouveau ou existant) : rien ne bouge sur le téléphone. */
    private void askAlbum() {
        if (busy || checked.isEmpty()) { toast("Cochez des dossiers"); return; }
        final List<String> paths = new ArrayList<>();
        String shortest = null;
        for (String p : checked) {
            MediaRepo.Album a = MediaRepo.get().album(p);
            if (a == null) continue;
            paths.add(p);
            if (shortest == null || a.name.length() < shortest.length()) shortest = a.name;
        }
        if (paths.isEmpty()) return;
        final List<String> existing = new ArrayList<>(AlbumGroups.all(this).keySet());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        TextView info = new TextView(this);
        info.setText(paths.size() + (paths.size() > 1 ? " dossiers seront rangés" : " dossier sera rangé")
                + " dans l'album (rien n'est déplacé sur le téléphone)."
                + (AlbumGroups.multi(this) ? "" : " Un dossier déjà dans un autre album le quitte."));
        info.setTextColor(Ui.MUTED);
        info.setTextSize(13);
        box.addView(info);
        final EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("Nom du nouvel album");
        name.setText(shortest == null ? "" : shortest);
        name.setSelectAllOnFocus(true);
        box.addView(name, new LinearLayout.LayoutParams(-1, -2));
        final android.app.AlertDialog[] dlg = new android.app.AlertDialog[1];
        if (!existing.isEmpty()) {
            TextView or = new TextView(this);
            or.setText("ou un album existant :");
            or.setTextColor(Ui.MUTED);
            or.setTextSize(13);
            or.setPadding(0, dp(12), 0, dp(4));
            box.addView(or);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            for (final String g : existing) {
                TextView t = new TextView(this);
                t.setText("📚  " + g + "  ·  " + AlbumGroups.all(this).get(g).size());
                t.setTextColor(Ui.TEXT);
                t.setTextSize(15);
                t.setPadding(dp(4), dp(10), dp(4), dp(10));
                t.setOnClickListener(v -> {
                    if (dlg[0] != null) dlg[0].dismiss();
                    putInAlbum(g, paths);
                });
                col.addView(t);
            }
            android.widget.ScrollView sc = new android.widget.ScrollView(this);
            sc.addView(col);
            box.addView(sc, new LinearLayout.LayoutParams(-1, Math.min(dp(56) * existing.size(), dp(240))));
        }
        dlg[0] = new android.app.AlertDialog.Builder(this)
                .setTitle("📚 Mettre dans un album")
                .setView(box)
                .setPositiveButton("Créer l'album", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) { toast("Donnez un nom"); return; }
                    putInAlbum(n, paths);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void putInAlbum(String group, List<String> paths) {
        AlbumGroups.add(this, group, paths);
        MediaRepo.get().dirty = true;
        checked.clear();
        analyze();
        toast(paths.size() + (paths.size() > 1 ? " dossiers ajoutés" : " dossier ajouté") + " à l'album « " + group + " »");
    }

    private void doMerge(final List<String> dirs, final String target, final String newName) {
        busy = true;
        updateMergeBtn();
        progress.setVisibility(View.VISIBLE);
        statusView.setText("Fusion en cours…");
        new Thread(() -> {
            final List<String[]> moved = FolderMerge.moveContents(dirs, target, null);
            h.post(() -> {
                FolderMerge.applyToRepo(this, MediaRepo.get(), moved, dirs, target);
                String finalPath = target;
                if (newName != null) {
                    String np = FolderMerge.renameFolder(this, MediaRepo.get(), target, newName);
                    if (np != null) finalPath = np; else toast("Renommage impossible");
                }
                // albums : les dossiers vidés par la fusion en sortent ; le dossier final reste dans l'album en cours
                List<String> gone = new ArrayList<>();
                for (String d0 : dirs) if (!d0.equals(target) && !new File(d0).isDirectory()) gone.add(d0);
                if (!gone.isEmpty()) AlbumGroups.remove(this, gone);
                if (scope != null) AlbumGroups.add(this, scope, Collections.singletonList(finalPath));
                busy = false;
                checked.clear();
                progress.setVisibility(View.GONE);
                statusView.setText("Fusion faite : " + moved.size() + " éléments dans « " + new File(finalPath).getName() + " ».");
                toast("Fusion faite");
                analyze();
            });
        }, "fusion").start();
    }

    // ------------------------------------------------------------------ liste

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemCount() { return items.size(); }

        @Override public int getItemViewType(int pos) { return items.get(pos).type; }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            View v = type == T_HEADER ? makeHeader() : makeFolder();
            v.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new RecyclerView.ViewHolder(v) { };
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder vh, int pos) {
            Item it = items.get(pos);
            if (it.type == T_HEADER) bindHeader((LinearLayout) vh.itemView, it);
            else bindFolder((LinearLayout) vh.itemView, it.album);
        }
    }

    private LinearLayout makeHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(12), 0, dp(2));
        TextView t = new TextView(this);
        t.setTextSize(12);
        t.setTypeface(null, Typeface.BOLD);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView ign = new TextView(this);
        ign.setText("Ignorer ce groupe");
        ign.setTextColor(Ui.MUTED);
        ign.setTextSize(12);
        ign.setPadding(dp(10), dp(4), dp(6), dp(4));
        row.addView(ign);
        return row;
    }

    private void bindHeader(LinearLayout row, final Item it) {
        TextView t = (TextView) row.getChildAt(0);
        TextView ign = (TextView) row.getChildAt(1);
        t.setText(it.title);
        t.setTextColor(it.group == null ? Ui.ACCENT : Ui.MUTED);
        if (it.albumName != null) {
            // proches d'un album : titre = cocher le groupe ; ➕ = ajouter les cochés (ou tous) à l'album
            t.setTextColor(Ui.TEXT);
            t.setOnClickListener(v -> {
                boolean all = true;
                for (MediaRepo.Album a : it.albumCands) if (!checked.contains(a.path)) { all = false; break; }
                for (MediaRepo.Album a : it.albumCands) { if (all) checked.remove(a.path); else checked.add(a.path); }
                refresh();
            });
            ign.setVisibility(View.VISIBLE);
            ign.setText("➕ Ajouter");
            ign.setTextColor(Ui.ACCENT);
            ign.setOnClickListener(v -> {
                List<String> ps = new ArrayList<>();
                for (MediaRepo.Album a : it.albumCands) if (checked.contains(a.path)) ps.add(a.path);
                if (ps.isEmpty()) for (MediaRepo.Album a : it.albumCands) ps.add(a.path);
                final List<String> fps = ps;
                new AlertDialog.Builder(this)
                        .setTitle("Ajouter à « " + it.albumName + " » ?")
                        .setMessage(fps.size() + (fps.size() > 1 ? " dossiers" : " dossier")
                                + (fps.size() == it.albumCands.size() ? " (tous ceux proposés)" : " (cochés)")
                                + " rejoindront l'album. Rien n'est déplacé sur le téléphone.")
                        .setPositiveButton("Ajouter", (d, w) -> {
                            AlbumGroups.add(this, it.albumName, fps);
                            MediaRepo.get().dirty = true;
                            checked.removeAll(fps);
                            toast(fps.size() + " dossier(s) ajouté(s) à « " + it.albumName + " »");
                            analyze();
                        })
                        .setNeutralButton("Ignorer ces propositions", (d, w) -> {
                            Set<String> ig = new HashSet<>(getSharedPreferences("galerie", MODE_PRIVATE).getStringSet("album_sugg_ignore", new HashSet<>()));
                            for (String p0 : fps) ig.add(it.albumName + "|" + p0);
                            getSharedPreferences("galerie", MODE_PRIVATE).edit().putStringSet("album_sugg_ignore", ig).apply();
                            checked.removeAll(fps);
                            analyze();
                        })
                        .setNegativeButton("Annuler", null)
                        .show();
            });
            return;
        }
        ign.setText("Ignorer ce groupe");
        ign.setTextColor(Ui.MUTED);
        if (it.group == null) {
            t.setOnClickListener(null);
            ign.setVisibility(View.GONE);
        } else {
            ign.setVisibility(View.VISIBLE);
            t.setText(it.title + "   ☑ cocher");
            t.setOnClickListener(v -> {
                if (busy) return;
                boolean all = true;
                for (MediaRepo.Album a : it.group.albums) if (!checked.contains(a.path)) { all = false; break; }
                for (MediaRepo.Album a : it.group.albums) { if (all) checked.remove(a.path); else checked.add(a.path); }
                refresh();
            });
            ign.setOnClickListener(v -> {
                FolderMerge.ignore(this, it.group);
                groups.remove(it.group);
                buildItems();
            });
        }
    }

    private LinearLayout makeFolder() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.rect(this, Ui.CARD, 12));
        row.setPadding(0, dp(6), dp(8), dp(6));
        TextView box = new TextView(this);
        box.setTextSize(24);
        box.setGravity(Gravity.CENTER);
        row.addView(box, new LinearLayout.LayoutParams(dp(48), dp(56)));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setTextColor(Ui.TEXT);
        name.setTextSize(15);
        name.setTypeface(null, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        txt.addView(name);
        TextView sub = new TextView(this);
        sub.setTextColor(Ui.MUTED);
        sub.setTextSize(12);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.START);
        txt.addView(sub);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(0, dp(6), 0, 0);
        for (int i = 0; i < 4; i++) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.rect(this, Ui.BG, 6));
            iv.setClipToOutline(true);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(48), dp(48));
            ip.setMargins(0, 0, dp(5), 0);
            strip.addView(iv, ip);
        }
        txt.addView(strip);
        row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
        TextView see = new TextView(this);
        see.setText("Voir");
        see.setTextColor(Ui.ACCENT);
        see.setTextSize(14);
        see.setTypeface(null, Typeface.BOLD);
        see.setPadding(dp(10), dp(10), dp(6), dp(10));
        row.addView(see);
        return row;
    }

    private void bindFolder(LinearLayout row, final MediaRepo.Album a) {
        final boolean on = checked.contains(a.path);
        RecyclerView.LayoutParams lp = (RecyclerView.LayoutParams) row.getLayoutParams();
        lp.setMargins(0, dp(3), 0, dp(3));
        row.setBackground(Ui.rect(this, on ? 0xFF22324D : Ui.CARD, 12));
        TextView box = (TextView) row.getChildAt(0);
        box.setText(on ? "☑" : "☐");
        box.setTextColor(on ? Ui.ACCENT : Ui.MUTED);
        LinearLayout txt = (LinearLayout) row.getChildAt(1);
        ((TextView) txt.getChildAt(0)).setText(a.name + "  ·  " + a.items.size());
        File parent = new File(a.path).getParentFile();
        String alb = AlbumGroups.groupOf(this, a.path);
        ((TextView) txt.getChildAt(1)).setText((parent != null ? parent.getName() + "/" : "") + (alb != null ? "   📚 " + alb : ""));
        LinearLayout strip = (LinearLayout) txt.getChildAt(2);
        for (int i = 0; i < 4; i++) {
            ImageView iv = (ImageView) strip.getChildAt(i);
            if (i < a.items.size()) {
                iv.setVisibility(View.VISIBLE);
                thumbs.load(a.items.get(i), iv);
            } else {
                iv.setImageDrawable(null);
                iv.setVisibility(View.GONE);
            }
        }
        View.OnClickListener toggle = v -> {
            if (busy) return;
            if (checked.contains(a.path)) checked.remove(a.path); else checked.add(a.path);
            refresh();
        };
        box.setOnClickListener(toggle);
        txt.getChildAt(0).setOnClickListener(toggle);
        txt.getChildAt(1).setOnClickListener(toggle);
        strip.setOnClickListener(v -> openFolder(a));
        row.getChildAt(2).setOnClickListener(v -> openFolder(a));
    }
}
