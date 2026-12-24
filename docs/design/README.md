# Maquette de design

La maquette « Carnet santé » est la référence du design de l'application (voir [AGENTS.md](../../AGENTS.md#design--la-maquette-est-la-source-de-vérité)). L'original est un artefact privé ; ce dossier en garde une copie lisible par tous :

- `pages/` : une image par page de la maquette, avec ses écrans et ses notes de conception ;
- `source/` : les écrans (`*.dc.html`) et la disposition des pages (`canvas.json`), pour suivre les changements de design dans l'historique Git.

Les écrans utilisent les données fictives du mode démo (Camille, Léo, le bébé Zoé et le chat Filou).

| Page | Écrans |
| --- | --- |
| [Accueil et navigation](pages/accueil.png) | Accueil, feuille « Ajouter » (« Scanner un document » remplace « Importer un PDF »), Suivi, Carnet, recherche, thème sombre, widgets et raccourcis ; écran de verrouillage, premier lancement et états vides, saisie d'une mesure ; pages de détail du Suivi (humeur, tension, prises, pas, séances) ; états d'erreur (champ à corriger, import, verrouillage, sauvegarde, document illisible qui bloque la sauvegarde) ; vérifier le coffre (tout se lit, documents illisibles et fichiers sans élément) |
| [Profils et réglages](pages/profils.png) | Profil animal et icône, menu du profil (clair et sombre), page Profil, Réglages (avec l'entrée « Lecture avancée des ordonnances »), cartes et papiers (ajout, photo, envoi, deux cartes du même type) |
| [Découverte et mode démo](pages/demo.png) | Présentation, Accueil en mode démo, quitter la démo, premier lancement (créer, restaurer, rejoindre) |
| [Carnet : consulter et saisir](pages/carnet.png) | Biologie, bilans, consultations, historique, ordonnances, examens, liens et documents, formulaires de saisie et leur volet « Plus de détails », fiches d'un vaccin, d'un document, d'un dossier et d'un antécédent, suppression d'un élément et « Annuler » ; scanner un document (source, photo page par page, lecture en cours, fiche remplie avec ses marques, extrait lu, classer le document) ; lecture avancée des ordonnances (accord avant de télécharger, téléchargement, activée) |
| [Médicaments et prises](pages/medicaments.png) | Traitements, page d'un médicament, saisie d'un traitement et d'une prise, rappel d'une prise et prise sans réponse |
| [Soignants et rendez-vous](pages/rendez-vous.png) | Fiche d'un soignant, rendez-vous à venir et à prendre, saisies, rappels de rendez-vous et leur réglage |
| [Sommeil](pages/sommeil.png) | Suivi du sommeil, « Ma nuit », export et PDF du carnet du sommeil |
| [Grossesse](pages/grossesse.png) | Accueil pendant une grossesse, suivi, étapes, saisie |
| [Suivi bébé](pages/bebe.png) | Accueil d'un bébé (clair et sombre), tétée en cours, biberon chronométré (facultatif), saisie d'une tétée, d'un biberon et d'une couche, onglet Suivi du bébé, pages Repas et Couches, page d'une couche enregistrée (tout ce qui a été noté, selles décolorées, sans détail), courbes de croissance (poids, taille, tour de tête) et courbe agrandie au pincement |
| [Exporter et partager](pages/export.png) | Page Exporter, résumé de santé (options et PDF), QR code ; appareil photo refusé (scanner et photo d'un papier) |
| [Partage d'un profil](pages/partage.png) | Partage d'un profil entre deux téléphones : stockage, invitation par QR code, état du partage, conflits (tous les champs qui diffèrent, élément modifié depuis) ; rester à jour (pastille de fraîcheur, tirer pour rafraîchir, nouveautés reçues, hors ligne) ; la synchro comme sauvegarde (protection par profil, clé de secours, retrouver son carnet) ; qui a fait quoi (auteur, modifications d'un élément, activité du profil) ; retirer un téléphone ; après une restauration, reprendre le partage (partages en pause, profils à rattacher) |
| [Système de design](pages/systeme.png) | Couleurs, typographie, composants et règles numérotées |

Certaines pages montrent des écrans encore en cours de développement (par exemple le partage d'un profil, ou les corrections de la revue du 16 décembre 2026 : Accueil réordonné, feuille « Ajouter » unique, « Enregistrer » en bas des formulaires, états vides, saisie d'une mesure, pages de détail du Suivi, fiches du Carnet, états d'erreur, courbes de croissance ; ou la lecture avancée des ordonnances, prévue après la lecture des documents) : la maquette précède le code.

## Mettre à jour

Après une modification de la maquette :

1. Remplacer les fichiers de `source/` par ceux de l'artefact (dossier `project/`). Les notes de `canvas.json` ne doivent contenir aucun prénom réel ni nom de machine : écrire « le mainteneur ».
2. Régénérer les images (Python 3 et Playwright avec Chromium) :

   ```sh
   python3 scripts/maquette/statique.py docs/design/source /tmp/maquette app/src/main/res/font/figtree.ttf
   cp docs/design/source/canvas.json /tmp/maquette/
   node scripts/maquette/planches.js /tmp/maquette
   cp /tmp/maquette/*.png docs/design/pages/
   ```

Les images sont un rendu statique : les écrans interactifs y apparaissent dans leur état de départ.
