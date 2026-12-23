# Galerie — photos et vidéos (Android)

Application Android simple pour parcourir, regarder et ranger ses photos et vidéos.
L'APK est compilé automatiquement par GitHub Actions et publié dans les **Releases** à chaque envoi de code.

## Fonctions

Barre du bas : **📁 Albums · 🎬 Vidéos · 🖼️ Photos · ⚙️ Réglages**

- **📁 Albums (accueil)** : tous les dossiers (liste : couverture, nom, nombre, ⋮ pour renommer/déplacer/supprimer)
- **🎬 Vidéos** : seulement les dossiers qui contiennent des vidéos (ou toutes les vidéos en grille, par date)
- **🖼️ Photos** : toutes les photos en grille par date, vidéos exclues par défaut ; menu ⋮ → « Inclure les vidéos » ; « Afficher par dossiers » pour la vue dossiers
- **⚙️ Réglages** : taille de la grille, vidéos dans Photos, vues, nouvel album, actualiser
- Menu ⋮ → Sélectionner (ou appui long) : supprimer, déplacer, renommer plusieurs éléments
- 🔍 recherche (albums + fichiers) · 🔀 lecture aléatoire
- **Format original** : miniatures entières (sans rogner), réglable (menu ⋮ → Miniatures, ou Réglages). Le lecteur affiche toujours l'image / la vidéo en entier.
- **Mode aléatoire** : bouton 🔀 dans le lecteur, ou ⚙️ Réglages (même réglage).
- **Tri** (menu ⋮ → Trier…, ou Réglages) : date, date de modification, taille (stockage), nom (alphabétique) + « ⇅ Inverser l'ordre ». S'applique aux photos, vidéos et albums.

**Lecteur photo / vidéo** : menu ⋮ en haut à droite (Partager, Déplacer vers…, Supprimer, Propriétés) ; le nom et le dossier du fichier sont dans Propriétés. Une seule barre de commandes : ↻ relancer · ⏮ précédent · ⏯ · ⏭ suivant · 🔀 aléatoire (activé ou non)
- Aléatoire activé : ⏭ / glisser gauche / fin de vidéo / fin du délai d'une image = élément au hasard (sans répétition) ; ⏮ / glisser droite = revenir à l'élément vu avant
- Aléatoire désactivé : suivant / précédent dans l'ordre de la liste affichée (tout, un dossier, une recherche)
- Fin de vidéo : passe au suivant (ou au hasard). Images : Réglages → « Passage automatique des images » (désactivé, 5 s, 10 s)
- Barre de progression (vidéo) · double-tap droite = +10 s, double-tap gauche = média suivant (réglable : -10 s / suivant / rien) · glisser = précédent/suivant · glisser vers le bas = fermer

## Publier avec Termux

```bash
termux-setup-storage                 # une seule fois : accès au dossier Téléchargements
pkg install -y unzip
cp ~/storage/downloads/galerie.zip ~ && cd ~ && unzip -o galerie.zip
cd galerie
bash publier.sh
```

Le script installe `git` et `gh`, vous connecte à GitHub, crée le dépôt `galerie`,
envoie le code, attend la compilation puis télécharge l'APK dans Téléchargements.

Pour publier une nouvelle version après une modification : `bash publier.sh` à nouveau.
Chaque envoi crée une Release `v1.0.N` contenant `Galerie-v1.0.N.apk`.

## Première ouverture

Android demande l'autorisation **« Accès à tous les fichiers »** : activez-la pour la Galerie
(nécessaire pour renommer, déplacer et supprimer).

## Note sur la signature

L'APK est signé avec `app/galerie.keystore` (inclus dans le projet) pour que les mises à jour
s'installent par-dessus l'ancienne version. Pour un usage personnel c'est suffisant ;
si le dépôt est public, n'importe qui pourrait signer un APK « Galerie » avec cette clé.

## Apparence (v14)
Thème sombre bleu, icônes vectorielles (barre du bas, lecteur), icône adaptative (Android 13 : icône monochrome), écran de démarrage, miniatures arrondies avec badge durée, fondus, retour haptique, plein écran immersif dans le lecteur.

## v17 — interface réécrite
Nouvelle MainActivity (barre du haut maison, recherche intégrée, sélection avec suppression / déplacement / renommage, menus ⋮), thème sans ActionBar, réglages en cartes, journal de diagnostic dans Réglages.

## v20 — correctif du blocage
Cause trouvée grâce au journal : le tri par nom utilisait une expression régulière à chaque comparaison (plusieurs centaines de milliers de fois) sur le fil principal → « L'application ne répond pas ». Le tri est maintenant sans regex, fait en arrière-plan et mis en cache.

