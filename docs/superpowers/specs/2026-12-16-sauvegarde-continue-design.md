# La synchro comme sauvegarde — conception

Date : 16 décembre 2026. Demande du mainteneur : lier la sauvegarde et le partage de profil, car la synchro peut servir de sauvegarde. Maquette validée (« Je valide », 16 décembre 2026) : page « Partage d'un profil », rangée « La synchro comme sauvegarde », écrans ReglagesProtection, SauvegardeContinue, CleSecours et RetrouverCarnet, **règle 51** de la planche « Système de design ». Suite de [qui a fait quoi](2026-12-16-partage-historique-design.md).

## Idée

Un profil partagé a déjà une copie chiffrée, tenue à jour, sur le stockage du partage. Un profil qu'on ne partage pas peut en avoir une aussi : c'est un **partage sans invité** (« Sauvegarde continue »). Rien de neuf dans le moteur : le même partage, le même format de stockage (le lot 4, s'il est confirmé, le changera pour tous).

## Ce que l'utilisateur voit

- **Réglages › Sauvegarde** (ReglagesProtection) : « 2 profils sur 3 protégés », puis chaque profil. Un profil partagé avec un autre téléphone dit « Partagé · copie à jour il y a 2 min », un profil sans invité dit « Sauvegarde continue · … ». La coche verte indique une copie à jour, la pastille ambre une copie à vérifier. Un profil non protégé dit « Sur ce téléphone seulement », avec le bouton « Protéger Filou ». Toucher un profil protégé ouvre « Partage du profil ».
- **Protéger** (SauvegardeContinue) propose « Avec Léo et Camille » quand ce téléphone a déjà créé un partage sur un stockage capable d'en recevoir un autre :
  - un compte Nextcloud : nouveau dossier et nouveau lien public, avec le mot de passe d'application déjà gardé par le partage ;
  - un accès WebDAV personnel ou un dossier du téléphone : un nouveau sous-dossier.
  Un partage rejoint par le lien de quelqu'un d'autre ne le permet pas. « Un autre stockage » ouvre le formulaire de stockage du partage sur ce profil.
- **Clé de secours** (CleSecours) : un QR code qui ouvre tous les profils protégés, avec « Enregistrer en PDF », « Imprimer » et « Copier le code » (presse-papiers marqué sensible, vidé après une minute ou à la fermeture de la page s'il contient encore le code). Captures d'écran bloquées. « Terminé » attend « J'ai rangé ma clé de secours ». La ligne de Réglages dit « Rangée le 16 déc., hors du téléphone », ou « À refaire » quand un profil protégé depuis n'y est pas.
- **Retrouver mon carnet** (RetrouverCarnet) : un scanner de l'app (QR d'import ou « Rejoindre un partage ») reconnaît une clé de secours et ouvre cette page. Elle liste les profils et demande le nom du téléphone. « Récupérer N profils » rejoint ceux dont la clé porte l'accès (lien Nextcloud). Les autres se rejoignent un par un depuis leur ligne, avec la feuille « Rejoindre un partage » (identifiants WebDAV ou dossier à choisir).
- **Copie complète en fichier** : l'ancienne sauvegarde .csbk garde sa place. Elle seule contient les réglages, les rappels et le verrouillage.
- **Rappel de sauvegarde** (Accueil) : il ne compte que ce qu'aucune copie ne protège. Une écriture qui ne touche que des profils protégés ne compte pas (`Snapshot.touchesUnprotected`). Le rappel disparaît quand tous les profils sont protégés.

## La clé de secours

`ShareRecovery` (core) : la date et les invitations (`ShareInvite`) de chaque profil protégé, en `carnetsante-secours:1:` suivi de JSON en base64url. Comme une invitation, elle ne porte **jamais les identifiants d'un compte** : seulement le lien public et son mot de passe pour un partage Nextcloud clé en main, ou seulement la clé du partage sinon. Le téléphone ne la garde pas. `RecoveryStore` ne retient que la date où elle a été rangée et les espaces de partage qu'elle ouvre : un profil protégé à nouveau (nouvel espace) redemande de la refaire.

Qui détient la clé peut lire ces profils : la page et le PDF le disent.

## Limites et choix non confirmés

- RetrouverCarnet n'affiche pas le nombre d'éléments par profil (il faudrait télécharger chaque profil avant de le proposer).
- « Retrouver mon carnet » depuis le premier lancement (« J'ai déjà un carnet », règle 53) et « coller un code » viennent avec le lot du premier lancement.
- Le téléphone perdu reste dans la liste des téléphones du partage.
- La ligne « Exporter » reste dans « Copie complète en fichier », même si la planche ne la montre pas.
