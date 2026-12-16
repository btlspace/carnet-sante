# Synchroniser un profil entre deux utilisateurs — conception

Date : 15 décembre 2026. Demande du mainteneur : « pouvoir synchroniser un profil entre deux utilisateurs », avec un serveur libre auto-hébergé (URL et jeton dans les réglages), la gestion des conflits de synchro, et d'autres pistes (WebDAV, Drive…). Étude complète et comparatif : document « Synchroniser un profil entre deux utilisateurs » (Claude Doc du projet).

## Décisions du mainteneur (15 décembre 2026)

- **Accès réseau accepté** : l'app demande la permission `INTERNET`, la synchro est désactivée par défaut et ne joint que l'adresse saisie par l'utilisateur. README et PRIVACY.md seront réécrits en conséquence : « aucun serveur du développeur ; le réseau ne sert qu'à joindre le stockage que vous choisissez ».
- **Tout est récupéré** : chaque synchro télécharge toutes les données du profil, pièces jointes comprises. Pas de téléchargement à la demande : chaque téléphone garde une copie complète, utilisable hors ligne.
- **Premier transport : WebDAV sur Nextcloud**, puis le serveur `carnet-sync` (auto-hébergeable sur un NAS). Accès clé en main par lien de partage Nextcloud, décidé le 16 décembre 2026 (voir « Partage »).
- **Trois types de stockage** (décision du 16 décembre 2026) : Nextcloud clé en main (par défaut), WebDAV avec ses propres accès, ou un dossier du téléphone qu'une autre application synchronise (Syncthing, FolderSync, une application de stockage en ligne…). En mode dossier, Carnet Santé n'utilise pas le réseau.

## Intention

Deux personnes (par exemple deux parents) tiennent le même profil, chacune sur son téléphone, et voient les saisies de l'autre. Rien n'est lisible par le stockage ni par le serveur : chiffrement de bout en bout, clé transmise en personne par QR code. Le QR code ne porte jamais les identifiants personnels de celui qui partage (voir « Partage »).

## Principe

- Chaque modification d'un profil partagé devient une liste d'**opérations par champ** (dossier X, champ `notes` = … ; un élément du carnet est un seul champ, sa révision entière), horodatées par une **horloge logique hybride** (heure, compteur, identifiant du téléphone).
- Les opérations partent par **paquets** numérotés par téléphone, chiffrés en AES-256-GCM avec la clé de l'espace. Un téléphone n'écrit que ses propres paquets `paquets/{appareil}/{numéro}` et son nom `appareils/{appareil}` ; les pièces jointes `pieces/{sha256}` (nommées par leur empreinte) et l'instantané `instantane` peuvent être réécrits par n'importe quel téléphone, et toute version complète de ces fichiers est valable.
- Le stockage n'a besoin que de déposer, lire et lister des fichiers : WebDAV (Nextcloud clé en main ou accès saisis), dossier du téléphone synchronisé par une autre application, et plus tard serveur `carnet-sync` sont des adaptateurs du même moteur. En mode dossier, Carnet Santé ne fait aucune requête réseau : c'est l'application de synchronisation choisie qui transporte les fichiers chiffrés.
- Un paquet arrivé tronqué, illisible ou en retard (cas courant avec une application de synchronisation tierce) n'est pas appliqué : les paquets suivants de ce téléphone attendent, et la synchro suivante réessaie.
- Les opérations sont tirées des écritures du coffre : à chaque écriture, le moteur compare l'ancien et le nouvel état du profil partagé, champ par champ. Aucun écran n'a à connaître la synchro.
- Coffre verrouillé : rien n'est appliqué. Les paquets reçus sont appliqués au déverrouillage.

## Périmètre d'un profil partagé

Le profil lui-même, ses éléments, documents (pièces jointes et papiers du profil), dossiers de suivi et leurs liens, ses médicaments du répertoire, et les fiches de soignants et d'établissements partagées que ses éléments citent. Les fiches de la famille que seuls d'autres profils citent, ou qu'aucun élément ne cite, ne sont pas envoyées. Une fiche que plus aucun élément du profil ne cite sort du périmètre sans être supprimée chez l'autre ; une fois partagée, elle le reste pour la synchro : ses modifications et sa suppression sont envoyées, l'instantané la transporte, et elle compte avec les fiches partagées pour la règle « une fiche par nom ». Elle revient ainsi dans le périmètre avec les mêmes valeurs sur chaque téléphone. Une fiche de ce téléphone seul qu'un élément reçu se met à citer entre dans le partage : ses champs sont envoyés comme une création de ce téléphone. Restent propres à chaque téléphone : la configuration Health Connect, l'état de publication vers Health Connect (`publishedId`, `publishedVersion`), les rappels et les réglages. Quand une révision reçue remplace le contenu d'un élément, il est marqué à republier vers Health Connect (son identifiant Health Connect est gardé).

