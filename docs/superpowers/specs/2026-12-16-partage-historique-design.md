# Profil partagé : qui a fait quoi — conception

Date : 16 décembre 2026. Demande du mainteneur : sur un profil partagé, afficher qui a fait chaque enregistrement, avec un historique des modifications (« git ? »). Maquette validée (« Je valide », 16 décembre 2026) : page « Partage d'un profil », rangée « Qui a fait quoi », écrans ConsultationAuteur, ElementModifs et PartageActivite, rangée « Activité du profil » de PartageActif, **règle 52** de la planche « Système de design ». Suite de [rester à jour](2026-12-16-partage-rester-a-jour-design.md).

## Pas de git

Le journal d'opérations du partage dit déjà qui a changé quel champ et quand : chaque champ porte une horloge hybride dont la fin est l'identifiant du téléphone. On garde donc ce qui change, au moment où ça change, plutôt qu'un dépôt git (lourd, inutile pour des fiches de quelques champs, et sans chiffrement de bout en bout).

## Ce qui est gardé

- Une **version** (`ShareVersion`, core) par ligne de profil changée : la ligne (`ENTRY/id`, `PROFILE/id`, `DOCUMENT/id`…), le moment, le téléphone auteur (celui du champ le plus récent), le genre (création, modification, suppression), les champs après et ceux d'avant qui ont changé.
- Elle est calculée par `ShareHistory.between` à chaque écriture d'un profil partagé : saisie sur ce téléphone (`VaultRepository.commit`) ou fusion d'une synchro (`commitShare`). Rejoindre un partage n'ajoute rien : toutes les lignes arrivent d'un coup, sans auteur utile.
- Stockage : table `history` du coffre (base v5, migration 4 → 5, vide au départ : l'historique commence avec la mise à jour). **Local seulement** : jamais dans le partage, une sauvegarde ou un export. Elle part avec le partage (quitter, supprimer le profil).
- Le texte de chaque version est gardé sans limite de temps. Un document supprimé ne l'est pas : rétablir une version qui le citait la rétablit sans lui.

## Ce que l'utilisateur voit

- **Auteur** (ConsultationAuteur) : sous la bande d'un enregistrement d'un profil partagé, « Noté par Téléphone de Lou » ou « Noté par vous », « 12 déc. à 11:40 · modifié 2 fois depuis ». Disque sapin plein pour ce téléphone, gris pour les autres : pas de couleur par personne. Sans version connue (enregistrement antérieur), le nom vient de `ShareMeta.creators` et la ligne n'ouvre rien.
- **Modifications** (ElementModifs) : les versions, la plus récente en tête (« Version actuelle »), chacune avec son téléphone, son moment, les champs changés et l'ancienne valeur barrée. « Revenir à cette version » (après confirmation) remet les valeurs et crée une nouvelle version : rien n'est effacé. Une suppression ne se rétablit pas d'ici.
- **Activité du profil** (PartageActivite), depuis « Partage du profil » : tout ce qui a changé, par jour, filtrable par téléphone (« Tout », chaque autre téléphone, « Ce téléphone »). Chaque ligne ouvre les versions de son élément. Les 1 000 dernières versions sont listées.
- Rien de cela en mode démo.

## Limites

- Un enregistrement est un seul champ du partage (`entry`) : l'auteur d'une version est celui de la dernière écriture de l'enregistrement, pas de chaque champ affiché.
- Chaque téléphone garde son propre historique, à partir du moment où il a la mise à jour.
