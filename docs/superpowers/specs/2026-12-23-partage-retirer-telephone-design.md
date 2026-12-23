# Retirer un téléphone d'un partage (règle 55)

Date : 2026-12-23. Maquette : page « partage », rangée « Retirer un téléphone du partage » (PartageActif modifié, PartageRetirer,
PartageRetireFait, PartageRetireVu, PartageCleChangee). Construit sur le stockage au format 2
([2026-12-23-partage-stockage-v2-design.md](2026-12-23-partage-stockage-v2-design.md)).

## Avant, après

Avant, on ne pouvait que quitter un partage soi-même. Écarter un autre téléphone (perdu, vendu, séparation) demandait de couper son
accès dans le stockage, et il gardait la clé : s'il retrouvait le dossier, il relisait tout.

Après, la ligne d'un autre téléphone, dans « Téléphones du partage », ouvre « Retirer un téléphone ». Le partage change d'espace et
de clé. Le téléphone retiré ne peut plus rien lire de nouveau ni rien envoyer. Il garde ce qu'il avait déjà reçu, et l'écran le dit
avant de confirmer.

## Ce que fait « Retirer ce téléphone »

Sur le téléphone qui retire (A), qui retire B :

1. **Une synchronisation complète d'abord** : les envois en attente partent et tout ce que les autres ont envoyé est fusionné. Si
   elle échoue (hors ligne, stockage injoignable), rien d'autre n'est fait et l'écran donne la raison (règle 48).
2. **Un nouvel espace avec une nouvelle clé** : un identifiant d'espace et une clé de 32 octets tirés au hasard. L'archive du nouvel
   espace est écrite à partir de la copie locale, avec les horodatages de l'ancien partage (pas de nouveaux) ; tous les PDF sont
   rangés dans les fichiers `documents-` du nouvel espace ; le journal de A y est écrit. B n'est plus dans la liste des téléphones.
3. **Le partage local passe au nouvel espace** (un seul enregistrement, comparer-puis-écrire comme une synchro).
4. **Un avis dans l'ancien espace** : le fichier `avis`, chiffré avec l'ancienne clé, dit qui a retiré, quand, et quels téléphones
   sont retirés. Puis tout le reste de l'ancien espace est effacé (journaux, archive, documents, format 1).

Si l'étape 4 échoue (la connexion tombe juste à ce moment), le nouvel espace est déjà en place : l'ancien est noté « à fermer » dans
l'état du partage et la synchro suivante écrit l'avis et efface avant tout le reste. L'écran « Téléphone retiré » le dit alors.

Selon le stockage :

| Stockage | Nouvel espace |
|---|---|
| Nextcloud clé en main, téléphone qui a créé le partage | Un nouveau dossier et un nouveau lien public protégé par un nouveau mot de passe, comme « Protéger ». L'ancien lien reste : il ne mène plus qu'à l'avis. |
| Nextcloud clé en main, téléphone qui a rejoint | Impossible : il n'a que le lien, pas le compte. La ligne du téléphone l'explique, sans proposer l'action. |
| WebDAV avec son propre accès | Un nouveau dossier à côté de l'ancien, avec le même accès. |
| Dossier du téléphone | Un nouveau sous-dossier dans le même dossier choisi. L'app de synchronisation le copie comme le reste. |

## Sur les autres téléphones

À sa prochaine synchro, chaque téléphone du partage trouve l'avis dans l'ancien espace et s'arrête là (rien n'est envoyé dans un
espace fermé) :

- **Le téléphone retiré (B)** voit « Ce téléphone ne fait plus partie du partage » (PartageRetireVu), avec qui et quand. Le profil
  reste tel quel. Trois choix : le garder comme un profil ordinaire (le partage est oublié, comme « Quitter »), rejoindre de nouveau
  avec le nouveau QR code, ou le supprimer de ce téléphone (avec confirmation). Rien n'est effacé à distance.