Supprimer un profil partagé sur un téléphone le retire de ce téléphone et quitte le partage : ce n'est jamais envoyé comme une suppression à l'autre.

## Conflits

| Situation | Règle |
| --- | --- |
| Deux créations simultanées | Les deux sont gardées (UUID distincts) |
| Deux champs différents d'un même profil, dossier, document ou fiche du répertoire | Les deux sont gardés |
| Deux modifications d'un même élément du carnet (consultation, mesure…) | La révision la plus récente gagne, l'autre est gardée entière dans les conflits |
| Même champ modifié des deux côtés | Le plus récent (horloge hybride) gagne ; la valeur perdante est gardée dans la liste des conflits, récupérable |
| Suppression d'un côté, modification non vue de l'autre | La modification gagne, l'élément revient avec ses pièces jointes et ses liens, conflit « Restauré ». « Vue » se juge champ par champ : la suppression porte l'horodatage de chaque champ que son auteur avait ; une modification d'un champ plus récente que celui-ci n'a pas été vue, même si elle est plus ancienne qu'une autre modification vue |
| Suppressions concurrentes d'un même élément | Elles comptent ensemble, même celle qui a perdu contre une modification : l'élément reste supprimé si, pour chaque champ, l'une d'elles a vu sa dernière modification ; sinon il revient. Le résultat ne dépend pas de l'ordre d'arrivée des suppressions et des modifications |
| Mouvements de stock d'un médicament | Union des mouvements (chacun a son identifiant), rangés par instant puis par identifiant : deux comptages de la même seconde donnent le même stock partout |
| Lien dossier ↔ élément | Présent ou absent, le plus récent gagne |
| Même lien entre deux éléments créé des deux côtés à la fois (A lie e1 à e2, B lie e2 à e1) | Un seul lien, gardé sur l'élément d'identifiant le plus petit ; chaque téléphone qui voit le doublon envoie cette correction |
| Lien (dossier ↔ élément, ou entre éléments) vers un élément pas encore reçu, ou supprimé | Le lien garde sa valeur horodatée mais n'apparaît pas dans le coffre tant que l'élément manque ; il apparaît à l'arrivée de l'élément, et revient avec lui si une modification non vue annule la suppression (A lie e1 à e2, B supprime e2 sans avoir vu le lien, C modifie e2 sans avoir vu la suppression : e2 et le lien sont là partout). Une modification plus récente de l'élément qui porte le lien, ou sa suppression, l'emporte |
| Document supprimé qu'un élément nomme encore (suppression d'un élément ou retrait d'une pièce jointe d'un côté, révision non vue de l'autre) | Un document dont les suppressions ont vu chaque champ est dans le coffre exactement quand un élément présent le nomme : il revient avec la révision qui le nomme, et repart si une révision plus récente ne le nomme plus, quel que soit l'ordre d'arrivée |
| Suppression d'une fiche du répertoire qu'aucun élément ne cite sur ce téléphone | La fiche est supprimée aussi (sauf si un autre profil de ce téléphone la cite) |
| Résultat refusé par les règles du coffre | Les opérations fautives sont mises en quarantaine, le reste est appliqué ; la quarantaine est réessayée à chaque synchro (le refus peut venir d'un document encore en route) |
| Suppression puis annulation (même identifiant) | L'élément revient sans conflit et garde son auteur d'origine |
| Fiche de ce téléphone (soignant, établissement) du même nom qu'une fiche partagée reçue (à la jonction ou plus tard) | La fiche reçue la remplace : les éléments, liés par le nom, la suivent ; elle prend les noms et les coordonnées qui lui manquent, envoyés comme une modification de ce téléphone |
| Deux fiches partagées du même nom créées en même temps sur deux téléphones (soignant, établissement ou médicament du profil, chacune citée par le profil) | La fiche d'identifiant le plus petit est gardée partout : elle prend les noms, les coordonnées et les mouvements de stock qui lui manquent ; l'autre est supprimée. Chaque téléphone qui voit les deux envoie cette correction (mêmes valeurs, aucun conflit ; les suppressions comptent ensemble). Les éléments, liés par le nom, suivent la fiche gardée. Une modification non vue de la fiche supprimée la fait revenir, et elle est de nouveau fusionnée |

Alerte de sécurité : une prise d'un traitement notée par l'autre téléphone moins d'une heure avant ou après une prise saisie ici est signalée.

## Partage

« Partager ce profil » crée un espace (identifiant opaque, clé aléatoire de 256 bits gardée dans le coffre). Le QR code d'invitation s'affiche à l'écran, sans fichier.

Décision du mainteneur (16 décembre 2026) : **le QR code ne porte jamais les identifiants personnels du stockage** (identifiant, mot de passe ou mot de passe d'application du compte de celui qui partage). Les accès WebDAV diffèrent d'une personne à l'autre ; chacun garde les siens dans son coffre.

**Trois types de stockage** (décision du mainteneur, 16 décembre 2026), proposés en tuiles de choix sur l'écran Stockage, puis le formulaire du type choisi :

| Tuile | Ce que saisit celui qui partage | Ce que porte le QR code | Ce que fait celui qui rejoint |
| --- | --- | --- | --- |
| **Nextcloud** (par défaut, clé en main) | L'adresse de son Nextcloud, puis connexion dans le navigateur | Lien public et son mot de passe, clé, espace, profil | Rien d'autre à saisir |
| **WebDAV** | Adresse du dossier commun, identifiant, mot de passe | Clé, espace, profil | Saisit ses propres accès, ou choisit un dossier |
| **Dossier du téléphone** | Un dossier choisi dans le sélecteur d'Android | Clé, espace, profil | Choisit son propre dossier, ou saisit des accès WebDAV |

**1. Nextcloud, clé en main (par défaut).** Celui qui partage saisit l'adresse de son Nextcloud et touche « Se connecter à Nextcloud » :

1. L'app ouvre la connexion Nextcloud (Login Flow v2 : `POST {serveur}/index.php/login/v2`) dans le navigateur ; la personne s'y connecte et autorise l'app. L'app interroge le point de retour toutes les 2 secondes, 20 minutes au plus (durée de validité du jeton), et l'attente s'annule (« Annuler », verrouillage du coffre). Elle reçoit l'adresse du serveur, l'identifiant et un **mot de passe d'application** propre à Carnet Santé, révocable dans les réglages de sécurité de Nextcloud. Il reste dans le coffre de ce téléphone seul.
2. Avec ce mot de passe d'application, l'app crée le dossier `Carnet santé/{espace}` (WebDAV `MKCOL`) puis un **lien de partage public** sur ce dossier (API OCS de partage : type 3, droits lecture, modification, création et suppression, protégé par un mot de passe aléatoire fort tiré par l'app).
3. Le QR code d'invitation porte : la racine WebDAV publique du lien `{serveur}/public.php/dav/files/{jeton}/`, le mot de passe du lien, la clé, l'espace, l'identifiant et le nom du profil.

Celui qui rejoint scanne et n'a rien d'autre à saisir : il lit et écrit les fichiers chiffrés par le lien public (authentification `anonymous` + mot de passe du lien, Nextcloud 29 ou plus récent). Il ne se connecte à aucun compte. Il peut à son tour inviter une troisième personne : son QR code porte le même lien.

**2. WebDAV, avec ses propres accès** (anciennement « Configuration avancée »). La personne saisit l'adresse WebDAV du dossier commun (celui qui contient le dossier de l'espace), son identifiant et son mot de passe. Le QR code ne porte alors que la clé, l'espace, l'identifiant et le nom du profil ; celui qui rejoint saisit ses propres accès à ce même dossier (par exemple un dossier Nextcloud partagé avec son compte, ou un compte du même NAS). Ce type sert aussi aux stockages WebDAV qui ne sont pas Nextcloud. À la jonction par un QR code qui porte un lien, un petit bouton « Configuration avancée » permet encore d'utiliser ses propres accès ou un dossier à la place du lien.

**3. Dossier du téléphone.** Chaque téléphone choisit un dossier dans le sélecteur de dossiers d'Android (le dossier qui contient celui de l'espace) ; l'app garde l'autorisation d'y accéder d'un démarrage à l'autre. Une autre application, choisie par l'utilisateur, garde ce dossier synchronisé entre les téléphones : Syncthing (recommandé : de téléphone à téléphone, sans compte), FolderSync vers un stockage de son choix, ou l'application d'un stockage en ligne. Le QR code ne porte que la clé, l'espace, l'identifiant et le nom du profil ; celui qui rejoint choisit son propre dossier, synchronisé avec celui de l'autre. **Carnet Santé n'utilise pas le réseau dans ce mode** : il lit et écrit des fichiers chiffrés dans le dossier, rien d'autre.

- Chaque téléphone écrit ses propres paquets : l'application de synchronisation ne voit pas deux téléphones modifier le même paquet. Un fichier est écrit sous un nom temporaire puis renommé quand le dossier le permet, sinon écrit puis relu pour vérification.
- L'application tierce peut livrer un fichier en retard, à moitié copié ou en double (« ….sync-conflict-… », « … (1) ») ; un stockage en ligne peut garder un fichier dans le nuage sans copie sur le téléphone. Carnet Santé ignore les noms qui ne sont pas les siens (copies de conflit, fichiers temporaires) ; un paquet tronqué ou illisible est traité comme les autres modes : rien n'est appliqué pour ce téléphone, la synchro suivante réessaie ; une pièce jointe pas encore arrivée fait échouer la synchro sans rien appliquer, jusqu'à son arrivée.
- Rejoindre avant que l'application de synchronisation ait copié les fichiers est refusé : « Aucun partage de ce profil dans ce stockage : vérifiez l'adresse ou le dossier ; avec une application de synchronisation, attendez qu'elle ait copié les fichiers, puis réessayez. »
- Si l'autorisation d'accès au dossier a été retirée (dossier supprimé, application de stockage désinstallée, autorisations réinitialisées), la synchro affiche « Carnet Santé n'a plus accès au dossier du partage : choisissez-le de nouveau dans le partage du profil. » et la page du partage propose de choisir le dossier de nouveau.

**Révocation.** Supprimer le lien de partage dans Nextcloud coupe l'accès de tous ceux qui l'utilisent : leur synchro affiche « Le lien de partage n'existe plus ou son mot de passe a changé : demandez une nouvelle invitation. » et leur copie locale reste. Révoquer le mot de passe d'application dans Nextcloud coupe l'accès du téléphone qui partage. En WebDAV avec ses propres accès, on retire l'accès de la personne à son dossier. En mode dossier, on retire le téléphone de la synchronisation de l'application tierce (par exemple, ne plus partager le dossier Syncthing avec lui). Dans tous les cas la clé de l'espace ne change pas : un accès retiré empêche de lire les fichiers à venir, pas les données déjà synchronisées.

**Ce que voit le stockage.** Le compte Nextcloud de celui qui partage contient le dossier `Carnet santé/{espace}` : des noms de fichiers techniques (numéros de paquets, empreintes des pièces jointes, identifiants d'appareils), leur taille et leur date, et rien de lisible (ni nom de profil, ni contenu). Nextcloud voit aussi qu'un lien public existe, les adresses IP qui l'utilisent et à quel rythme. En mode dossier, ce sont l'application de synchronisation et, s'il y en a un, son stockage en ligne ou ses relais qui voient ces mêmes noms techniques, tailles et dates, sans rien de lisible. Le mot de passe du lien est dans le QR code : qui photographie le QR code obtient l'accès aux fichiers chiffrés **et** la clé ; le QR code se montre donc en personne et ne s'enregistre pas.

**Format du QR code.** Préfixe `carnetsante-partage:2:` puis le JSON en base64url : transport (`webdav` pour Nextcloud et WebDAV, `dossier` pour le dossier du téléphone), espace, identifiant du profil, clé, nom du profil, et `lien` (adresse publique et mot de passe) en clé en main Nextcloud seulement, absent pour WebDAV et dossier ; une invitation `dossier` qui porte un lien est refusée. Le transport du QR code dit comment celui qui partage atteint le stockage : celui qui rejoint par une invitation sans lien peut choisir un autre type (un dossier synchronisé avec le dossier WebDAV commun, par exemple). Une invitation `carnetsante-partage:1:` (format provisoire, qui portait des identifiants, jamais publié) est refusée : « Cette invitation vient d'une version précédente de Carnet Santé : demandez-en une nouvelle. »

## Découpage

1. Moteur dans `core` (ce plan : `docs/superpowers/plans/2026-12-15-synchro-moteur.md`), testé sans téléphone ni réseau.
2. Maquette (réglages Synchronisation, Partager / Rejoindre, bandeau de conflit, état de synchro ; règle 40 ou suivante), puis branchement dans l'app : table de métadonnées, adaptateur WebDAV, accès clé en main par Nextcloud (Login Flow v2 et lien de partage public), WebDAV avec ses propres accès, dossier du téléphone (Storage Access Framework), QR code, synchro périodique, permission `INTERNET`, textes de confidentialité.
3. Serveur `carnet-sync` (dépôt à part, Docker, URL + jeton, connexion longue, UnifiedPush en option).
