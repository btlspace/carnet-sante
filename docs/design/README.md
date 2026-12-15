# Maquette de design

La maquette « Carnet santé » est la référence du design de l'application (voir [AGENTS.md](../../AGENTS.md#design--la-maquette-est-la-source-de-vérité)). L'original est un artefact privé ; ce dossier en garde une copie lisible par tous :

- `pages/` : une image par page de la maquette, avec ses écrans et ses notes de conception ;
- `source/` : les écrans (`*.dc.html`) et la disposition des pages (`canvas.json`), pour suivre les changements de design dans l'historique Git.

Les écrans utilisent les données fictives du mode démo (Camille, Léo, le bébé Zoé et le chat Filou).

| Page | Écrans |
| --- | --- |
| [Accueil et navigation](pages/accueil.png) | Accueil, Suivi, Carnet, recherche, thème sombre, widgets et raccourcis |
| [Profils et réglages](pages/profils.png) | Profil animal et icône, menu du profil, page Profil, Réglages, cartes et papiers (ajout, photo, envoi) |
| [Découverte et mode démo](pages/demo.png) | Présentation, Accueil en mode démo, quitter la démo |
| [Carnet : consulter et saisir](pages/carnet.png) | Biologie, bilans, consultations, historique, ordonnances, examens, éléments liés, formulaires de saisie |
| [Médicaments et prises](pages/medicaments.png) | Traitements, page d'un médicament, saisie d'un traitement et d'une prise |
| [Soignants et rendez-vous](pages/rendez-vous.png) | Fiche d'un soignant, rendez-vous à venir et à prendre, saisies |
| [Sommeil](pages/sommeil.png) | Suivi du sommeil, « Ma nuit », export et PDF du carnet du sommeil |
| [Grossesse](pages/grossesse.png) | Accueil pendant une grossesse, suivi, étapes, saisie |
| [Suivi bébé](pages/bebe.png) | Accueil d'un bébé (clair et sombre), tétée en cours, saisie d'un repas et d'une couche, pages Repas et Couches |
| [Exporter et partager](pages/export.png) | Page Exporter, résumé de santé (options et PDF), QR code |
| [Système de design](pages/systeme.png) | Couleurs, typographie, composants et règles numérotées |

Certaines pages montrent des écrans encore en cours de développement (par exemple le QR code ou le carnet du sommeil) : la maquette précède le code.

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