- **Un téléphone qui reste (C)**, dans un partage à trois ou plus, voit « Le partage a changé de clé » (PartageCleChangee) et
  l'Accueil affiche « Partage en attente ». Il scanne une fois le nouveau QR code, affiché par A. Aucune clé ne passe par le
  stockage (règle 42).

Tant que le QR code n'est pas scanné, les saisies de B et C restent sur leur téléphone et sont gardées pour la suite.

## Rejoindre de nouveau : ce que deviennent les modifications pas encore envoyées

C'était la question laissée ouverte par le plan. Choix : **elles sont fusionnées, comme celles d'un autre téléphone.**

Quand un téléphone dont le partage est fermé (retiré ou clé changée) scanne l'invitation du nouvel espace du même profil :

1. le profil est d'abord rechargé depuis l'archive du nouvel espace, comme pour un premier « Rejoindre » ;
2. chaque champ dont l'horodatage local est plus récent que celui de l'archive (ou absent de l'archive), et chaque suppression
   locale plus récente, devient une modification de ce téléphone, horodatée comme à l'origine ;
3. ces modifications sont fusionnées par les règles habituelles (le plus récent gagne, l'autre version reste dans « Modifications en
   conflit », une modification non vue l'emporte sur une suppression), puis envoyées.

Ainsi rien n'est perdu, même un envoi fait juste avant le retrait et que A n'avait pas encore lu. Le téléphone garde son identifiant
et son nom : l'activité du profil et les auteurs restent justes. Les conflits qu'il gardait restent aussi.

Rejoindre par-dessus un profil déjà présent reste refusé dans les autres cas (après « Quitter », une restauration, un profil
ordinaire) : seul un partage fermé par un retrait se fusionne.

Une invitation de l'ancien espace (un vieux QR code, une ancienne clé de secours) ne mène plus à rien : « Ce partage a changé de clé :
demandez le nouveau QR code. »

## Clé de secours

La clé de secours enregistrée connaît le profil par son espace : le nouvel espace la rend incomplète, et le rappel de protection la
compte comme à refaire. L'écran « Téléphone retiré » met « Refaire la clé de secours » en avant.

## Choix faits en codant

- Tout téléphone du partage peut en retirer un autre, sauf la limite Nextcloud ci-dessus. Pas de propriétaire.
- Pas de date d'expiration des invitations.
- Le téléphone qui retire n'a pas besoin que les autres soient en ligne.
- L'ancien lien Nextcloud n'est pas supprimé, pour que les autres téléphones lisent l'avis. Il ne contient plus que ce petit fichier
  chiffré ; on peut le supprimer à la main dans Nextcloud plus tard.
- Deux téléphones qui retirent en même temps : le second voit l'avis du premier pendant sa synchro préalable et s'arrête.
- Un avis illisible (abîmé, ou d'une autre clé) est ignoré : la synchro continue comme avant.

## Code

- `ShareCrypto` : `ShareNotice` (format 2, espace, appareil et nom de qui retire, date, téléphones retirés), scellé avec le contexte
  `share/v2/{espace}/avis`.
- `ShareEngine` : `NOTICE = "avis"`, `notice()`, `close(notice)` (écrit l'avis puis efface le reste de la racine de l'espace),
  `localChanges(...)` (les modifications d'un téléphone qui rejoint de nouveau).
- `ShareStatus` : `ended` (le partage fermé par un avis : retiré ou clé changée, par qui, quand) et `closing` (l'ancien espace à
  fermer, avec sa clé et son accès, cachés dans `toString`).
- `ShareRunner` : `remove(profileId, device, target, space)`, `rejoin` (appelé par `join` pour un profil dont le partage est fermé),
  `run` qui ferme d'abord l'ancien espace en attente et s'arrête sur un avis, `sync` qui ne fait rien pour un partage fermé.
- Application : PartageActif (lignes des autres téléphones), PartageRetirer, PartageRetireFait, PartageRetireVu, PartageCleChangee,
  « Partage en attente » sur la puce des onglets, le nouveau lien Nextcloud pour le téléphone qui a créé le partage.
