package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renommer avec des mots-clés : les chiffres de fin du nom sont remplacés par les mots choisis.
 * amine_72847282.mp4 + [plage, soiree] → amine_plage_soiree.mp4 ; s'il est déjà pris → amine_plage_soiree_1.mp4, _2…
 * Les mots-clés sont ceux que l'utilisateur a écrits (gardés en mémoire).
 */
public final class KeywordRename {
    private KeywordRename() { }

    public interface Callback { void onPlan(List<String[]> plan); }

    private static final String PREF = "rename_words";
    public static final int MAX_WORDS = 40;
    // chiffres de fin retirés seulement s'ils sont séparés (amine_72847282, amine_2) ou longs (amine72847282) :
    // « amine93 » garde ses chiffres, ils font partie du pseudo
    private static final Pattern PAREN_NUM = Pattern.compile("^(.*?)\\s*\\(\\d+\\)$");   // « amine (00001) »
    private static final Pattern TRAILING_DIGITS = Pattern.compile("^(.*?)(?:[_\\- .]\\d+|\\d{5,})$");

    // ------------------------------------------------------------------ mots enregistrés

    public static List<String> words(Context c) {
        String s = c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getString(PREF, "");
        List<String> out = new ArrayList<>();
        for (String w : s.split("\n")) if (!w.trim().isEmpty() && !out.contains(w.trim())) out.add(w.trim());
        sort(out);
        return out;
    }

    /** Ordre alphabétique, sans tenir compte des majuscules ni des accents. */
    static void sort(List<String> l) {
        final java.text.Collator col = java.text.Collator.getInstance(Locale.FRENCH);
        col.setStrength(java.text.Collator.PRIMARY);
        Collections.sort(l, (a, b) -> {
            int c = col.compare(a, b);
            return c != 0 ? c : a.compareTo(b);
        });
    }

    static void saveWords(Context c, List<String> w) {
        sort(w); // la liste passée est rangée elle aussi (les grilles restent dans l'ordre)
        StringBuilder sb = new StringBuilder();
        for (String x : w) sb.append(x).append('\n');
        c.getSharedPreferences("galerie", Context.MODE_PRIVATE).edit().putString(PREF, sb.toString()).apply();
    }

    /** Mots utilisés récemment (le plus récent en premier). */
    public static List<String> recent(Context c) {
        String s = c.getSharedPreferences("galerie", Context.MODE_PRIVATE).getString("rename_recent", "");
        List<String> out = new ArrayList<>();
        for (String w : s.split("\n")) if (!w.trim().isEmpty() && !out.contains(w.trim())) out.add(w.trim());
        return out;
    }

