package com.galerie.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.widget.ScrollView;
import android.widget.TextView;

/** Fenêtre « Boutons et gestes » : explique toutes les commandes. */
public final class Guide {
    private Guide() { }

    private static final String[][] SECTIONS = {
            {"Dans la galerie",
                    "Toucher une miniature|l'ouvre en plein écran",
                    "Appui long|sélectionne (puis supprimer, déplacer, partager… en haut)",
                    "Appui long puis glisser|coche (ou décoche) tout ce que le doigt survole ; près du bord, la liste défile toute seule",
                    "« Sélectionner » à droite d'une date|coche toutes les photos de ce jour (toucher à nouveau pour décocher)",
                    "⋮ → Affichage|dossiers en liste ou en grille 3/4/5 colonnes ; photos en grille ou en liste détaillée",
                    "Appui long sur un dossier|sélectionne plusieurs dossiers : supprimer (avec ou sans leurs photos), déplacer, épingler",
                    "⋮ à droite d'un dossier|épingler en haut (📌), renommer, déplacer, supprimer, ou voir la taille complète du dossier",
                    "Loupe|cherche un dossier ou un fichier par son nom",
                    "Bouton aléatoire (en haut)|ouvre un média au hasard et active le mode aléatoire",
                    "♥ (en haut)|affiche tous vos favoris ; en sélection, ⋮ → Ajouter aux favoris",
                    "Réglages → Trier par pseudo|un dossier proposé par pseudo (barre de recherche des pseudos, 📁 pour fusionner ou choisir n'importe quel dossier avec recherche, ✎ pour renommer) ; « Ranger » par ligne ; les nouvelles captures sont lues automatiquement",
                    "⋮ → Rechercher dans les images|par un mot écrit sur l'image, par le contenu (plage, chien, voiture…) ou « Chercher avec une image » ; lancez d'abord l'analyse (une seule fois)",
                    "Lecteur ⋮ → Images qui ressemblent|retrouve les copies, recadrages et photos au même contenu",
                    "Masquer (coffre-fort)|en sélection ⋮, ou ⋮ d'un dossier : les éléments disparaissent de la galerie ; Réglages → Coffre-fort les montre après le code de déverrouillage du téléphone",
                    "Corbeille (⋮ ou Réglages)|tout ce qui est supprimé reste 30 jours : restaurer ou supprimer définitivement"},
            {"Dans le lecteur",
                    "Toucher l'écran|affiche ou masque les boutons",
                    "Appui long sur l'image|demi-panneau des mots-clés (40 max) : barre « Chercher un mot-clé », mots récents en premier ; toucher un mot l'ajoute au nom (il passe en bleu ✓), retoucher le retire ; OK pour renommer",
                    "♥ (en haut)|ajoute ou retire le média des favoris",
                    "Glisser vers la gauche|média suivant",
                    "Glisser vers la droite|média précédent",
                    "Glisser vers le bas|ferme le lecteur",
                    "Pincer (photo)|zoome ; un double-tap revient à la taille normale",
                    "Double-tap à droite|favori (par défaut) ; réglable dans Réglages → Lecture",
                    "Double-tap à gauche|aller de l'avant : média suivant, ou au hasard si l'aléatoire est activé (par défaut)",
                    "Inverser gauche/droite|Réglages → Lecture : échange les deux actions"},
            {"Barre du lecteur",
                    "⏮ / ⏭|précédent / suivant (en mode aléatoire : ⏮ revient au média vu juste avant)",
                    "−10 / +10 (vidéo)|recule ou avance de 10 secondes ; ⋮ → Relancer la vidéo pour repartir du début",
                    "⏯|lecture / pause (y compris pour le passage automatique des images)",
                    "Aléatoire|bleu = activé : suivant et fin de vidéo ouvrent un média au hasard ; appui long = vidéos seulement, photos seulement ou les deux",
                    "🗑 (à droite)|met à la corbeille en 1 clic ; « ANNULER » reste affiché 6 secondes"},
            {"Menu ⋮ du lecteur",
                    "Partager|envoie le fichier vers une autre application",
                    "Déplacer vers…|choisit ou crée un dossier de destination",
                    "Propriétés|nom, dossier, taille et date du fichier",
                    "Rogner la photo…|cadre déplaçable (coins et bords), formats Libre / Original / 1:1 / 4:3 / 3:4 / 16:9 / 9:16 ; enregistre une copie ou remplace l'original",
                    "Image par image…|une pellicule à faire défiler sous la vidéo : « 1 par seconde » ou « Toutes les images » ; ‹ et › avancent d'une seule image ; « Enregistrer » garde une copie de l'image affichée (JPEG, taille d'origine) dans le dossier de la vidéo",
                    "Couper la vidéo…|choisit le début et la fin (poignées, ou « Début ici » / « Fin ici » pendant la lecture) ; coupe sans perte de qualité, le début peut reculer jusqu'à l'image clé précédente",
                    "Remplacer l'original|l'ancien fichier va à la corbeille (30 jours) : on peut le restaurer",
                    "Ne plus choisir à chaque fois|Réglages → Rogner et couper → Enregistrement : toujours une copie, ou toujours remplacer"},
    };

    public static void show(Activity a) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (String[] sec : SECTIONS) {
            if (sb.length() > 0) sb.append("\n");
            int st = sb.length();
            sb.append(sec[0].toUpperCase(java.util.Locale.ROOT)).append("\n");
            sb.setSpan(new StyleSpan(Typeface.BOLD), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(Ui.ACCENT), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            for (int i = 1; i < sec.length; i++) {
                String[] kv = sec[i].split("\\|", 2);
                int s2 = sb.length();
                sb.append(kv[0]);
                sb.setSpan(new StyleSpan(Typeface.BOLD), s2, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.append(" : ").append(kv[1]).append("\n");
            }
        }
        TextView tv = new TextView(a);
        tv.setText(sb);
        tv.setTextSize(14);
        tv.setLineSpacing(0, 1.15f);
        int pad = Ui.dp(a, 20);
        tv.setPadding(pad, Ui.dp(a, 8), pad, Ui.dp(a, 8));
        ScrollView sv = new ScrollView(a);
        sv.addView(tv);
        new AlertDialog.Builder(a)
                .setTitle("Boutons et gestes")
                .setView(sv)
                .setPositiveButton("Compris", null)
                .show();
    }
}
