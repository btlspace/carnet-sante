# Rangement du stockage d'un partage (format 2) — conception

Date : 23 décembre 2026. Demande du mainteneur (16 décembre 2026) : un dossier chiffré de type archive plutôt que des sous-dossiers, pour ne pas remplir « Récents » de Nextcloud. Choix sur la carte du fil de conception (23 décembre 2026) : **un fichier par téléphone + une archive**. Voir la note `n-partage-5` de la maquette (page « Partage d'un profil »). Aucun écran ne change.

## Avant (format 1)

Par profil partagé, dans le dossier de l'espace :

- `paquets/{téléphone}/{n}` : un fichier par envoi (toutes les 10 s après une saisie) ;
- `pieces/{sha256}` : un fichier par PDF ;
- `appareils/{téléphone}` : le nom de chaque téléphone ;
- `instantane` : l'état complet, refait tous les 50 envois ou tous les 7 jours.

Un mois d'usage à deux téléphones laisse des centaines de fichiers, et chaque saisie en crée un nouveau.

## Après (format 2)

Trois sortes de fichiers, tous à la racine de l'espace, sans sous-dossier :

- `journal-{téléphone}` : **le journal du téléphone**. C'est le seul fichier qu'il réécrit à chaque envoi. Il contient son nom, ce qu'il a déjà reçu des autres (`applied`), ses envois encore utiles, numérotés comme avant, et l'index de ses paquets de documents.
- `archive` : **l'état complet du profil**, au même rythme qu'`instantane`. Un nouveau téléphone part de l'archive puis lit les journaux.
- `documents-{téléphone}-{k}` : **les PDF**, rangés par paquets d’au plus 4 Mo. Un téléphone ne réécrit que son dernier paquet (moins de 4 Mo), puis en ouvre un nouveau quand il est plein. Un PDF plus gros a son propre paquet.

Pour deux téléphones et quelques PDF, cela fait environ 5 fichiers. Entre deux saisies, un seul fichier change : le journal du téléphone qui écrit.

Chaque fichier est chiffré (AES-256-GCM, après gzip), lié à son nom et à l'espace (`share/v2/{espace}/…`). Un fichier renommé ou copié d'un autre partage est refusé.

### Choix de conception (non confirmés)

- **Les PDF ne sont pas dans l'archive.** Une archive qui les contient serait renvoyée en entier, PDF compris, à chaque mise à jour de l'état (des dizaines de Mo). Elle devrait aussi tenir en mémoire sur le téléphone, ce que la correction B5 a justement évité. Des paquets de 4 Mo par téléphone gardent l'idée de l'archive (peu de fichiers, sans sous-dossier) sans ce coût.
- **Le journal s'allège.** Un envoi est retiré du journal quand l'archive le contient et que tous les autres téléphones du partage l'ont reçu (d'après leur propre journal). Un téléphone qui n'a pas écrit son journal depuis 180 jours ne retient plus cet allègement. S'il revient, il voit un trou, signalé comme aujourd'hui (paquet illisible).
- **Le journal d'un téléphone n'est jamais remplacé par une copie vide.** S'il est illisible, absent alors que le téléphone a déjà envoyé, ou plus ancien que ce que le téléphone a envoyé, la synchro s'arrête avec un message et réessaie plus tard. Une application de synchronisation peut être en train de le copier.
- **L'allègement attend deux archives.** Un envoi sort du journal seulement si l'archive précédente le contient aussi, car un téléphone peut être en train de rejoindre depuis elle. Si un trou apparaît juste après avoir rejoint, le téléphone relit l'archive une fois.
- **Un téléphone qui a quitté le partage** garde son journal sur le stockage. Il retient l'allègement des autres pendant 180 jours. Le lot « retirer un téléphone » s'en chargera.
- **Les PDF supprimés restent dans les paquets** jusqu'à ce que le paquet soit réécrit. C'est de la place perdue, pas une fuite : tout est chiffré.

## Passage du format 1 au format 2 (migration automatique)

Recommandé sur la carte du 23 décembre 2026.

- Un téléphone mis à jour lit les deux formats. Pour chaque autre téléphone, il prend ses envois dans son journal s'il existe, sinon dans `paquets/`. Les envois sont numérotés de la même façon dans les deux formats, donc rien n'est relu deux fois ni perdu.
- Il n'écrit que le format 2. À sa première synchro, il écrit son journal, puis l'archive avec tous les PDF du profil rangés dans ses paquets.
- Un téléphone pas encore mis à jour ne voit pas les changements écrits au format 2. Il les reçoit tous dès qu'il a la nouvelle version.
- Les fichiers du format 1 (`paquets/`, `pieces/`, `appareils/`, `instantane`) sont supprimés seulement quand quatre conditions sont réunies :
  - tous les téléphones connus du partage ont un journal ;
  - chacun a reçu tous les anciens envois des autres ;
  - l'archive les contient aussi (sinon elle est d'abord réécrite) ;
  - tous les PDF sont dans des paquets.
  Jusque-là, ils restent lus.
- Rejoindre un partage marche avec `archive` comme avec `instantane`.

## Ce qui ne change pas

Les ops, l'horloge, la fusion, les conflits, l'historique et l'auteur (règle 52) restent les mêmes. L'invitation et la clé de secours ne changent pas. Seul le rangement des fichiers change.

## Code

- `ShareTransport.delete(path)` : nouvelle opération, utilisée seulement pour le ménage du format 1. Elle est implémentée en WebDAV (DELETE) et dans le dossier du téléphone.
- `ShareCrypto` : `ShareJournal`, `ShareDocuments`, et l'archive (`ShareCheckpoint` avec le format 2).
- `ShareEngine` : `push` réécrit le journal, `pull` lit les journaux ou `paquets/`, et les PDF dans les paquets ou `pieces/`. `checkpoint` écrit l'archive et fait le ménage. `join` lit `archive` ou `instantane`.
- `ShareRunner` : le nom du téléphone va dans le journal, et le contrôle « dossier disparu » regarde le journal (ou `appareils/` avant la migration).