    /** Remonte ces mots en tête des récents (12 gardés). */
    public static void touchRecent(Context c, List<String> used) {
        if (used == null || used.isEmpty()) return;
        List<String> r = recent(c);
        for (int i = used.size() - 1; i >= 0; i--) { r.remove(used.get(i)); r.add(0, used.get(i)); }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < r.size() && i < 12; i++) sb.append(r.get(i)).append('\n');
        c.getSharedPreferences("galerie", Context.MODE_PRIVATE).edit().putString("rename_recent", sb.toString()).apply();
    }

    /** Nettoie un mot : espaces → « _ », caractères interdits retirés. */
    static String clean(String w) {
        String s = w.trim().replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]", "").replaceAll("\\s+", "_");
        while (s.startsWith(".")) s = s.substring(1);
        return s;
    }

    // ------------------------------------------------------------------ calcul des noms

    /**
     * Garde le début du nom (le pseudo) : retire les chiffres de fin et les mots-clés déjà mis
     * (amine_72847282 → amine ; amine (00001)_plage → amine (00001)). Le premier morceau n'est jamais retiré.
     */
    static String prefix(String base, List<String> known) {
        String p = base;
        boolean changed = true;
        while (changed && !p.isEmpty()) {
            changed = false;
            Matcher m = TRAILING_DIGITS.matcher(p);
            if (m.matches()) { p = m.group(1); changed = true; continue; }
            for (String k : known) {
                if (k.isEmpty()) continue;
                int cut = p.length() - k.length() - 1;
                if (cut > 0 && p.regionMatches(true, cut + 1, k, 0, k.length()) && "_- .".indexOf(p.charAt(cut)) >= 0) {
                    p = p.substring(0, cut);
                    changed = true;
                    break;
                }
            }
        }
        return p;
    }

    /** Mots-clés déjà présents à la fin du nom, dans l'ordre (amine_plage_soiree_1 → [plage, soiree]). */
    public static List<String> wordsIn(String fileName, List<String> known) {
        int dot = fileName.lastIndexOf('.');
        String p = dot > 0 ? fileName.substring(0, dot) : fileName;
        List<String> found = new ArrayList<>();
        boolean changed = true;
        while (changed && !p.isEmpty()) {
            changed = false;
            Matcher pn = PAREN_NUM.matcher(p);
            if (pn.matches()) { p = pn.group(1); changed = true; continue; }
            Matcher m = TRAILING_DIGITS.matcher(p);
            if (m.matches()) { p = m.group(1); changed = true; continue; }
            for (String k : known) {
                if (k.isEmpty()) continue;
                int cut = p.length() - k.length() - 1;
                if (cut > 0 && p.regionMatches(true, cut + 1, k, 0, k.length()) && "_- .".indexOf(p.charAt(cut)) >= 0) {
                    found.add(0, k);
                    p = p.substring(0, cut);
                    changed = true;
                    break;
                }
            }
        }
        return found;
    }

    /** Nouveau nom de base (sans extension), avant numérotation. */
    static String newBase(String base, List<String> chosen, List<String> known) {
        String p = prefix(base, known);
        if (chosen.isEmpty()) return p.isEmpty() ? base : p;   // plus aucun mot : on garde juste le pseudo
        String words = android.text.TextUtils.join("_", chosen);
        return p.isEmpty() ? words : p + "_" + words;
    }

    /**
     * Plan [ancien chemin, nouveau chemin] pour chaque fichier (du plus ancien au plus récent, pour que _1, _2… suivent
     * l'ordre des dates). Les fichiers déjà au bon nom sont laissés tels quels.
     */
    public static List<String[]> plan(List<MediaItem> items, List<String> chosen, List<String> known) {
        return planWith(items, base -> newBase(base, chosen, known));
    }

    /** Ajoute des mots à ceux déjà présents (amine_plage + soiree → amine_plage_soiree ; amine_7284 + plage → amine_plage). */
    public static List<String[]> planAppend(List<MediaItem> items, List<String> toAdd, List<String> known) {
        return planWith(items, base -> appendBase(base, toAdd, known));
    }

    static String appendBase(String base, List<String> toAdd, List<String> known) {
        List<String> merged = new ArrayList<>(wordsIn(base, known));
        for (String w : toAdd) {
            boolean has = false;
            for (String x : merged) if (x.equalsIgnoreCase(w)) { has = true; break; }
            if (!has) merged.add(w);
        }
        return newBase(base, merged, known);
    }

    /** Retire des mots déjà présents ; les autres mots sont gardés. Fichiers sans ces mots : inchangés. */
    public static List<String[]> planRemove(List<MediaItem> items, List<String> toRemove, List<String> known) {
        return planWith(items, base -> removeBase(base, toRemove, known));
    }

    /**
     * Retire chaque mot où qu'il soit dans le nom (comme morceau entier, sans tenir compte des majuscules),
     * sauf le premier morceau (le pseudo). amine_plage_x_soiree_2 − plage → amine_x_soiree (puis renumérotation).
     */
    static String removeBase(String base, List<String> toRemove, List<String> known) {
        String b = base;
        for (String w : toRemove) {
            if (w == null || w.isEmpty()) continue;
            Pattern p = Pattern.compile("[_\\- .]" + Pattern.quote(w) + "(?=$|[_\\- .])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            b = p.matcher(b).replaceAll("");
        }
        if (b.equals(base)) return base;                           // aucun de ces mots : on ne touche pas
        b = b.replaceAll("[_\\- .]{2,}", "_").replaceAll("^[_\\- .]+|[_\\- .]+$", "");
        b = b.replaceAll("[_\\- ]\\d{1,3}$", "");                    // ancienne numérotation _1, _2… (refaite ensuite)
        return b.isEmpty() ? base : b;
    }

    private static List<String[]> planWith(List<MediaItem> items, java.util.function.Function<String, String> rule) {
        List<MediaItem> sorted = new ArrayList<>(items);
        Collections.sort(sorted, (a, b) -> Long.compare(a.date, b.date));
        Set<String> taken = new HashSet<>();   // noms (minuscules) déjà attribués dans ce lot
        List<String[]> out = new ArrayList<>();
        for (MediaItem m : sorted) {
            File src = new File(m.path);
            File dir = src.getParentFile();
            if (dir == null) continue;
            String name = src.getName();
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name;
            String ext = dot > 0 ? name.substring(dot) : "";
            String nb = rule.apply(base);
            if (nb.equals(base)) continue;                         // rien à changer pour ce fichier
            String cand = nb + ext;
            int n = 0;
            while (true) {
                File f = new File(dir, cand);
                String key = f.getAbsolutePath().toLowerCase(Locale.ROOT);
                boolean self = key.equals(m.path.toLowerCase(Locale.ROOT));
                boolean busy = taken.contains(key) || (!self && f.exists());
                if (!busy) break;
                n++;
                cand = nb + "_" + n + ext;
            }
            File dst = new File(dir, cand);
            taken.add(dst.getAbsolutePath().toLowerCase(Locale.ROOT));
            if (!dst.getAbsolutePath().equals(m.path)) out.add(new String[]{m.path, dst.getAbsolutePath()});
        }
        return out;
    }

    // ------------------------------------------------------------------ fenêtre

    /** Fenêtre de choix : toucher les mots dans l'ordre voulu, en ajouter, voir l'aperçu, puis renommer. */
    public static void show(final Activity a, final List<MediaItem> items, final Callback cb) {
        final List<String> chosen = new ArrayList<>();
        final List<String> all = words(a);
        final boolean[] removeMode = {false};

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4));

        // deux modes : ajouter (remplace les chiffres) / retirer des mots déjà dans les noms
        LinearLayout modes = new LinearLayout(a);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        final TextView mAdd = new TextView(a), mDel = new TextView(a);
        for (TextView mv : new TextView[]{mAdd, mDel}) {
            mv.setGravity(Gravity.CENTER);
            mv.setTextSize(15);
            mv.setTypeface(null, Typeface.BOLD);
            mv.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1);
            ml.setMargins(Ui.dp(a, 2), 0, Ui.dp(a, 2), Ui.dp(a, 8));
            modes.addView(mv, ml);
        }
        mAdd.setText("Ajouter des mots");
        mDel.setText("Retirer des mots");
        box.addView(modes);

        final TextView hint = new TextView(a);
        hint.setTextColor(Ui.MUTED);
        hint.setTextSize(13);
        box.addView(hint);
        final TextView removeAll = new TextView(a);
        removeAll.setText("Tout retirer (tous les mots-clés)");
        removeAll.setTextColor(0xFFFF8A8A);
        removeAll.setTextSize(14);
        removeAll.setTypeface(null, Typeface.BOLD);
        removeAll.setPadding(0, Ui.dp(a, 8), 0, 0);
        box.addView(removeAll);

        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        box.addView(list);

        LinearLayout addRow = new LinearLayout(a);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(a);
        input.setHint("Nouveau mot-clé");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.MUTED);
        addRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        Button add = new Button(a, null, android.R.attr.borderlessButtonStyle);
        add.setText("Ajouter");
        add.setAllCaps(false);
        add.setTextColor(Ui.ACCENT);
        addRow.addView(add, new LinearLayout.LayoutParams(-2, -2));
        box.addView(addRow);
        final View addRowView = addRow;

        final TextView order = new TextView(a);
        order.setTextColor(Ui.TEXT);
        order.setTextSize(14);
        order.setTypeface(null, Typeface.BOLD);
        order.setPadding(0, Ui.dp(a, 10), 0, 0);
        box.addView(order);
        final TextView preview = new TextView(a);
        preview.setTextSize(13);
        preview.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
        box.addView(preview);

        final Runnable[] redraw = new Runnable[1];
        redraw[0] = () -> {
            boolean rm = removeMode[0];
            mAdd.setBackground(Ui.rect(a, rm ? Ui.CARD : Ui.ACCENT, 12));
            mAdd.setTextColor(rm ? Ui.TEXT : 0xFF0F1115);
            mDel.setBackground(Ui.rect(a, rm ? 0xFFFF6B6B : Ui.CARD, 12));
            mDel.setTextColor(rm ? 0xFF0F1115 : Ui.TEXT);
            hint.setText(rm ? "Touchez les mots à retirer des noms. Les autres mots sont gardés ; les fichiers sans ces mots ne changent pas."
                    : "Touchez vos mots-clés dans l'ordre voulu. Ils remplacent les chiffres de fin et s'ajoutent aux mots déjà présents.");
            removeAll.setVisibility(rm ? View.VISIBLE : View.GONE);
            input.setHint(rm ? "Mot à retirer (même s'il n'est pas dans la liste)" : "Nouveau mot-clé");
            list.removeAllViews();
            if (all.isEmpty()) {
                TextView e = new TextView(a);
                e.setText("Aucun mot-clé pour l'instant : écrivez-en un ci-dessous puis « Ajouter ».");
                e.setTextColor(Ui.MUTED);
                e.setTextSize(13);
                list.addView(e);
            }
            for (final String w : all) {
                final int pos = chosen.indexOf(w);
                TextView row = new TextView(a);
                int on = rm ? 0xFFFF6B6B : Ui.ACCENT;
                row.setText((pos >= 0 ? (rm ? "✕   " : (pos + 1) + "   ") : "○   ") + w);
                row.setTextSize(16);
                row.setTextColor(pos >= 0 ? on : Ui.TEXT);
                row.setTypeface(null, pos >= 0 ? Typeface.BOLD : Typeface.NORMAL);
                row.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
                row.setBackground(Ui.rect(a, pos >= 0 ? (on & 0x00FFFFFF) | 0x33000000 : Ui.CARD, 10));
                row.setOnClickListener(v -> {
                    if (!chosen.remove(w)) chosen.add(w);
                    redraw[0].run();
                });
                row.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(a)
                            .setMessage("Supprimer le mot-clé « " + w + " » de la liste ?")
                            .setPositiveButton("Supprimer", (d, x) -> {
                                all.remove(w);
                                chosen.remove(w);
                                saveWords(a, all);
                                redraw[0].run();
                            })
                            .setNegativeButton("Annuler", null)
                            .show();
                    return true;
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, Ui.dp(a, 2), 0, Ui.dp(a, 2));
                list.addView(row, lp);
            }
            if (chosen.isEmpty()) {
                order.setText(rm ? "À retirer : aucun" : "Mots choisis : aucun");
                preview.setText("");
            } else {
                order.setText(rm ? "À retirer : " + android.text.TextUtils.join(", ", chosen)
                        : "Mots choisis : " + android.text.TextUtils.join(" → ", chosen));
                // aperçu calculé sur quelques fichiers seulement (rapide même avec des milliers)
                List<MediaItem> sample = items.size() > 200 ? items.subList(0, 200) : items;
                List<String[]> p = rm ? planRemove(sample, chosen, all) : planAppend(sample, chosen, all);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(3, p.size()); i++) {
                    sb.append(new File(p.get(i)[0]).getName()).append("\n   → ").append(new File(p.get(i)[1]).getName()).append('\n');
                }
                if (items.size() > 3) sb.append("… ").append(items.size()).append(" fichiers au total");
                if (p.isEmpty()) sb.append(rm ? "Ces fichiers ne contiennent pas ces mots." : "Ces fichiers ont déjà ce nom.");
                preview.setText(sb.toString().trim());
                preview.setTextColor(0xFF6FD08C);
            }
        };
        mAdd.setOnClickListener(v -> { removeMode[0] = false; chosen.clear(); redraw[0].run(); });
        mDel.setOnClickListener(v -> { removeMode[0] = true; chosen.clear(); redraw[0].run(); });
        removeAll.setOnClickListener(v -> {
            chosen.clear();
            chosen.addAll(all);
            redraw[0].run();
        });
        add.setOnClickListener(v -> {
            String w = clean(input.getText().toString());
            if (w.isEmpty()) return;
            if (removeMode[0]) {                                   // retirer : juste pour cette fois
                if (!chosen.contains(w)) chosen.add(w);
                input.setText("");
                redraw[0].run();
                return;
            }
            if (!all.contains(w) && all.size() >= MAX_WORDS) { Toast.makeText(a, MAX_WORDS + " mots-clés au maximum", Toast.LENGTH_SHORT).show(); return; }
            if (!all.contains(w)) { all.add(w); saveWords(a, all); }
            if (!chosen.contains(w)) chosen.add(w);
            input.setText("");
            redraw[0].run();
        });
        redraw[0].run();

        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        final AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle("Renommer " + items.size() + (items.size() > 1 ? " fichiers" : " fichier"))
                .setView(sv)
                .setPositiveButton("Renommer", null)
                .setNegativeButton("Annuler", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            // un mot tapé mais pas encore « Ajouté » compte aussi
            String typed = clean(input.getText().toString());
            if (!typed.isEmpty() && removeMode[0]) {
                if (!chosen.contains(typed)) chosen.add(typed);
            } else if (!typed.isEmpty()) {
                if (!all.contains(typed)) { all.add(typed); saveWords(a, all); }
                if (!chosen.contains(typed)) chosen.add(typed);
            }
            if (chosen.isEmpty()) { Toast.makeText(a, "Choisissez au moins un mot-clé", Toast.LENGTH_SHORT).show(); return; }
            List<String[]> p = removeMode[0] ? planRemove(items, chosen, all) : planAppend(items, chosen, all);
            for (String[] x : p) {
                if (new File(x[1]).getName().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 250) {
                    Toast.makeText(a, "Nom trop long : retirez un mot", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            dlg.dismiss();
            if (p.isEmpty()) { Toast.makeText(a, removeMode[0] ? "Aucun fichier ne contient ces mots" : "Rien à renommer", Toast.LENGTH_SHORT).show(); return; }
            cb.onPlan(p);
        }));
        dlg.show();
    }

    /** Réglages : voir, ajouter et supprimer ses mots-clés. */
    public static void manage(final Activity a) {
        final List<String> all = words(a);
        final String[] arr = all.toArray(new String[0]);
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle("Mots-clés de renommage")
                .setPositiveButton("Ajouter…", (d, w) -> {
                    final EditText et = new EditText(a);
                    et.setSingleLine(true);
                    et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                    LinearLayout pad = new LinearLayout(a);
                    pad.setPadding(Ui.dp(a, 20), Ui.dp(a, 8), Ui.dp(a, 20), 0);
                    pad.addView(et, new LinearLayout.LayoutParams(-1, -2));
                    new AlertDialog.Builder(a)
                            .setTitle("Nouveau mot-clé")
                            .setView(pad)
                            .setPositiveButton("Ajouter", (d2, w2) -> {
                                String x = clean(et.getText().toString());
                                if (!x.isEmpty() && !all.contains(x)) {
                                    if (all.size() >= MAX_WORDS) Toast.makeText(a, MAX_WORDS + " mots-clés au maximum", Toast.LENGTH_SHORT).show();
                                    else { all.add(x); saveWords(a, all); }
                                }
                                manage(a);
                            })
                            .setNegativeButton("Annuler", (d2, w2) -> manage(a))
                            .show();
                })
                .setNegativeButton("Fermer", null);
        if (arr.length == 0) b.setMessage("Aucun mot-clé. Touchez « Ajouter… ».");
        else b.setItems(arr, (d, w) -> new AlertDialog.Builder(a)
                .setMessage("Supprimer « " + arr[w] + " » ?")
                .setPositiveButton("Supprimer", (d2, w2) -> {
                    all.remove(arr[w]);
                    saveWords(a, all);
                    manage(a);
                })
                .setNegativeButton("Annuler", (d2, w2) -> manage(a))
                .show());
        b.show();
    }
}
