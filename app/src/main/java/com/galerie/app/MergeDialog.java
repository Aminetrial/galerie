package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Fenêtre de fusion : on touche le dossier à garder (miniature, nombre d'éléments, emplacement),
 * et on peut changer le nom final (le dossier gardé est alors renommé après la fusion).
 */
public final class MergeDialog {
    private MergeDialog() { }

    public interface Callback {
        /** newName = null si le nom du dossier gardé ne change pas. */
        void onMerge(String targetPath, String newName);
    }

    public static void show(final Activity a, ThumbLoader thumbs, List<MediaRepo.Album> in, final Callback cb) {
        final List<MediaRepo.Album> albums = new ArrayList<>(in);
        if (albums.size() < 2) return;
        Collections.sort(albums, (x, y) -> y.items.size() - x.items.size()); // le plus rempli d'abord = choix par défaut
        int total = 0;
        for (MediaRepo.Album al : albums) total += al.items.size();
        final int fTotal = total;
        final int[] pick = {0};

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4));

        TextView hint = new TextView(a);
        hint.setText("Touchez le dossier à garder : le contenu des autres y sera déplacé, puis les dossiers vidés seront supprimés.");
        hint.setTextColor(Ui.MUTED);
        hint.setTextSize(13);
        hint.setPadding(0, 0, 0, Ui.dp(a, 8));
        box.addView(hint);

        final List<LinearLayout> rows = new ArrayList<>();
        final EditText name = new EditText(a);
        final TextView summary = new TextView(a);

        for (int i = 0; i < albums.size(); i++) {
            final MediaRepo.Album al = albums.get(i);
            final int idx = i;
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(a, 8), Ui.dp(a, 6), Ui.dp(a, 8), Ui.dp(a, 6));
            TextView radio = new TextView(a);
            radio.setTextSize(20);
            radio.setGravity(Gravity.CENTER);
            row.addView(radio, new LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 48)));
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.rect(a, Ui.BG, 8));
            iv.setClipToOutline(true);
            if (al.cover() != null && thumbs != null) thumbs.load(al.cover(), iv);
            else { iv.setImageResource(R.drawable.ic_folder); iv.setColorFilter(Ui.MUTED); }
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 48));
            ip.setMargins(Ui.dp(a, 4), 0, Ui.dp(a, 10), 0);
            row.addView(iv, ip);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView t1 = new TextView(a);
            t1.setText(al.name);
            t1.setTextColor(Ui.TEXT);
            t1.setTextSize(15);
            t1.setTypeface(null, Typeface.BOLD);
            t1.setSingleLine(true);
            t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t1);
            TextView t2 = new TextView(a);
            File parent = new File(al.path).getParentFile();
            t2.setText(al.items.size() + (al.items.size() > 1 ? " éléments" : " élément") + (parent != null ? "  ·  " + parent.getName() + "/" : ""));
            t2.setTextColor(Ui.MUTED);
            t2.setTextSize(12);
            t2.setSingleLine(true);
            col.addView(t2);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            row.setOnClickListener(v -> {
                pick[0] = idx;
                name.setText(al.name);
                name.setSelection(name.getText().length());
                paint(a, rows, pick[0]);
            });
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.setMargins(0, Ui.dp(a, 3), 0, Ui.dp(a, 3));
            box.addView(row, rp);
            rows.add(row);
        }

        TextView lbl = new TextView(a);
        lbl.setText("NOM DU DOSSIER FINAL (modifiable)");
        lbl.setTextColor(Ui.ACCENT);
        lbl.setTextSize(12);
        lbl.setTypeface(null, Typeface.BOLD);
        lbl.setPadding(0, Ui.dp(a, 14), 0, 0);
        box.addView(lbl);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setTextColor(Ui.TEXT);
        name.setText(albums.get(0).name);
        box.addView(name, new LinearLayout.LayoutParams(-1, -2));
        summary.setTextSize(13);
        summary.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 4));
        box.addView(summary);

        final Set<String> selectedPaths = new HashSet<>();
        for (MediaRepo.Album al : albums) selectedPaths.add(al.path);
        final Runnable update = () -> {
            String err = problem(albums.get(pick[0]), name.getText().toString().trim(), selectedPaths);
            String n = name.getText().toString().trim();
            boolean renamed = !n.equals(albums.get(pick[0]).name);
            if (err != null) {
                summary.setText(err);
                summary.setTextColor(0xFFFF8A8A);
            } else {
                summary.setText(fTotal + " éléments réunis dans « " + n + " »"
                        + (renamed ? "\n(le dossier « " + albums.get(pick[0]).name + " » sera renommé)" : ""));
                summary.setTextColor(0xFF6FD08C);
            }
        };
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { update.run(); }
        });
        paint(a, rows, 0);
        update.run();

        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        final AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle("Fusionner " + albums.size() + " dossiers")
                .setView(sv)
                .setPositiveButton("Fusionner", null)
                .setNegativeButton("Annuler", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            MediaRepo.Album target = albums.get(pick[0]);
            String n = name.getText().toString().trim();
            String err = problem(target, n, selectedPaths);
            if (err != null) { android.widget.Toast.makeText(a, err, android.widget.Toast.LENGTH_SHORT).show(); return; }
            dlg.dismiss();
            cb.onMerge(target.path, n.equals(target.name) ? null : n);
        }));
        dlg.show();
    }

    private static void paint(Activity a, List<LinearLayout> rows, int sel) {
        for (int i = 0; i < rows.size(); i++) {
            boolean on = i == sel;
            LinearLayout r = rows.get(i);
            r.setBackground(Ui.rect(a, on ? Ui.accentA(0x33) : Ui.CARD, 12));
            TextView radio = (TextView) r.getChildAt(0);
            radio.setText(on ? "◉" : "○");
            radio.setTextColor(on ? Ui.ACCENT : Ui.MUTED);
        }
    }

    /** Problème avec le nom final, ou null si tout va bien. */
    private static String problem(MediaRepo.Album target, String n, Set<String> selected) {
        if (!FileUtil.isValidName(n)) return "Nom invalide";
        if (n.equals(target.name)) return null;
        File parent = new File(target.path).getParentFile();
        if (parent == null) return "Renommage impossible";
        File dst = new File(parent, n);
        // un dossier du même nom existe déjà ici et ne fait pas partie de la fusion
        if (dst.exists() && !selected.contains(dst.getAbsolutePath()) && !dst.getAbsolutePath().equalsIgnoreCase(target.path)) {
            return "Un dossier « " + n + " » existe déjà à cet endroit";
        }
        return null;
    }
}