## v24 — confort d'utilisation
- Réglages réorganisés en sections (Affichage, Lecture, Onglets, Organisation, Aide), chaque option expliquée en une phrase, interrupteurs pour les réglages oui/non.
- « Boutons et gestes » : guide complet (Réglages → Aide, ou ⋮ dans le lecteur).
- Zoom par pincement sur les photos (jusqu'à ×5), glisser pour se déplacer, double-tap pour revenir.
- Astuce affichée une seule fois à la première ouverture du lecteur.
- Descriptions d'accessibilité sur tous les boutons-icônes ; « À propos » avec mention de confidentialité (aucun accès Internet).

## v25 — déplacement : grand sélecteur de dossiers
Plein écran : liste de tous vos albums dès l'ouverture, navigation dossier par dossier (« Parcourir tout le stockage »), recherche dans tous les dossiers du téléphone, bouton « Choisir » sur chaque ligne, « Choisir ce dossier » en bas, création de dossier au bon endroit, nombre d'éléments affiché pour les dossiers connus. Utilisé pour déplacer des médias (galerie et lecteur) et des dossiers.

## v27 — sélecteur de dossier « comme une vraie galerie »
Titre centré, bouton « Nouveau dossier » et loupe en haut ; chaque album avec sa miniature (format d'origine), son nom, son nombre d'éléments et son chemin ; toucher un album le choisit directement. La loupe ouvre la recherche instantanée dans les albums (dossiers contenant des médias ; les autres via « Parcourir tout le stockage »).

## v29 — nouveau lecteur (maquette validée)
- Média au maximum de la taille de l'écran : barres fines, dégradés réduits.
- Une seule ligne de commandes en bas : ↻ ⏮ ⏯ ⏭ 🔀 puis 🗑 **Supprimer** à droite ; barre de progression au-dessus pour les vidéos.
- Barre du haut : ←, nom du fichier et dossier, position, ⋮ (Partager, Déplacer vers…, Propriétés, Boutons et gestes).
- Suppression en 1 clic sans confirmation : le média suivant s'affiche aussitôt avec un bandeau « supprimé · ANNULER ». Le fichier n'est réellement effacé qu'au bout de 6 s, à la prochaine suppression ou à la fermeture du lecteur.

## v30 — nouveau dossier toujours dans la galerie
Depuis le sélecteur de dossiers (déplacer), « Nouveau dossier » crée désormais le dossier dans Pictures (au niveau de la galerie), même si vous parcouriez un autre dossier. Le sélecteur revient à la liste des albums où le nouveau dossier apparaît en premier, et l'onglet Albums se met à jour à la fermeture.

## v31 — corbeille (30 jours)
- Tout ce qui est supprimé (lecteur 🗑, sélection, dossier) va dans une corbeille : dossier caché `.Galerie-corbeille` du stockage interne (avec `.nomedia`), index `index.tsv` (chemin d'origine, date, taille).
- Écran Corbeille (⋮ de la galerie, ou Réglages → Organisation) : grille de miniatures avec jours restants, sélection, **Restaurer** (retour dans le dossier d'origine, renommé si le nom est pris) et **Supprimer** (confirmation, définitif), « Tout sélectionner », « Vider la corbeille ».
- Suppression définitive automatique après 30 jours (à l'ouverture de l'appli et de la corbeille).
- Supprimer un dossier met toutes ses photos et vidéos (sous-dossiers compris) à la corbeille.
- Les fichiers occupent toujours de la place tant qu'ils sont dans la corbeille.

## v32 — contenu du mode aléatoire
Nouveau réglage « Contenu de l'aléatoire » (Réglages → Lecture) : **Vidéos seulement**, **Photos seulement** ou **Photos et vidéos**. Appui long sur le bouton 🔀 du lecteur pour le changer à la volée (ça active aussi l'aléatoire). Il s'applique au bouton 🔀 de la galerie, à « suivant », à la fin d'une vidéo et au passage automatique ; le tirage reste sans répétition.

## v33 — favoris ♥
- Lecteur : bouton ♥ en haut (à gauche de ⋮) pour ajouter/retirer le média courant des favoris.
- Galerie : petit ♥ rouge sur les miniatures favorites ; bouton ♥ dans la barre du haut = écran Favoris (grille, toucher ouvre le lecteur sur cette liste, appui long : retirer) ; en sélection, ⋮ → Ajouter/Retirer des favoris.
- Les favoris sont enregistrés dans `favorites.txt` (stockage interne de l'appli) ; un déplacement ou un renommage fait suivre le favori ; un fichier mis à la corbeille puis restauré à sa place redevient favori.

## v34 — correctif : « Vider la corbeille » qui paraissait figé
Cause : chaque élément supprimé relisait et réécrivait tout l'index (des milliers de lignes × des milliers d'éléments), sans aucun retour à l'écran ; la galerie relisait aussi toute la corbeille sur le fil principal pour afficher le nombre d'éléments.
Maintenant : suppression et restauration groupées (index lu et écrit une seule fois), ajout à la corbeille sans réécriture, compteur rapide, et une fenêtre de progression « Suppression… 1 200 / 20 000 » qui bloque les touches pendant l'opération.

## v35 — double-tap à droite = favori
Réglages → Lecture → « Double-tap à droite » : Avancer de 10 s (vidéo) · Favori (photo et vidéo) · **Photo : favori, vidéo : +10 s** (par défaut). Un gros cœur apparaît au centre de l'écran (rouge = ajouté, blanc = retiré).

## v36 — double-tap : actions au choix, et bouton « Inverser »
Chaque moitié de l'écran du lecteur a sa propre action (Réglages → Lecture) : aucune · média suivant · reculer de 10 s · avancer de 10 s · favori · photo : favori / vidéo : +10 s. Par défaut : gauche = média suivant, droite = photo : favori / vidéo : +10 s. La ligne **« Inverser gauche et droite »** échange les deux (ex. gauche = favori, droite = média suivant) ; il suffit ensuite de régler la droite sur « Média suivant » si besoin, ou de mettre les deux actions comme on veut.

## v37 — secondes en bas, double-tap = favori ou « aller de l'avant »
- Barre du bas : ⏮ **−10** ⏯ **+10** ⏭ · 🔀 | 🗑 (−10 et +10 seulement pour une vidéo). Le bouton ↻ est passé dans ⋮ → « Relancer la vidéo ».
- Le double-tap ne fait plus avancer/reculer de 10 s. Il sert à : **Favori** ou **Aller de l'avant** (média suivant, ou au hasard si l'aléatoire est activé), ou rien. Par défaut : droite = favori, gauche = aller de l'avant. « Inverser gauche et droite » dans Réglages → Lecture échange les deux.

## v38 — barre du bas centrée
🔀 à gauche, ⏮ −10 ⏯ +10 ⏭ au centre de l'écran, 🗑 à droite (🗑 n'est plus collée à 🔀).

## v39 — rogner une photo, couper une vidéo
Dans le lecteur : ⋮ → **Rogner la photo…** (photos, sauf GIF) ou **Couper la vidéo…** (vidéos).
- **Rogner** : cadre avec poignées aux coins et au milieu des bords (déplacer le cadre = glisser à l'intérieur), grille des tiers, taille en pixels en haut, formats Libre · Original · 1:1 · 4:3 · 3:4 · 16:9 · 9:16. Le rognage est fait sur le fichier d'origine en pleine résolution (pas sur l'aperçu), la rotation EXIF est appliquée ; date, appareil et GPS sont conservés pour les JPEG. Sortie : JPEG qualité 95, PNG ou WebP selon le fichier (les autres formats deviennent JPEG).
- **Couper** : lecteur avec deux poignées (début, fin) et un curseur de lecture ; « Début ici » / « Fin ici » prennent l'instant affiché ; durée minimale 0,5 s. La coupe est **sans perte** (recopie des images sans les recompresser, rapide) : le début recule jusqu'à l'image clé précédente (en général 0 à 3 s). Sortie en .mp4 ; un format que le système ne sait pas écrire affiche « Ce format vidéo ne peut pas être coupé ici ». Barre de progression et bouton Annuler.
- **Enregistrer** : « une copie » (`nom_rogne.jpg`, `nom_coupe.mp4`, placée juste après l'original dans le lecteur) ou « Remplacer l'original » : l'ancien fichier part dans la **corbeille** (30 jours), le favori est conservé.

## v40 — réglage « Rogner et couper »
Réglages → Rogner et couper → **Enregistrement** : *Demander à chaque fois* (par défaut), *Toujours une copie* ou *Toujours remplacer l'original* (l'ancien va dans la corbeille 30 jours). Avec un des deux derniers choix, « Enregistrer » dans l'écran de rognage / de coupe enregistre directement, sans question.

## v41 — pause pendant le menu ⋮
Ouvrir le menu ⋮ du lecteur met en pause la vidéo et le passage automatique des photos : plus de changement de photo pendant qu'on déplace, rogne ou regarde les propriétés. Si on referme le menu sans rien choisir, la lecture reprend toute seule ; si on choisit une action, la lecture reste en pause jusqu'au bouton ▶ (sauf « Relancer », qui relance).

## v42 — tri des captures d'écran par pseudo
Réglages → Captures d'écran → **Trier par pseudo**.
1. « + Ajouter un pseudo » : on tape le pseudo tel qu'il s'affiche sur les captures, puis on choisit le dossier de destination (créable depuis le sélecteur).
2. « Analyser les captures » : l'appli lit le texte de chaque image des dossiers dont le nom contient « Screenshots » ou « Capture » (reconnaissance de texte **ML Kit, modèle intégré, sans Internet**), puis affiche un récapitulatif (« 12 captures → Pseudos/Lucas »…).
3. « Déplacer N captures » : rien ne bouge avant ce bouton.
- Le pseudo doit apparaître **en entier** : « lucas » ne correspond pas à « lucas_92 » ni à « lucasfan ». Majuscules, accents et confusions courantes de lecture (0/o, 1/i/l) sont ignorés.
- Si une capture contient deux pseudos de dossiers différents, elle est laissée en place (sauf si l'un contient l'autre : le plus long gagne).
- Le texte lu est mémorisé (`ocr_cache.tsv` dans l'espace de l'appli) : une 2e analyse, ou après ajout d'un pseudo, est quasi instantanée ; seules les nouvelles captures sont relues.
- Nouveauté technique : dépendances `com.google.mlkit:text-recognition` et `play-services-tasks` (l'APK grossit de quelques Mo). Aucune permission Internet ajoutée.

## v43 — dossier à analyser + confirmation
Écran « Trier les captures par pseudo » : nouvelle zone **Dossier à analyser** (toucher pour choisir votre dossier « Capture d'écran », ou « Automatique »). Seules les images de ce dossier (et de ses sous-dossiers) sont lues et déplacées. Avant tout déplacement, une fenêtre demande confirmation avec le détail (« 12 → Lucas… »).

## v44 — correctif de compilation
La compilation de la v42/v43 échouait à l'étape `checkReleaseDuplicateClasses` (classes Kotlin en double, tirées par ML Kit). Correction : `kotlin-bom` dans `app/build.gradle` pour aligner les versions.

## v45 — tri des captures automatique (sans liste de pseudos)
- Plus besoin d'ajouter les pseudos : l'appli **devine** le pseudo de chaque capture (le mot qui ressemble à un pseudo — lettres, chiffres, « _ », « . » — tout en haut de l'image, sous la barre d'état, ou en bas pour les reels/vidéos ; les mots courants et les noms d'applis sont ignorés).
- Les pseudos identiques, ou à une lettre près (lettre mal lue) pour les pseudos de 6 lettres et plus, sont regroupés ; le dossier prend l'écriture la plus fréquente et est créé **dans le dossier analysé** (ex. `Pictures/instagram/lucas_92`).
- Résultat : une ligne par pseudo avec case à cocher et nombre de captures ; toucher la ligne ouvre ces captures dans le lecteur pour vérifier. Les pseudos vus une seule fois sont masqués par défaut (bouton pour les afficher). « Ranger N captures » → confirmation → déplacement.
- Plus rapide : image réduite (1700 px max) et deux lectures en parallèle ; les lectures sont mémorisées (`pseudo_cache.tsv`) et suivent les fichiers déplacés.
- **Continue en arrière-plan** (service avec notification et barre de progression) : on peut changer d'appli ; une notification « Analyse terminée » ramène à l'écran de tri. Nouvelles permissions : `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS` (demandée au 1er lancement d'analyse sur Android 13+).

## v46 — l'analyse continue vraiment en arrière-plan
L'analyse s'arrêtait quelques secondes après avoir quitté l'appli (le téléphone gelait l'appli pour la batterie). Maintenant : verrou de réveil pendant l'analyse, et au 1er lancement une fenêtre propose d'autoriser Galerie sans restriction de batterie (lien aussi sous le bouton « Analyser »). Les lectures sont sauvegardées toutes les 25 captures : si Android coupe quand même l'appli, relancer l'analyse reprend presque là où elle en était.

## v47 — ranger dossier par dossier
Chaque pseudo du résultat a son propre bouton **« Ranger »** : seul ce dossier est déplacé, les autres restent dans la liste pour être vérifiés (toucher la ligne = voir les captures). Le bouton du bas devient « Tout ranger (cochés) », avec confirmation.

## v48 — retour comme sur la galerie Redmi
- Bouton retour du téléphone (ou geste) : dans un dossier → revient à la liste des dossiers **au même endroit** (plus de remontée en haut) ; dans Vidéos / Photos / Réglages → revient à Albums ; depuis Albums → quitte.
- En sortant du lecteur, la grille se place sur la **dernière photo/vidéo vue** si elle n'est pas à l'écran.
- Boutons ← plus visibles : rond clair dans le lecteur, fond arrondi dans la galerie.

## v49 — épingler un dossier
⋮ à droite d'un dossier → **Épingler en haut** : le dossier passe en tête de la liste (📌 devant son nom), quel que soit le tri, dans tous les onglets en vue « dossiers ». Plusieurs dossiers épinglés restent dans l'ordre où on les a épinglés. ⋮ → Désépingler pour l'enlever. L'épingle suit le dossier s'il est renommé ou déplacé.

## v50 — sélectionner plusieurs dossiers
- **Appui long sur un dossier** = mode sélection de dossiers (☑ devant le nom) ; toucher d'autres dossiers pour les ajouter. Barre du haut : 🗑 supprimer, déplacer, ⋮ (Épingler / Désépingler, Tout sélectionner). Le ⋮ de chaque dossier reste disponible hors sélection.
- **Supprimer** (plusieurs dossiers, ou un seul via ⋮) propose deux choix, le premier coché par défaut :
  1. Supprimer aussi les photos et vidéos → elles vont à la corbeille 30 jours, les dossiers sont supprimés.
  2. Garder les photos et vidéos → on choisit un dossier où les mettre ; les dossiers vidés sont supprimés (un dossier qui contient encore d'autres fichiers, non photo/vidéo, est gardé).

## v51 — tri : captures qui vont dans un dossier existant
Si le pseudo d'une capture correspond à un dossier qui existe déjà dans la galerie (même nom, ou à une lettre près pour les noms de 6 lettres et plus), la capture est proposée vers **ce dossier existant** (ligne verte « → dossier existant … »), même si le pseudo n'apparaît que sur **une seule capture**. Ces lignes sont en tête de liste. Les autres pseudos vus une seule fois (sans dossier) restent masqués par défaut.

## v52 — tri par pseudo : refonte
- **Seules les captures pas encore rangées** (posées directement dans le dossier choisi) sont comptées et proposées : le nombre baisse à chaque rangement, rien de déjà rangé n'est reproposé.
- **Le résultat se garde** : la liste est recalculée (en arrière-plan, sans figer l'écran) à partir des lectures mémorisées, à chaque ouverture de l'écran — même après fermeture de l'appli. Le bouton « Lire N captures pas encore lues » ne relit que les nouvelles.
- **Miniatures** (3 captures) sur chaque ligne ; toucher les miniatures = les voir en grand.
- **Corriger une ligne** (toucher le nom ✎) : Renommer le dossier, Choisir un dossier existant, **Fusionner avec un autre pseudo**, Revenir au dossier proposé. Ces choix sont mémorisés (`pseudo_dest.tsv`) et s'appliquent aux prochaines captures du même pseudo.
- **Lecture automatique des nouvelles captures** (activée par défaut, case dans l'écran) : Android réveille l'appli quand une image arrive ; elle lit les nouvelles captures du dossier et envoie une notification « N nouvelles captures prêtes à ranger ». Rien ne bouge sans vous.
- **Meilleure lecture** : seules les bandes du haut et du bas de l'image sont lues, agrandies (petits textes mieux reconnus) ; si le pseudo n'est pas sûr, 2e lecture en gris contrasté (captures pâles en plein jour, floues). Les durées (« 9 min », « 3 h », « 2 sem »…) et d'autres mots d'interface sont ignorés ; un très gros texte (titre) compte moins. Les anciennes lectures sont refaites une fois avec la nouvelle méthode (`pseudo_cache2.tsv`).

## v53 — suppression de dossiers avec progression réelle
« Supprimer » (un ou plusieurs dossiers, avec ou sans leurs photos) affiche maintenant **« Suppression… 120 / 5235 »** avec une barre qui avance, comme la corbeille. Même chose pour « Garder les photos » (« Déplacement… »).

## v54 — dossiers rangés en haut de la liste
Les captures rangées gardent leur ancienne date, donc le dossier de destination se retrouvait en bas de la liste. Maintenant, les 6 derniers dossiers où l'on a rangé sont placés juste après les épinglés, dans l'onglet Albums.

## v55 — tri : fusion de dossiers, dossiers récents, sans pseudo, annulation, ignorés, fiabilité
- **Fusion de dossiers proches** : dans l'onglet Albums, sélectionnez plusieurs dossiers puis « Fusionner… » ; choisissez le dossier à garder, le contenu des autres y est déplacé et les dossiers vidés sont supprimés (avec suivi de progression).
- **Dossiers qui se ressemblent** : menu ⋮ de l'onglet Albums → « Dossiers qui se ressemblent ». Propose les paires dont les noms se ressemblent à 75 % et plus (une lettre en plus ou en moins, par exemple). « Fusionner » demande quel nom garder, « Ignorer » mémorise le choix. Rien n'est fusionné sans votre accord.
- **« Modification récente »** : un dossier où l'on vient de ranger des fichiers remonte en tête (sa date de modification est prise en compte, et le rangement la met à jour).
- **Sans pseudo** : les captures où rien n'est lu apparaissent dans une ligne « Sans pseudo » (miniatures). « Ranger dans… » les range à la main, en un seul dossier, après confirmation.
- **Annuler le dernier rangement** : bouton sous la liste ; remet les captures à leur place d'origine (les dossiers créés restent, vides).
- **Ignorer un pseudo** (☰ de la ligne) : ne sera plus proposé ni rangé.
- **Fiabilité** : chaque ligne indique « ● lecture sûre » ou « ● à vérifier » selon la netteté de la lecture.
- **Corrections apprises** : une correction (fusion, dossier choisi) s'applique aussi aux pseudos proches (une lettre de différence).

## v58 — trouver les dossiers aux noms proches
- **Réglages → Dossiers → « Trouver les dossiers aux noms proches »** (aussi dans le menu ⋮ de l'onglet Albums) : analyse tous les dossiers en arrière-plan.
- Regroupe les dossiers qui ont le même début ou la même fin sur 5 lettres, ou dont les noms se ressemblent à 75 % et plus. Un groupe peut contenir plus de 2 dossiers.
- **Fusionner…** : on décoche d'abord les dossiers qui n'ont rien à voir, puis on choisit le nom à garder. **Ignorer** : le groupe ne sera plus proposé.

## v60 — écran « Fusionner des dossiers »
- Réglages → Dossiers → **Fusionner des dossiers** (ou menu ⋮ de l'onglet Albums).
- En haut, les groupes aux noms proches trouvés automatiquement (avec « Ignorer ce groupe ») ; en dessous, tous les autres dossiers, et une recherche par nom.
- On coche **n'importe quels dossiers**, proposés ou non, puis « Fusionner N dossiers » et on choisit le nom à garder.
- Chaque dossier montre 4 miniatures ; « Voir » (ou les miniatures) ouvre son contenu dans le lecteur.

## v61 — sélection au doigt, affichage, thèmes, doublons, fond d'écran
- **Sélectionner une date entière** : « Sélectionner » à droite de chaque date (re-toucher pour décocher).
- **Glisser pour sélectionner** : appui long sur une photo puis, sans lever le doigt, glisser pour cocher tout ce qui est survolé ; commencer sur une photo déjà cochée décoche. Défilement automatique près du haut et du bas.
- **Taille d'un dossier** : ⋮ du dossier → « Taille et infos » (taille totale avec sous-dossiers, photos, vidéos, autres fichiers, espace libre).
- **Doublons** : Réglages → Dossiers → « Trouver les doublons ». Compare le contenu (pas le nom) ; la plus ancienne copie est gardée par défaut ; au moins une copie est toujours gardée ; le reste va à la corbeille.
- **Thèmes** : Réglages → Affichage → « Thème » (5 fonds, 8 couleurs).
- **Affichage** : menu ⋮ → « Affichage… » : dossiers en liste ou grille 3/4/5 colonnes ; photos en grille 2 à 6 par ligne ou en liste détaillée (nom, date, taille, durée).
- **Fond d'écran** : dans le lecteur, ⋮ → « Définir comme fond d'écran… » (accueil, verrouillage, les deux, ou recadrer avec l'outil du téléphone).

## v62 — coffre-fort
- **Masquer** : appui long sur des photos ou des dossiers → ⋮ → « Masquer (coffre-fort) », ou ⋮ d'un dossier → « Masquer (coffre-fort) ».
- Les fichiers vont dans un dossier caché `.Galerie-coffre` (avec `.nomedia`) : invisibles dans cette galerie et dans les autres. Ils restent sur le téléphone, même si l'appli est désinstallée.
- **Réglages → Coffre-fort** : demande le code, le schéma ou le mot de passe de déverrouillage du téléphone. Le coffre se referme dès qu'on quitte l'écran ; captures d'écran bloquées.
- Dans le coffre : toucher pour voir, appui long pour sélectionner, toucher un nom de dossier pour tout le sélectionner ; « Remettre à sa place » (emplacement d'origine) ou « Corbeille ».

## v63 — chercher un dossier pendant la sélection
- En sélection de dossiers (appui long sur un dossier), une loupe apparaît en haut : on cherche un autre dossier par son nom et on le touche pour l'ajouter à la sélection.
- Les dossiers déjà cochés restent affichés en haut des résultats ; la flèche retour revient à la sélection, puis ⋮ → « Fusionner… ».

## v64 — nouvelle fenêtre de fusion
- Chaque dossier est affiché avec sa miniature, son nombre d'éléments et son emplacement ; on touche celui à garder (le plus rempli est choisi par défaut).
- « Nom du dossier final » : modifiable ; si on change le nom, le dossier gardé est renommé après la fusion (même un simple changement de majuscules).
- Résumé en direct (« 42 éléments réunis dans « … » ») et alerte si un autre dossier porte déjà ce nom.
- Même fenêtre depuis la sélection de dossiers (⋮ → Fusionner…) et depuis l'écran « Fusionner des dossiers ».

## v65 — retour de recherche au même endroit
- En fermant la recherche (flèche retour ou touche retour), la liste des dossiers revient exactement où elle était avant de chercher.
- Si on ouvre un dossier depuis les résultats, le retour ramène aussi à cet endroit.

## v66
- Recherche pendant une sélection de dossiers : la pastille « N ✓ » est retirée ; la flèche retour ramène à la sélection.

## v67
- Correctif : en fermant la recherche, la liste remontait tout en haut (le champ vidé relançait une recherche 250 ms plus tard). Elle reste maintenant à sa place.

## v68 — bouton ↓ à gauche de la loupe
- « ↓25 » dans la barre du haut : un appui descend de 25 dossiers (ou éléments) ; maintenu, ça défile en continu ; tout en bas, un appui remonte en haut.
- Choix du pas (10 / 25 / 50 / 100) : menu ⋮ → « Bouton ↓ », ou Réglages → Affichage.

## v69 — renommer avec des mots-clés
- Sélection → ⋮ → « Renommer avec des mots-clés… » : les chiffres de fin sont remplacés par vos mots, dans l'ordre touché.
  `amine_72847282.mp4` + plage, soiree → `amine_plage_soiree.mp4` ; nom déjà pris → `amine_plage_soiree_1.mp4`, `_2`…
- Renommer à nouveau un fichier déjà renommé remplace les anciens mots (le pseudo est gardé).
- Aperçu avant de valider ; mots ajoutés au vol ; appui long sur un mot pour le supprimer.
- Réglages → Renommer → « Mots-clés de renommage » pour gérer la liste.

## v70 — mots-clés par appui long dans le lecteur
- Appui long sur la photo / vidéo : grille de 16 mots-clés (la vidéo se met en pause).
- Toucher un mot l'ajoute au nom (la case devient grise avec son rang) ; retoucher le retire. Le nouveau nom s'affiche en direct.
- « + » pour créer un mot (16 au maximum) ; appui long sur un mot pour le modifier ou le supprimer.
- « OK » ou toucher à côté = renommer ; « Annuler » ou retour = ne rien changer.
- Les mots déjà présents dans le nom sont reconnus (déjà en gris à l'ouverture).

## v71 — recherche dans les réglages
- Champ « Rechercher un réglage » tout en haut des Réglages : filtre en direct sur le titre, la description et le nom de la section (sans tenir compte des accents ni des majuscules).

## v73
- Mots-clés rangés par ordre alphabétique (sans tenir compte des majuscules ni des accents) : grille du lecteur, fenêtre de renommage, Réglages.

## v74
- Panneau des mots-clés (appui long dans le lecteur) plus grand et plus lisible : cases de 64 dp, texte blanc en gras 17 sp, nom du fichier en grand, mots ajoutés en gris clair avec ✓ et leur rang.

## v75
- Jusqu'à 20 mots-clés (5 lignes de 4) ; panneau encore plus grand (cases de 76 dp, texte 19 sp), dans une zone qui défile si l'écran est petit.

## v76
- Sélection de dossiers (appui long dans Albums) → ⋮ → « Renommer avec des mots-clés… » : toutes les photos et vidéos de ces dossiers (sous-dossiers compris) sont renommées avec les mots choisis ; numérotation _1, _2… dossier par dossier.

## v77 — sélection à travers plusieurs dossiers
- Pendant une sélection de photos / vidéos : retour = fermer le dossier en gardant la sélection ; ouvrir un autre dossier et continuer à cocher. La barre indique « 12 sélectionnés · 3 dossiers » ; dans la liste, chaque dossier affiche « ✓ N cochés ».
- Les actions (supprimer, déplacer, renommer avec des mots-clés, masquer…) s'appliquent à toute la sélection. Le ✕ en haut annule la sélection.
- Pendant une sélection de dossiers : toucher la miniature d'un dossier ouvre son contenu dans le lecteur ; au retour, la sélection est intacte.

## v78
- Sélection de dossiers : toucher la miniature d'un dossier l'ouvre normalement (grille de photos et vidéos) ; toucher une photo l'ouvre dans le lecteur ; retour = revenir à la liste avec les dossiers toujours cochés.

## v79
- Correctif de compilation (nom de variable dans l'ouverture d'un dossier pendant une sélection de dossiers).

## v80 — sélection mixte dossiers + photos
- En sélection de dossiers, ouvrir un dossier par sa miniature permet aussi d'y cocher des photos / vidéos (toucher, appui long + glisser, « Sélectionner » d'une date, ⋮ → Tout sélectionner).
- Retour garde tout ; la barre indique « 2 dossiers + 7 éléments ». ⋮ → « Renommer avec des mots-clés… » et « Masquer » s'appliquent à l'ensemble (contenu des dossiers cochés + photos cochées). Épingler / Fusionner ne concernent que les dossiers.

## v81 — retirer des mots-clés en masse
- Fenêtre « Renommer avec des mots-clés » : deux modes en haut, « Ajouter des mots » et « Retirer des mots ».
- Retirer : toucher les mots à enlever (ou « Tout retirer ») ; les autres mots sont gardés ; les fichiers sans ces mots ne changent pas.
  amine_plage_soiree → (retirer plage) → amine_soiree ; (tout retirer) → amine.
- Marche sur une sélection de photos, sur des dossiers entiers, ou les deux.

## v82
- Retirer des mots : le mot est enlevé où qu'il soit dans le nom (pas seulement à la fin), sans tenir compte des majuscules ; le premier morceau (pseudo) n'est jamais retiré.
- En mode « Retirer », on peut taper un mot qui n'est pas dans la liste.

## v83 — rechercher dans les images
- ⋮ → « Rechercher dans les images… » (ou Réglages → Recherche). Tout se fait sur le téléphone, sans Internet.
- **Analyse** (une fois, puis seulement les nouvelles) : lit le texte de chaque image, reconnaît son contenu (modèle ML Kit intégré) et calcule une empreinte visuelle. Tourne en arrière-plan avec notification ; les plus récentes d'abord.
- **Par mot** : texte écrit sur l'image (messages, panneaux, captures) ou contenu (plage, mer, chien, chat, voiture, nourriture, fête, neige… en français ou en anglais).
- **Par image** : « Chercher avec une image… » (n'importe quelle image ou capture), ou dans le lecteur ⋮ → « Images qui ressemblent » : d'abord les très ressemblantes (copies, recadrages), puis celles au même contenu.
- Vidéos : une image vers 1 seconde est analysée.

## v84 — recherche : couleurs, nom du fichier, dossiers, sélection + mots-clés
- **Nom du fichier** mis en avant : un mot présent dans le nom (vos mots-clés) sort en premier, même pour les images pas encore analysées.
- **Couleurs** : rouge, orange, jaune, vert, bleu, violet, rose, marron, noir, blanc, gris (aussi au féminin / pluriel). Notées pendant l'analyse.
- **Analyser seulement des dossiers…** : pour avoir vite vos dossiers importants.
- **Résultats** : appui long = sélectionner (toucher pour en ajouter), « Tout », puis « Ajouter des mots… » (vos mots-clés) ; la recherche se relance ensuite.
- **Lecteur** : appui long → panneau des mots-clés → « 🔎 Images qui ressemblent ».
- « Ajouter des mots » (sélection, dossiers, résultats) ajoute maintenant aux mots déjà présents : amine_plage + soiree → amine_plage_soiree.
- Les images analysées avec la v83 sont réanalysées une fois pour les couleurs.

## v86 — modèle « mode » (Marqo-FashionCLIP) + 40 mots-clés
- Modèle image + texte spécialisé mode, sur le téléphone (ONNX Runtime), téléchargé pendant la compilation sur GitHub et intégré à l'APK (~150 Mo de plus ; téléphones 64 bits).
- Recherche par phrase : « robe rouge en cuir », « baskets blanches », « veste en jean oversize », « ongles french », « boucles d'oreilles dorées »… (traduites automatiquement en anglais pour le modèle).
- **Vos mots-clés servent de références** : les images dont le nom contient le mot cherché sont en tête, et le modèle cherche aussi les images qui leur ressemblent (« comme vos … »). Plus vous nommez d'images, plus c'est précis.
- « Images qui ressemblent » utilise aussi le modèle (même style, même tenue), après les copies / recadrages.
- L'analyse calcule le vecteur « mode » de chaque image (à relancer : « Analyser seulement des dossiers… » sur vos dossiers mode pour tester vite).
- Mots-clés : jusqu'à 40.

## v87 — couleur des vêtements, pas de l'ambiance
- Modèle mode : une couleur seule devient « personne portant des vêtements rouges » ; « pull rouge » devient « personne portant un pull rouge » — le modèle regarde ce qui est porté, pas le décor.
- La couleur « de toute l'image » (ancienne méthode) ne se mélange plus aux résultats du modèle mode ; sans le modèle, elle est mesurée au centre de l'image (là où est la tenue).

## v88 — deux moteurs de recherche
- En haut de « Rechercher dans les images » : **⚡ Rapide** (par défaut : nom, texte lu, contenu, couleurs ; analyse rapide sans le modèle mode) ou **👗 Mode (IA)** (phrases précises sur les tenues ; analyse plus lente).
- Aussi dans Réglages → Recherche → « Moteur de recherche ».
- En passant en Mode (IA), les images déjà analysées en Rapide doivent être réanalysées pour le modèle mode (bouton « Analyser »).

## v89 — Mode IA centré sur la personne
- Analyse Mode IA : la personne est détourée (ML Kit selfie segmentation), le fond devient gris neutre, l'image est recadrée sur elle ; le modèle mode ne voit que ce qui est porté.
- Recherche Mode IA sans mélange : vos mots-clés (noms) comme références + le modèle mode. Plus de texte lu ni de contenu ML Kit.
- Vêtement / couleur (« blanc », « pull blanc ») : seulement les images avec une personne ; pénalité pour ce qui ressemble à du texte, un mur, une déco, un fond de cette couleur.
- Accessoires / ongles (« sac noir », « ongles french ») : toutes les images.
- Les images déjà analysées en Mode IA (v86–v88) sont à réanalyser une fois (bouton « Analyser »).

## v90 — entraîner une recherche avec vos exemples (👍 / 👎)
- Après une recherche par mot : appui long sur des images → **👍** (bons exemples) ou **👎** (pas ça).
- 👍 : passent en tête et servent de références — les images qui leur ressemblent remontent.
- 👎 : n'apparaissent plus, leurs quasi-copies non plus, et ce qui leur ressemble descend (ou disparaît).
- Mémorisé par recherche (« blanc » a ses exemples, « robe noire » les siens). Ligne « Exemples : N 👍 · N 👎 » sous les résultats ; la toucher pour oublier.
- Marche dans les deux moteurs (en Rapide : 👎 cachés, 👍 en tête).

## v91
- Correctif de compilation (variable « rec » déjà utilisée dans l'analyse Mode IA).

## v92 — écran de recherche compact
- Recherche + bouton 🖼 (chercher avec une image) sur une seule ligne ; boutons Rapide / Mode plus fins ; analyse résumée en une ligne (« 10 658 / 51 903 analysées · ▶ Analyser · 📁 Dossiers »).
- Les résultats prennent le reste de l'écran.
- Barre de sélection : 4 boutons de même largeur, entièrement visibles : « N ✓ · Tout », « 👍 Bon », « 👎 Pas ça », « 🏷 Mots ».

## v93
- Recherche dans les images : le nom des fichiers n'est plus un critère (seulement ce qui est DANS l'image : texte lu, contenu, couleurs / modèle mode). En Mode IA, vos mots-clés restent des références invisibles qui aident le modèle.

## v94
- Appui long dans la visionneuse : demi-panneau (la photo reste visible). Barre « Chercher un mot-clé » (Entrée = ajoute le premier mot trouvé, ou crée le mot tapé), mots déjà dans le nom puis mots récents en premier, tous les mots en pastilles. Le panneau remonte en haut quand le clavier est ouvert.
- Trier par pseudo : barre de recherche des pseudos ; bouton 📁 sur chaque ligne pour fusionner avec un autre pseudo ou ranger dans n'importe quel dossier (recherche, nouveau dossier, ou parcourir le stockage). Même choix pour les captures sans pseudo.

## v95
- Trier par pseudo : recherche bien plus rapide. Les noms sont préparés une seule fois, la liste attend la fin de la frappe, et seuls les 15 pseudos et 25 dossiers les plus proches sont affichés (avec miniatures).

## v96
- Fenêtre 📁 de « Trier par pseudo » : le dossier prévu est affiché en premier (« ✓ … · garder celui-ci ») au lieu d'être caché ; « ➕ Créer le dossier « … » » apparaît dès que le nom tapé n'existe pas exactement ; message clair quand rien ne correspond ; icônes au lieu de carrés vides.

## v97
- Réglages → Dossiers → « Regrouper les dossiers à 1 seul média » : liste des dossiers qui n'ont qu'une photo/vidéo (miniature = voir), tout coché par défaut, décochez ceux à garder. Destination : « Divers » dans Images (nom modifiable) ou un dossier existant (📁). Les dossiers vidés sont supprimés.

## v98
- Après « Regrouper les dossiers à 1 seul média » : proposition de trier ce dossier par pseudo (lecture du pseudo écrit sur les images).
- Albums : appui long sur un dossier → ⋮ → « Trier ce dossier par pseudo… » (n'importe quel dossier, sans changer le dossier de captures habituel).

## v99
- Le regroupement « dossiers à 1 seul média » retient le dossier d'origine de chaque média (aussi après « Trier par pseudo » ou un renommage).
- Réglages → Dossiers → « Remettre les médias regroupés dans leurs dossiers » : chacun retourne dans son ancien dossier (recréé s'il avait été supprimé).

## v100
- Trier par pseudo : les vidéos sont aussi rangées, d'après le pseudo dans leur nom de fichier (amine_72847282.mp4 → amine ; mots-clés et chiffres de fin retirés). Elles rejoignent les images du même pseudo. Les noms sans pseudo (VID_2024…, Snapchat-…, chiffres seuls) vont dans « Sans pseudo lisible ».

## v101
- Trier par pseudo : « Vérifier › » sur chaque ligne (ou toucher les miniatures) ouvre un écran plein avec TOUTES les images et vidéos de ce pseudo (grille rapide, ▶ = vidéo). Toucher = écarter (✕, ne sera pas déplacé), appui long = voir en grand. « Ranger N » range seulement ce qui reste.
- Les médias écartés sont mémorisés (ils ne reviennent plus dans la liste) ; bouton « Remettre les N médias écartés dans la liste » en bas.

## v102
- Réglages → Dossiers : « Remettre les médias regroupés » remplacé par « Créer des dossiers selon le pseudo » : on choisit un dossier (ex. Divers), le pseudo est pris dans le nom de chaque photo ET vidéo (mots-clés ignorés), un dossier par pseudo (existant, ou créé à côté du dossier trié). Vérification (Vérifier ›) avant tout déplacement ; pseudos vus une seule fois affichés d'office.
- Après un regroupement : choix « Nom des fichiers » ou « Lire les images ». Albums ⋮ : « Dossiers selon le pseudo (nom des fichiers)… ».

## v103
- Miniatures : dans les listes de « Trier par pseudo », la fenêtre 📁 et « Regrouper les dossiers à 1 seul média », elles se chargent de haut en bas (ce qui est à l'écran d'abord) au lieu de commencer par le bas de la liste ; les anciennes listes refaites ne chargent plus rien pour rien ; nouvel essai automatique si un fichier vient d'être déplacé.

## v103
- Trier par pseudo : les fichiers qui n'existent plus (galerie pas à jour) sont retirés de la liste avant affichage (fini les miniatures noires et les « 48 impossibles »).
- Rangement incomplet : une fenêtre explique la raison exacte (fichiers introuvables, dossier impossible à créer, déplacement refusé par Android).

## v104
- Trier par pseudo : miniatures des lignes chargées comme dans l'écran « Vérifier » (qui marchait), et 40 pseudos affichés à la fois (« Afficher plus ») pour qu'elles apparaissent vite.

## v105
- Trier par pseudo : les pseudos avec le plus de médias sont tout en haut (avant : dossiers existants d'abord).

## v106
- Trier par pseudo : plus de @ devant les noms de dossiers proposés (« @amine » → « amine »), et « @amine » / « amine » sont regroupés ensemble. Aussi pour le nom des fichiers.
- Réglages → Dossiers → « Enlever le @ des noms de dossiers » : renomme tous les dossiers existants qui commencent par @ (réunit le contenu si le dossier sans @ existe déjà).

## v107
- « Enlever le @ des noms » traite aussi les fichiers : « @amine_12.jpg » → « amine_12.jpg » (nom pris : _1, _2…). Aperçu avant, favoris et lectures de pseudo conservés.

## v108
- Plus jamais de dossier « (1) » : le pseudo tiré du nom ignore « (1) », « [2] », « - Copie », « copy » ; un nom de dossier proposé n'a jamais de numéro entre parenthèses.
- Dossier existant : seulement le nom exact (majuscules, accents et @ ignorés), plus de dossier « presque pareil ». Sinon un dossier au nom du pseudo est créé.
- Réglages → Dossiers → « Nettoyer les noms (@ et « (1) ») » : « amine (1) » → « amine » (contenu réuni si « amine » existe).

## v109
- Les chiffres qui font partie du pseudo sont gardés : amine93_72847282.mp4 → « amine93 » (avant : « amine »). Seuls sont retirés les chiffres séparés (_2, _72847282), les longs numéros collés (amine72847282 → amine) et les marques de copie « (1) ».
- Nom des fichiers : regroupement exact (amine93 et amine94 restent séparés). Lecture des images : les écritures presque pareilles sont réunies seulement si leurs chiffres sont identiques.

## v110
- Format de nom « pseudo (00001).jpg ».
- Trier par pseudo : case « En rangeant, renommer en « pseudo (00001) » » (cochée par défaut) : chaque média rangé prend le numéro suivant du dossier (après le plus grand déjà présent), du plus ancien au plus récent. « Annuler le dernier rangement » remet aussi les anciens noms.
- Albums : appui long sur un ou plusieurs dossiers → ⋮ → « Renommer en « dossier (00001) »… » : aperçu, puis renommage (fichiers déjà au format gardés).
- Mots-clés : « amine (00001) » est bien reconnu comme pseudo « amine ».

## v111
- Recherche dans les images : l'analyse suit désormais chaque fichier renommé ou rangé (Trier par pseudo, « dossier (00001) », nettoyage des @…) au lieu d'être perdue.
- Réglages → Dossiers → « Annuler le dernier renommage « (00001) » ».

## v112
- Mots-clés gardés : « amine_plage_soiree.jpg » → « amine (00006)_plage_soiree.jpg » (rangement et « Renommer en dossier (00001) »). Les renommages par mots-clés gardent le numéro.
- « Créer des dossiers selon le pseudo » : choix « Toute la galerie » (Download, Pictures, DCIM…) ou « Un seul dossier ». Toute la galerie : seuls les fichiers dont le nom contient un pseudo sont proposés (IMG, Screenshot, Snapchat, received, photo… jamais touchés) ; dossier exact du pseudo s'il existe, sinon créé dans Pictures. Les fichiers déjà dans leur dossier et déjà bien nommés n'apparaissent pas.

## v113
- Historique complet des rangements : chaque fichier rangé garde son dossier et son nom d'origine (même s'il est rangé, renommé ou re-rangé plusieurs fois). Bouton « Tout remettre comme avant (N fichiers rangés) » dans Trier par pseudo : tout retourne à son endroit et son nom d'origine, quel que soit le nombre de rangements faits.

## v114
- Trier par pseudo : les pseudos vus une seule fois (sans dossier existant) vont tous dans un dossier « Once » (une seule ligne « Once (pseudos vus 1 fois) »), chaque fichier renommé avec SON pseudo : « amine (00001)_plage.jpg ». Si un pseudo a déjà son dossier, il y va.

## v115
- « Toute la galerie » : les dossiers de captures et d'enregistrements d'écran (Screenshots, ScreenRecorder, Captures, Enregistrements…) ne sont jamais touchés, même si un nom de fichier ressemble à un pseudo.

## v115
- « Once » = pseudo vu une seule fois dans TOUTE la galerie, aussi quand on trie un seul dossier.
- Captures et enregistrements d'écran (dossiers Screenshots, ScreenRecorder, Captures d'écran…) : jamais touchés en mode « Toute la galerie ».

## v116
- « Once » retiré : chaque pseudo a son propre dossier.
- Réglages → Dossiers → « Renommer selon le dossier « pseudo (00001) » » : tous les dossiers de pseudos d'un coup ; chaque média prend le nom de son dossier (amine (00001)_plage.jpg, mots-clés gardés, déjà bien nommés : pas touchés). Dossiers d'applis jamais touchés (DownAll, WhatsApp, Instagram, Snap…, ceux qui commencent par Screen, Camera, Download…). Liste avec aperçu et cases à décocher. Annulable (« Annuler le dernier renommage »).

## v117
- « Renommer selon le dossier » : les dossiers épinglés sont laissés de côté.

## v118
- Renommage « dossier (00001) » : l'annulation est enregistrée avant de commencer (si l'appli se ferme au milieu, « Annuler le dernier renommage » remet quand même les fichiers déjà renommés).
- Liste « Renommer selon le dossier » plus légère (miniatures pour les 40 premiers dossiers seulement) et préparation sur une copie de la galerie.

## v119
- Trier par pseudo → « Vérifier › » : toucher = ouvrir l'image / la vidéo en grand ; appui long = sélectionner (puis toucher pour en ajouter) ; « Déplacer… » = envoyer la sélection vers le pseudo ou dossier qu'on veut (recherche, nouveau dossier, parcourir) ; « Écarter » = laisser à sa place. Retour = quitter la sélection.

## v120
- Trier par pseudo : ranger / déplacer marche aussi pendant que la lecture des captures tourne (avant : rien ne se passait, sans message). Si un rangement est déjà en cours : message « patientez ».
- « Sans pseudo lisible » → « Voir » (ou les miniatures) ouvre le même écran que « Vérifier » : toucher = ouvrir l'image / la vidéo, appui long = sélectionner, « Déplacer… » vers le pseudo ou dossier cherché, « Écarter ».

## v121
- Trier par pseudo, nouvel écran : une carte par pseudo (nom, nombre de médias, 4 miniatures, pastille « → dossier (existe / nouveau) ▾ », bouton Ranger). Toucher la carte = voir et trier ; ⋮ ou appui long = renommer / ignorer. Plus de cases à cocher : « Tout ranger · N ».
- « Déplacer vers… » / changer de dossier : panneau en bas avec les dossiers récents en un toucher, recherche instantanée (pseudos + dossiers de la galerie), « + Créer « … » », « 📂 Parcourir… ».

## v122
- « Vérifier » : bouton « Sélectionner » en haut (plus besoin de deviner l'appui long). En bas : « Choisir des médias » / « Ranger les N » ; en sélection : « Écarter N » / « Déplacer N vers… ». Retour ou « Terminé » = quitter la sélection.
- « Déplacer vers… » façon galerie : grille de dossiers avec miniature, nom et nombre de médias (récents d'abord, puis les plus remplis), recherche en haut, tuiles « ➕ Créer « … » » et « 📂 Parcourir… ».

## v123
- Fluidité : grille principale plus fluide (taille fixe, plus de cases gardées en mémoire au défilement). « Trier par pseudo » ne recalcule plus toute la liste à chaque retour (visionneuse…) si la galerie n'a pas changé : position gardée, retour instantané. Le suivi de l'analyse « Rechercher dans les images » après un renommage se fait entièrement en arrière-plan (plus de petit gel).
- Stabilité : une erreur pendant un rangement ou une annulation ne ferme plus l'appli (message, liste recalculée, erreur notée dans le Journal de diagnostic). Index de recherche protégé contre les accès simultanés.

## v124
- Réglages → Dossiers → « Regrouper les petits dossiers » : on choisit 1, 2, 3 ou 4 médias (ou moins) ; tous les médias de ces dossiers vont dans « Divers » (ou un dossier choisi). Dossiers épinglés, dossiers d'applis (Camera, WhatsApp, Screenshots…) et Divers lui-même jamais proposés. Nombre de médias affiché par dossier ; miniature = voir tout le dossier. Les analyses de recherche suivent les fichiers.

## v125
- « Regrouper les petits dossiers » : choix de 1 à 9 médias (ou moins).

## v126
- Inspo : taper « inspo » dans Rechercher dans les images (ou Réglages → « Inspo : médias sans personne ») affiche tous les médias de tous les dossiers sans aucune personne. Détection sur le téléphone (silhouette + étiquettes), mémorisée ; « ▶ N médias pas encore regardés » lance une analyse rapide en arrière-plan, la liste se complète toute seule. 👍 / 👎 affinent ; la nouvelle analyse complète note aussi la présence de personnes.
- Rechercher dans les images : bouton 📁 dans la barre de sélection pour déplacer les médias choisis vers un dossier (les analyses suivent).

## v127
- Inspo : les dossiers épinglés sont exclus (ni affichés, ni analysés).

## v128
- Recherche Rapide et Inspo qui apprennent vraiment :
  - 🏷 mot-clé : chercher « plage » met en tête tous les fichiers nommés « …_plage » et s'en sert comme exemples.
  - 👍 Bon : en tête, et les images qui leur ressemblent remontent (les très semblables sont ajoutées même si l'analyse ne les avait pas trouvées).
  - 👎 Pas ça : masquée, et ses semblables aussi (même scène / presque la même image, ou même contenu et mêmes couleurs), sauf si elles ressemblent davantage à un 👍.
  - Ligne d'exemples : « 🏷 N fichiers « plage » en tête · 3 👍 (+12 semblables) · 5 👎 (+20 semblables masqués) ».
- Inspo garde l'empreinte de chaque image pour ces comparaisons.

## v129
- Vérifier ses exemples : toucher la ligne des exemples → « 👍 Voir les bons exemples », « 👎 Voir les pas ça », « 🙈 Voir les semblables masqués », « Oublier tout ». Dans ces listes : appui long → changer 👍/👎 ou « ✕ Retirer » ; pour un masqué, 👍 pour le garder. Retour (ou toucher la ligne) = revenir aux résultats.

## v130
- Rapide : les « semblables » ne se basent plus sur des étiquettes vagues (texte, écran, police…) ; il faut presque la même image, ou au moins 2 contenus précis en commun. Ajouts plafonnés (60). Fini le « tout et n'importe quoi ».
- Mode IA : un 👎 masque seulement les images vraiment proches de CE 👎 (et plus proches de lui que de vos 👍) ; plus de pénalité « moyenne » qui faisait disparaître presque tout. Message si le mode IA ne connaît qu'une partie des images.

## v131
- Semblables ajoutés : ce sont maintenant les 60 PLUS ressemblants (avant : les 60 premiers trouvés). Quand vous en marquez 👍/👎, les suivants prennent leur place ; la ligne d'exemples indique combien sont « en attente ».

## v132
- Chercher une zone : dans la visionneuse ⋮ → « Chercher une zone (cadrer)… », ou depuis « Images qui ressemblent » → « ✂ Cadrer une zone › ». On entoure la partie voulue (un sac, une tenue, un objet…) puis « 🔎 Chercher cette zone » : les images qui ressemblent à cette partie seulement. « ✂ Recadrer › » pour ajuster. En Mode IA : comparaison IA de la zone ; en Rapide : par contenu.

## v133
- Associer une zone à un mot : dans le cadrage, « 🏷 Associer cette zone à un mot… » (ex. « sac »). La zone devient un exemple fort pour ce mot (en Rapide : les images qui contiennent le même contenu passent devant ; en Mode IA : la zone compte double dans les exemples), l'image d'origine passe en 👍, et la recherche du mot s'affiche aussitôt. Ligne d'exemples : « ✂ N zone(s) » ; menu → « ✂ Voir les zones associées » (✕ Retirer).

## v134
- Résultats manquants : message clair « ⚠ Seulement X / Y images analysées : les autres ne peuvent pas sortir. ▶ Toucher ici pour tout analyser ».
- Mode IA : les images déjà analysées en Rapide ne calculent plus que le vecteur IA (analyse complète bien plus rapide). Jusqu'à 3000 résultats (avant 400).
- Rapide : jusqu'à 300 semblables ajoutés (avant 60).

## v135
- DINOv2-small (téléchargé à la compilation, ~25 Mo) : la référence pour « images qui ressemblent » et « chercher une zone » (même objet, même tenue, même scène), les plus proches d'abord.
- 🧠 Mini-modèle appris par mot : dès 2 👍 (ou fichiers 🏷 / zones ✂), l'appli apprend sur le téléphone ce qui distingue vos 👍 de vos 👎 et du reste de la galerie, note chaque image (🧠 %), ajoute ce qu'elle reconnaît (jusqu'à 500) et écarte ce qu'elle juge « pas ça » (avec au moins 2 👎). Marche en Rapide, en Mode IA et pour Inspo.
- ▶ Analyser calcule aussi le vecteur DINOv2 de chaque image (seulement ce qui manque pour les images déjà analysées).

## v136
- Couleurs : chaque image mémorise les couleurs portées par la personne (silhouette, sans le décor ; à défaut le centre).
- Images qui ressemblent / zone cadrée : forme (DINOv2) ET couleurs ; une image de même forme mais d'autres couleurs est écartée.
- 🧠 Mini-modèle : apprend aussi les couleurs de vos 👍 / 👎 / zones.
- Recherche avec une couleur (« robe rouge ») : seules restent les images où cette couleur est sur la personne (au moins 12 %) ; « 🎨 N pas de la bonne couleur » dans la ligne d'exemples.
- ▶ Analyser mesure les couleurs des images déjà analysées (rapide).

## v137
- N'importe quel mot écrit dans le nom des fichiers (après le pseudo : « amine (00001)_plage_soiree.jpg » → plage, soiree), qu'il soit dans la liste des mots-clés ou écrit à la main, sert d'exemple 🏷 pour la recherche de ce mot (en tête + 🧠 apprentissage). Plusieurs mots (« robe rouge ») : il faut les deux. Pluriels et accents ignorés.

## v138
- Bouton 🔄 à côté de la recherche :
  - sans mot : liste de vos mots-clés écrits dans les noms (avec leur nombre), toucher = chercher ;
  - avec un mot : « Actualiser » — propose d'analyser les images qui manquent, puis relance la recherche toute seule à la fin (vos 🏷 / 👍 / 👎 / 🧠 appliqués à toute la galerie) ; ou « Juste actualiser ».

## v139
- Rechercher dans les images : le bouton 👍 devient « 🏷 + mot » : le mot cherché est ajouté directement au nom des images choisies (« amine (00004).jpg » → « amine (00004)_plage.jpg », numéro et autres mots gardés). Elles deviennent des exemples permanents pour ce mot (en tête, 🧠 apprentissage, liste 🔄), le mot rejoint votre liste de mots-clés, et un ancien 👎 sur elles est retiré.

## v140
- Réglages rangés en dossiers (📁 Affichage, Lecture, Recherche, Dossiers, Organisation…) : repliés par défaut, toucher pour ouvrir / fermer (l'appli se souvient). La recherche de réglages montre toujours tout ce qui correspond. Beaucoup moins de boutons à l'écran, page plus légère.
- Corbeille : le nombre d'éléments est recompté à chaque retour (après « vider », il revient bien à 0).

## v141
- Groupes : un album qui contient des dossiers. Albums → appui long sur des dossiers → ⋮ → « 📁 Mettre dans un groupe… » (nouveau ou existant). Le groupe apparaît en haut comme une tuile « 📁 Pseudos · 12 dossiers · 340 médias » ; toucher = ses dossiers, retour = la liste. ⋮ sur le groupe : renommer, défaire. Dans un groupe : sélection → « Retirer du groupe ». Rien n'est déplacé sur le téléphone ; la recherche de dossiers montre tout à plat ; un dossier renommé garde son groupe.

## v142
- Groupes affichés comme « Mes albums » tout en haut de l'onglet Albums : une bande qui défile de gauche à droite, grandes miniatures arrondies, nom de l'album en couleur dessous et nombre de dossiers ; toucher = ouvrir, appui long = renommer / défaire ; carte « + Nouvel album » (rappel de la marche à suivre).

## v143
- Onglet Albums : « Mes albums » (bande des groupes) toujours tout en haut, puis un espace et le titre « Dossiers » avant tous les autres dossiers.

## v144
- Album ≠ dossier : « Nouvel album » regroupe des dossiers (bande « Mes albums » en haut, rien n'est déplacé) ; « Nouveau dossier » crée un vrai dossier. Dans ⋮ et dans Réglages.
- « + Nouvel album » (dans la bande, toujours visible) : un nom, puis on coche les dossiers (avec recherche et miniatures). Appui long sur un album → « Ajouter / retirer des dossiers… », renommer, défaire. Vocabulaire « album » partout (« Mettre dans un album… »).

## v145
- « Nouvel album » / « Ajouter / retirer des dossiers » : la liste des dossiers ne charge que les lignes visibles (comme la galerie) : toutes les miniatures s'affichent, même avec des centaines de dossiers, et plus de limite à 150.

## v146
- Changer un dossier d'album : la liste « Nouvel album / Ajouter des dossiers » montre TOUS les dossiers, avec « 📁 nom » pour ceux déjà dans un album (les cocher les déplace). Dans un album : sélection → ⋮ → « 📁 Déplacer vers un autre album… ».
- Réglages → Affichage → « Cacher les dossiers rangés dans un album » (activé par défaut) : désactivé, ils restent aussi dans la liste « Dossiers ».

## v147
- Un dossier peut être dans plusieurs albums à la fois. L'ajouter à un album ne le retire plus des autres ; « Retirer de l'album » ne le retire que de l'album ouvert. Liste de cases : « 📁 » indique ses autres albums. Dans un album : ⋮ → « 📁 Ajouter aussi à un autre album… ».

## v148
- Par défaut, un dossier n'est que dans UN album : pour remplir un album, la liste ne montre que les dossiers encore libres (+ ceux déjà dans cet album) ; « Mettre dans un album » le déplace d'album. Option dans Réglages → Affichage : « Un dossier dans plusieurs albums » (désactivée par défaut).

## v149
- Album : deux actions séparées (appui long sur l'album) : « ➕ Ajouter des dossiers… » ne montre que les dossiers qui ne sont dans aucun album ; « ➖ Retirer des dossiers… » ne montre que ceux de l'album. Rien n'est coché au départ ; on coche ce qu'on ajoute / retire.

## v150
- 🔀 Aléatoire : dans un dossier → ce dossier ; dans un album → cet album ; depuis l'accueil (ou appui long sur 🔀 n'importe où) → menu « Tout au hasard », « Un dossier au hasard », « Un album au hasard », « Album « … » ». La lecture reste dans le dossier / l'album choisi (photos, vidéos ou les deux selon « Contenu de l'aléatoire »).

## v151
- Favoris par dossier / par album : ♥ en haut ouvre les favoris du dossier ouvert, de l'album ouvert, ou tous (accueil). Appui long sur ♥ : « Tous », « Favoris de ce dossier », « Favoris d'un dossier… » (dossiers qui en ont, avec leur nombre), « Album « … » ». Aussi dans ⋮ d'un dossier et d'un album : « ♥ Favoris de ce dossier / de cet album ».

## v152
- Rechercher dans les images : bouton « 🆕 Nouvelles seulement » sous la recherche. Activé : n'affiche que les images trouvées qui n'ont PAS encore le mot dans leur nom (ni 👍) — les trouvailles à vérifier puis nommer avec « 🏷 + mot ». Titre : « N nouvelles · M déjà nommées ». Rappel : toute image dont le nom contient le mot (mot-clé ajouté n'importe comment) sert d'exemple pour ce mot.

## v153
- « 🆕 Nouvelles seulement » : toucher relance toujours la recherche du mot tapé (avant : rien ne se passait selon le cas) ; message de confirmation ; sans mot tapé, il explique quoi faire. Titre « N nouvelles · M déjà nommées » (aussi pour Inspo).

## v154
- Recherche plus rapide : les mots des noms de fichiers et les caractéristiques des images sont gardés en mémoire (plus relus à chaque recherche) ; le 🧠 note les images directement sans créer de données intermédiaires ; l'ajout de « semblables » sur toute la galerie utilise les 40 exemples les plus récents. La 1re recherche reste un peu plus lente, les suivantes (et 🆕, 👎, 🏷 + mot) sont bien plus rapides.

## v155
- Visionneuse ouverte depuis une recherche Rapide ou IA : bouton « 🏷 Mettre dans « mot » » au-dessus des commandes. Il ajoute le mot cherché au nom de l'image ou de la vidéo affichée (comme « 🏷 + mot ») ; si le nom le contient déjà, le bouton affiche « ✓ Déjà dans « mot » ». Au retour, la recherche se met à jour.

## v156
- Dossiers selon le pseudo (ex. depuis « Divers ») : une photo dont le NOM contient déjà un pseudo (ahatik.jpg, ahatik (00001)_plage.jpg, ahatik_72847.jpg) est rangée d'après son nom, sans lire l'image. Avant, elle passait par la lecture du texte écrit dessus et finissait en « sans pseudo ». Seules les photos sans pseudo dans le nom (Screenshot, IMG…) sont encore lues.
- « ahatik_xxx » rejoint « ahatik » quand « ahatik » est déjà un pseudo connu (un autre fichier, un dossier existant).
- Les noms qui ressemblent à un code aléatoire (a8f3k2931b) ne sont plus pris pour un pseudo.

## v157
- « Regrouper les petits dossiers » : la liste n'était fabriquée qu'en bloc (une ligne par dossier, des milliers) → l'appli se figeait (journal : INTERFACE BLOQUEE dans regroupSmall). Elle est maintenant une liste défilante qui ne fabrique que les lignes visibles.
- « ahatik » est reconnu comme préfixe d'appli : ahatik_lea.jpg → pseudo « lea » (rangement par pseudo, mots-clés des noms).

## v158
- « Nettoyer les noms (@, « (1) », ahatik_) » : les dossiers « ahatik_lea » ou « ahatik_lea_7382 » deviennent « lea » (contenu réuni si « lea » existe déjà) ; les fichiers « ahatik_lea_12.jpg » → « lea_12.jpg ». « Renommer selon le dossier » utilise aussi le pseudo sans « ahatik_ ».

## v159
- Lecture du pseudo dans les noms revue : le pseudo garde ses « _ », « . » et chiffres du début ou de la fin (_amine, amine_, 1amine) ; on enlève le @ devant, « ahatik_ » (un seul « _ » : ahatik__amine → _amine), « (00001) », les mots-clés et le numéro final (collé dès 4 chiffres : amine272727 → amine ; ou après un séparateur : amine_27732 → amine).
- Plus de fusion « amine_lea » → « amine » (un pseudo peut contenir des « _ »).
- « Nettoyer les noms » : les dossiers « amine272727 », « ahatik_amine6273 » deviennent « amine » (réunis si « amine » existe) ; dossiers d'applis et épinglés jamais touchés.

## v160
- Les chiffres collés font partie du pseudo : amine272727 → dossier « amine272727 » (plus « amine »). Seul un numéro après « _ » ou « . » est retiré (amine_27732 → amine). « Nettoyer les noms » ne touche plus aux chiffres des dossiers (seulement @, « (1) », ahatik_).
- Codes aléatoires (a8f3k2931b) et dates d'appareil (VID20240101123456) toujours ignorés ; une date n'exclut plus un nom qui commence par des lettres.
- « Regrouper les petits dossiers » : champ 🔍 pour chercher un dossier ; « Tout cocher / décocher » agit sur les dossiers trouvés ; compteur cochés / total.
- Nouveau réglage « Enlever « ahatik_ » au début des fichiers » (aperçu avant ; ahatik__amine → _amine).

## v161
- Après « ahatik_ », tout le reste du nom est le pseudo (chiffres, _, . compris) : ahatik_amine_6273 → amine_6273, ahatik_amine.27_x → amine.27_x. Seuls « (00001) » et vos mots-clés de fin sont retirés.

## v161
- Textes des réglages « Nettoyer les noms » et « Créer des dossiers selon le pseudo » mis à jour (exemples avec chiffres gardés et « ahatik_ » enlevé).

## v162
- « Créer des dossiers selon le pseudo » : 📁 Divers proposé en premier (puis « Un autre dossier… », « Toute la galerie »). Dans l'écran, bouton « Créer un dossier : pour tous les pseudos / à partir de N médias ▾ » (Tous, 2 à 10) : les pseudos qui ont moins de médias restent dans le dossier d'origine (sauf si leur dossier existe déjà). Choix mémorisé.
- « Regrouper les petits dossiers » : de 1 à 10 médias.

## v163
- « Créer des dossiers selon le pseudo » (nom des fichiers) : correspondance EXACTE à 100 % avec les dossiers existants et entre fichiers (seuls les majuscules et le @ du début sont ignorés). Avant, la comparaison tolérante prévue pour la lecture d'images confondait 1 / i / l et 0 / o (amine1 aurait pu aller dans « aminel »). Sinon, un nouveau dossier est créé.

## v164
- « Créer des dossiers selon le pseudo » : préparation bien plus rapide. Elle ne relit plus toute la galerie (65 000 noms) pour l'ancien « Once », ne charge plus le cache de lecture des images, ne vérifie plus chaque fichier un par un sur le stockage (vérifié au rangement), et les motifs de lecture des noms sont compilés une seule fois.

## v165
- « Créer des dossiers selon le pseudo » refait sur le modèle de « Regrouper les petits dossiers » :
  1. Divers / un autre dossier / toute la galerie ;
  2. AVANT d'afficher : « Tous les pseudos » ou « 2 à 10 médias ou plus » (mémorisé) ;
  3. liste rapide à cocher (miniature = voir les médias, 🔍 chercher, tout cocher, « → dossier existant » / « → nouveau dossier »), case « Renommer en pseudo (00001) » ;
  4. « Ranger N ». Pseudo identique à 100 % → dossier existant, sinon créé. Les pseudos sous le minimum restent en place.
- « ↩ Annuler un rangement » dans le choix du minimum (ouvre l'écran avec « Tout remettre comme avant »).

## v166
- « Créer des dossiers selon le pseudo » : nouveau choix en tête « 📁 Seulement les dossiers déjà créés (peu importe le nombre) » → range uniquement dans les dossiers existants au nom identique à 100 %, sans en créer.

## v167
- Lecture du pseudo : le « _ » placé juste avant un numéro (4 chiffres ou plus) sépare le pseudo du reste, même s'il y a quelque chose après le numéro. 0amine_727382848383_n.jpg → 0amine (avant : « sans pseudo ») ; 0amine__727382848383 → 0amine_ ; ahatik_amine_6273_robe → amine.

## v168
- « Fusionner des dossiers / en album » : en plus de « Fusionner », bouton « 📚 Album » → les dossiers cochés vont dans un album (nouveau, nom proposé = le plus court, ou un album existant). Rien n'est déplacé sur le téléphone.
- Toucher le titre d'un groupe de noms proches coche / décoche tout le groupe ; chaque dossier affiche son album (📚).

## v169
- « Fusionner des dossiers / en album » : nouvelle section en haut « PROCHES DE VOS ALBUMS ». Chaque dossier est comparé à TOUT l'album (son nom + le nom de chacun de ses dossiers) ; ceux qui ressemblent (même début / fin sur 5 lettres, 75 %) sont proposés sous l'album. Titre = cocher le groupe ; « ➕ Ajouter » = ajouter les cochés (ou tous) à l'album, ou « Ignorer ces propositions ».

## v170
- Fusionner des dossiers : choix de la portée en haut « Chercher dans : 🌍 toute la galerie / 📚 l'album « X » seulement ▾ ». Dans un album, les noms proches sont cherchés seulement parmi ses dossiers.
- Menu d'un album : « 🔗 Fusionner les noms proches (dans cet album) » ouvre directement la fusion limitée à l'album. Après une fusion, le dossier final reste dans l'album et les dossiers vidés en sortent.

## v171
- Fusion « dans un album » revue : ce sont les dossiers de TOUTE la galerie qui sont comparés aux pseudos (dossiers) de l'album. Pour chaque pseudo de l'album, un groupe « ≈ « pseudo » (album) » liste les dossiers proches de la galerie ; on coche puis Fusionner (dans le dossier de l'album) ou 📚 Album. Une recherche cherche dans toute la galerie.

## v172
- Trier les captures par pseudo (pseudo lu sur l'image) : plus aucun dossier créé tout seul. Un pseudo sans dossier existant (ni choisi) affiche « → ? Choisir le dossier » en jaune et un bouton « Choisir… » : on prend un dossier existant ou on crée celui qu'on veut (nom tapé dans la recherche → « Créer « nom » »). « Tout ranger » ne range que les pseudos qui ont déjà leur dossier (existant ou choisi) et indique combien restent à choisir. Même règle dans l'écran « Vérifier ».

## v173
- Trier par pseudo, plus rapide : choisir un dossier met la carte à jour tout de suite (plus de recalcul de toute la liste) ; « Ranger » fait disparaître les cartes immédiatement, le déplacement continue en arrière-plan ; la mise à jour des index et de l'historique se fait après l'affichage ; pas de recalcul au retour si tout s'est bien passé.

## v174
- Correction : « Trier les captures par pseudo » affichait « La liste n'a pas pu être préparée (NullPointerException…) ». La v173 avait effacé par erreur la ligne qui donne son nom à chaque carte. Remise, et tri des cartes protégé.

## v175
- Correction : « Ranger » dans Trier par pseudo affichait « 0 média rangé ». La v173 retirait les cartes de l'écran avant de lire leur contenu ; le rangement travaille maintenant sur une copie faite avant.

## v176
- « Ranger par pseudo… » : les choix deviennent « 📁 Seulement les dossiers déjà créés », « 1 seul média », « 2 médias (seulement) » … « 10 médias (seulement) », « 10 médias et plus », « Tous les pseudos ». Un nombre = exactement ce nombre de médias ; les autres pseudos restent en place.

## v177
- « 🔀 Lancer au hasard » en tête du menu d'un album (appui long) et du menu ⋮ de chaque dossier : ouvre un média au hasard de cet album / ce dossier, en mode aléatoire.

## v178
- Nouveau « 👗 Tri rapide outfit » (Réglages, et menu ⋮ du haut) : toute la galerie en plein écran, un média à la fois, dans le désordre. Double tap à droite = outfit (« _outfit » ajouté au nom du fichier, mot ajouté aux mots-clés : la recherche apprend), double tap à gauche = pas outfit, glisser = passer / revenir, toucher = ouvrir. Un média trié ne revient plus (liste « déjà vus » gardée sur le téléphone). ↩ annule le dernier choix (nom remis). « 👗 Collection » : grille de tous les fichiers outfit, avec 🔀. Captures, enregistrements d'écran et coffre exclus.

## v179
- Plus de « préparation » à chaque retour : le Tri rapide outfit reprend exactement où vous étiez (la liste reste en mémoire ; les nouveaux médias sont ajoutés à la suite en arrière-plan). Trier par pseudo / captures : la liste est reprise tout de suite si la galerie n'a pas changé.

## v180
- Tri rapide outfit : l'ordre restant est enregistré sur le téléphone en quittant l'écran. Même après fermeture complète de l'appli, il reprend au même endroit sans refaire la préparation (les nouveaux médias sont ajoutés à la fin). Si l'appli est rouverte directement sur cet écran, il attend que la galerie soit chargée.

## v181
- Correction (journal) : « 👗 Collection » bloquait l'appli (« ne répond plus ») en relisant les noms de 94 000 fichiers sur l'écran. La recherche se fait maintenant en arrière-plan, et seuls les fichiers dont le nom contient « outfit » sont examinés.
- Lecture des mots des noms de fichiers plus rapide partout (motifs préparés une seule fois) : recherche, 🧠, tri rapide.

## v182
- Trier par pseudo (captures) : les vidéos sans pseudo dans le nom sont maintenant lues comme les captures — le filigrane TikTok « @pseudo » est cherché sur 5 images de la vidéo (début, quart, milieu, trois quarts, écran final) ; le « @pseudo » vu le plus souvent gagne. Résultat gardé en mémoire (pas relu ensuite). Les vidéos dont le nom contient déjà un pseudo restent rangées d'après leur nom.

## v183
- Vidéos (Trier par pseudo / captures) : le pseudo du filigrane TikTok vu dans la vidéo passe AVANT le nom du fichier ; le nom ne sert que si aucun pseudo n'est trouvé dans la vidéo. Lecture renforcée : « @pseudo », mais aussi la ligne juste sous le logo « TikTok » (si le @ est mal lu, ou lu © / ®).

## v184
- Visionneuse (aussi en mode hasard, galerie ou album) : « 📁 Voir le dossier » dans le panneau de l'appui long et en tête du menu ⋮ → la galerie s'ouvre sur le dossier du média, positionnée sur ce média.

## v185
- Tri rapide outfit : toutes les photos d'abord (au hasard), les vidéos seulement une fois les photos finies. Le compteur indique « N photos puis M vidéos ». Vaut aussi pour la liste reprise après fermeture et pour les nouveaux médias.

## v186
- Nouveau « ⭐ Tri rapide favori » (Réglages et menu ⋮) : même principe que l'outfit, avec son propre espace (son « déjà vu », sa liste, sa collection). Avant de commencer : photos et vidéos / photos seulement / vidéos seulement, puis au hasard ou du plus récent au plus ancien (choix mémorisés). Double tap à droite = « favori » ajouté au nom du fichier, à gauche = non ; un média trié ne revient plus dans ce tri. « ⭐ Collection » = tous les fichiers « favori ».

## v187
- Tri rapide (outfit et favori) : les vidéos se lisent directement dans l'écran de tri, en boucle, sans avoir à les ouvrir. Toucher = pause / lecture ; appui long = ouvrir en grand ; double tap et glisser comme avant. La lecture s'arrête dès qu'on passe au média suivant.

## v188
- Vidéos : menu ⋮ du lecteur → « Image par image… ». Une grande image et, dessous, une pellicule à faire défiler, ouverte à l'instant où en était la vidéo. Deux vues : « 1 par seconde » ou « Toutes les images » (chaque image réelle de la vidéo, avec son instant et son numéro). ‹ et › avancent ou reculent d'une image.

## v189
- « Image par image… » : bouton « Enregistrer » → copie JPEG de l'image affichée, à la taille d'origine de la vidéo, dans le même dossier (« nom_image_0m02s040.jpg »). La vidéo n'est pas modifiée.
