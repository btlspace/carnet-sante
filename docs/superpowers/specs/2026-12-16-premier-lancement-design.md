# Premier lancement : votre carnet — conception

Date : 16 décembre 2026. Demande du mainteneur : au premier lancement, proposer la création de profil, la restauration d'une sauvegarde, mais aussi la synchro d'un profil. Maquette validée (« Validé », 16 décembre 2026) : page « Découverte et mode démo », rangée « Premier lancement : votre carnet », écrans PremierLancement, PremierRestaurer et PremierRejoint, **règle 53** de la planche « Système de design ». Suite de [la synchro comme sauvegarde](2026-12-16-sauvegarde-continue-design.md).

## Ce qui change

L'étape « Créez votre profil » de la présentation devient « Votre carnet », avec trois entrées, jamais moins :

- **Créer mon profil**, en pavé vert sapin : le formulaire de profil, puis les étapes Rappels et Health Connect, comme avant.
- Sous « J'ai déjà un carnet », **Restaurer une sauvegarde** ouvre une feuille avec deux choix :
  - « Un fichier de copie complète » : la restauration .csbk, comme avant ;
  - « Ma clé de secours » : le scanner. La clé reconnue ouvre « Retrouver mon carnet » (règle 51). « Coller le code de la clé de secours » lit le presse-papiers.
  Les profils retrouvés apparaissent. La présentation continue quand « Retrouver mon carnet » est fermé.
- Sous « J'ai déjà un carnet », **Rejoindre un profil partagé** : le scanner d'invitation, puis la feuille « Rejoindre un partage » (avec le choix d'un dossier pour une invitation sans accès). Rejoindre ne demande pas de créer d'abord son profil. Une fois le profil arrivé, la page « Léo est sur ce téléphone » (PremierRejoint) propose :
  - « Ouvrir le carnet de Léo » : la présentation s'arrête là ; Rappels et Health Connect ne suivent que si on a aussi créé son profil ;
  - « Créer aussi mon profil ».

« Bienvenue » reprend les lignes de la planche (Accueil, Suivi, Carnet, Votre nom en haut).

## Écarts

- PremierRejoint n'affiche pas le compteur « Téléchargement des documents 12/40 » : la jonction attend déjà tous les documents avant d'enregistrer le profil, la page arrive donc une fois tout téléchargé.
- Les entrées de « J'ai déjà un carnet » sont dans une carte à deux lignes plutôt que deux cartes séparées.
