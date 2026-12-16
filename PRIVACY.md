# Politique de confidentialité de Carnet Santé

Dernière mise à jour : 15 décembre 2026.

Carnet Santé est un carnet de santé familial pour Android, qui fonctionne sans compte et sans serveur. Cette politique décrit ce que l'application fait des données. Elle vaut pour l'application `fr.carnetsante`, quel que soit le canal d'installation (Google Play, F-Droid, dépôt F-Droid du développeur, APK des GitHub Releases).

## En résumé

- **Aucune donnée ne quitte le téléphone sans une action volontaire de votre part** (export, sauvegarde, publication dans Health Connect).
- **Le développeur ne collecte, ne reçoit et ne voit aucune donnée.** L'application ne demande pas l'accès à Internet, n'utilise ni compte, ni serveur, ni traceur, ni publicité, ni mesure d'audience, ni rapport de plantage.
- Les données sont **chiffrées sur le téléphone** et ne sont jamais vendues, louées ni partagées.

## Responsable et contact

L'application est développée par un particulier, propriétaire du compte GitHub [btlspace](https://github.com/btlspace). Comme aucune donnée ne lui est transmise, il n'est pas responsable de traitement des données saisies : c'est vous qui les détenez sur votre appareil.

Pour une question sur cette politique : ouvrez une issue sur [github.com/btlspace/carnet-sante](https://github.com/btlspace/carnet-sante/issues), **sans y mettre de donnée de santé**. Pour un problème de sécurité, suivez [SECURITY.md](SECURITY.md).

## Données traitées sur le téléphone

Vous pouvez saisir, pour chaque profil (personne de la famille ou animal) :

- identité du profil : nom ou prénom, date de naissance, sexe, espèce pour un animal ;
- mesures : poids, taille, tension, fréquence cardiaque, glycémie, saturation en oxygène, température, pas, sommeil, activité ;
- dossier médical : consultations, vaccins, allergies, antécédents, traitements, prescriptions, prises de médicaments, analyses, examens, documents PDF, soignants et établissements ;
- cartes et papiers : photos ou PDF de la carte Vitale, de la carte mutuelle, d'une attestation ou d'une pièce d'identité ;
- journal : humeur, notes de sommeil, notes libres ;
- suivi bébé : repas (tétées, biberons, volumes, heures) et couches (contenu, couleur, quantité, notes, photos).

Ces données sont enregistrées dans le stockage privé de l'application, dans un **coffre chiffré** : base SQLCipher et documents chiffrés en AES-256-GCM. La clé est protégée par le Keystore Android et ne s'ouvre qu'après une authentification du téléphone (biométrie forte ou code). Le coffre se reverrouille automatiquement après le délai choisi. Les captures d'écran sont bloquées par défaut et les sauvegardes automatiques d'Android sont désactivées.

## Health Connect

Health Connect est **facultatif**. Si vous l'activez, vous choisissez un seul profil à associer et, type par type, ce que Carnet Santé peut lire ou écrire.

| Usage | Types de données |
| --- | --- |
| Lecture et écriture | poids, taille, tension artérielle, fréquence cardiaque, glycémie, saturation en oxygène, température corporelle, pas, sommeil, séances d'exercice |
| Lecture seule | calories actives, calories totales, distance |
| Lecture de l'historique | données antérieures à l'autorisation, pour reprendre votre historique |

- **Lecture** : pour afficher ces mesures dans le carnet du profil associé, avec leurs courbes et statistiques. Les données lues sont copiées dans le coffre chiffré.
- **Écriture** : seules les mesures que vous saisissez dans Carnet Santé peuvent être publiées dans Health Connect. Les données importées ne sont jamais republiées automatiquement.
- Les échanges n'ont lieu qu'après déverrouillage du coffre.
- Les données de Health Connect ne sont **ni transférées à un tiers, ni utilisées pour de la publicité, ni pour évaluer une solvabilité, une assurabilité ou une aptitude à l'emploi**. Leur usage se limite à l'affichage et au suivi dans l'application, conformément aux exigences d'usage limité de Health Connect.
- Les données publiées dans Health Connect sont ensuite accessibles aux autres applications que vous y autorisez. Vous pouvez retirer les permissions à tout moment dans les réglages Android. La suppression dans Health Connect demande un choix explicite et ne concerne que les mesures créées par Carnet Santé.

## Rappels de médicaments

Les rappels sont facultatifs. Pour sonner quand le coffre est verrouillé, ils conservent **hors du coffre**, dans les préférences privées de l'application (exclues des sauvegardes Android) : l'identifiant opaque de chaque traitement concerné, ses heures de prise, ses dates de début et de fin, l'heure des alarmes, les réponses données depuis une notification jusqu'au prochain déverrouillage, l'heure d'une prise reportée, la dernière heure à laquelle les rappels ont été programmés et, jusqu'à deux heures après l'heure prévue, les heures des prises déjà notées dans l'application, pour ne pas les rappeler. Cela vaut aussi pour un traitement **sans rappel** : son identifiant et ces heures restent alors hors du coffre jusqu'à la reprogrammation suivante des rappels (ouverture de l'application, redémarrage du téléphone ou modification d'un rappel), donc parfois plus de deux heures. Le prénom, le médicament et la dose n'y figurent qu'avec l'option « Rappel avec le nom du médicament » ; en mode discret, aucun nom n'est conservé ni affiché.

## Chrono d'une tétée

Le suivi bébé est facultatif. Pendant qu'une tétée est chronométrée, pour que les boutons de sa notification marchent coffre verrouillé, l'application garde **hors du coffre**, dans ses préférences privées (exclues des sauvegardes Android) : l'heure de début, les minutes passées à chaque sein, le sein en cours, si le chrono est en pause, l'heure de fin quand « Terminer » a été touché, l'identifiant opaque du profil (sans nom) et s'il a été lancé dans la démo. Ces données sont effacées dès que le repas est enregistré dans le coffre ou que la tétée est annulée ; celles d'une tétée lancée dans la démo le sont aussi en quittant la démo. Le chrono s'arrête de compter au bout de trois heures. La notification « Tétée en cours » affiche le chrono et le sein, **sans nom**, y compris sur l'écran de verrouillage.

## Widgets et raccourcis

Les widgets d'écran d'accueil et les raccourcis de l'icône sont facultatifs : rien ne s'affiche tant que vous n'en posez pas un. Ils n'ouvrent jamais le coffre et ne montrent que ce qui est déjà gardé hors du coffre pour les rappels.

- **Prises du jour** affiche les heures des prises du jour des traitements avec rappel, et le nom du médicament seulement avec « Rappel avec le nom du médicament ». Pour savoir quelles prises sont déjà notées, l'application garde aussi hors du coffre, pour la journée, l'identifiant opaque du traitement, l'heure prévue et le statut (prise ou non prise) des prises notées dans le carnet. « Pris » sur le widget est gardé comme une réponse à une notification, jusqu'au prochain déverrouillage.
- **Humeur** garde hors du coffre, jusqu'au prochain déverrouillage, le niveau choisi (de 1 à 5) et l'heure, puis l'ajoute au journal de la personne affichée (ou de la première personne du carnet). Le widget montre ce niveau pendant une heure ; quiconque voit l'écran d'accueil du téléphone le voit aussi.
- **Carnet santé** (tout-en-un) réunit les trois : la prochaine prise avec « Pris », les visages d'humeur et l'accès rapide, avec les mêmes données et les mêmes règles que ci-dessus.
- **Accès rapide** et les raccourcis n'affichent aucune donnée : ils ouvrent l'application, qui demande le déverrouillage, puis le formulaire.

L'application garde aussi hors du coffre ses réglages d'affichage (thème, unités de la glycémie et de la tension) et l'identifiant opaque du dernier profil affiché (un identifiant aléatoire, sans nom), pour rouvrir le carnet sur cette personne.

Ces préférences sont privées à l'application et exclues des sauvegardes Android.

## Permissions demandées

| Permission | Pourquoi |
| --- | --- |
| Biométrie (`USE_BIOMETRIC`) | Déverrouiller le coffre |
| Health Connect | Voir la partie précédente ; chaque type est demandé séparément |
| Notifications (`POST_NOTIFICATIONS`) | Afficher les rappels (demandée quand un rappel est activé) et le chrono d'une tétée en cours |
| Alarmes exactes (`SCHEDULE_EXACT_ALARM`) | Sonner à l'heure précise, facultative |
| Démarrage (`RECEIVE_BOOT_COMPLETED`) | Reprogrammer les rappels après un redémarrage |
| Appareil photo (`CAMERA`) | Scanner un QR code de santé, photographier une carte (carte Vitale, mutuelle…) pour la ranger dans « Cartes et papiers », ou une couche dans le suivi bébé ; demandée à l'ouverture de l'appareil photo. L'image d'un QR code n'est ni enregistrée ni envoyée ; la photo d'une carte ou d'une couche va directement dans le coffre chiffré, jamais dans la galerie, et n'est jamais analysée. « Choisir une image » et « Choisir des photos » fonctionnent sans elle |

L'application ne demande **pas** l'accès à Internet, à la localisation, aux contacts ni au micro.

## Exports et sauvegardes

- Les exports PDF, FHIR/JSON, CSV et ZIP sont une **sortie volontaire** du coffre : ils sont lisibles par quiconque les reçoit. Ils sont préparés dans un cache privé puis enregistrés là où vous le choisissez. Une fois enregistrés hors de l'application, ils restent sous votre contrôle.
- Les cartes et papiers d'un profil (carte Vitale, carte mutuelle, attestation…) restent dans le coffre chiffré et la sauvegarde chiffrée, jamais dans les exports FHIR, CSV ou ZIP. « Envoyer » les copie en PDF lisible, à leur nom, vers l'application que vous choisissez dans le partage Android : le destinataire les reçoit en clair.
- Le numéro de sécurité sociale, facultatif, reste dans le coffre chiffré et s'affiche masqué. Il n'est écrit que dans le PDF « Résumé de santé », où vous pouvez le décocher, et dans la sauvegarde chiffrée ; jamais dans les exports FHIR, CSV, ZIP ou QR code.
- Le partage d'une fiche de soignant ou d'établissement (carte de visite vCard) et « Ajouter aux contacts du téléphone » ne transmettent que ses coordonnées (nom, spécialité, établissement, téléphone, e-mail, adresse, lien), jamais ses notes ni les éléments du carnet. Le contact n'est créé qu'une fois validé dans l'application Contacts, qui le garde alors hors du coffre. L'application n'obtient aucun accès à vos contacts.
- La sauvegarde complète `.csbk` est chiffrée par une phrase secrète que vous choisissez (Argon2id et AES-256-GCM). **Personne ne peut la récupérer à votre place** : sans elle, la sauvegarde est illisible.
- L'import d'un fichier (FHIR, PDF, sauvegarde) ou d'un QR code scanné ne se fait que sur votre action, après un aperçu. La signature d'un QR code SMART Health Card n'est pas vérifiée, car l'application ne se connecte pas à Internet : l'aperçu le rappelle.
- « Résumé en QR code » affiche à l'écran, sans créer de fichier, un QR code SMART Health Card de vos allergies, traitements en cours, antécédents et vaccins, avec votre nom et votre date de naissance. Il est lisible par quiconque le scanne ou le photographie, et « Partager l'image » le transmet à l'application que vous choisissez. Il est signé par une clé créée sur ce téléphone, qui ne prouve pas votre identité.
- « Ajouter à l'agenda », sur un rendez-vous à venir, ouvre l'application d'agenda du téléphone avec un événement prérempli, que vous enregistrez vous-même. L'application ne demande aucun accès à l'agenda et ne le lit pas. Par défaut, l'événement ne contient que le nom du soignant, la date et l'adresse ; le motif et la liste à préparer n'y sont ajoutés que si vous l'activez. Un agenda peut être synchronisé en ligne : l'événement suit alors les règles de votre agenda.

## Conservation et suppression

Les données restent sur le téléphone tant que vous ne les supprimez pas. Vous pouvez supprimer un élément ou un profil depuis le carnet. Désinstaller l'application efface le coffre et ses clés ; les données publiées dans Health Connect et les fichiers exportés restent là où ils sont, jusqu'à ce que vous les supprimiez.

## Enfants et animaux

Carnet Santé s'adresse aux adultes. Un adulte peut y tenir le carnet de ses enfants ou de ses animaux ; ces profils restent dans le même coffre, sur le même téléphone.

## Version debug

Le paquet `fr.carnetsante.debug` (« Carnet Santé (debug) ») sert aux essais. Sa clé de signature est publique : n'y saisissez pas de données réelles.

## Pas un dispositif médical

Carnet Santé aide à garder une trace. Il ne pose pas de diagnostic et ne remplace pas l'avis d'un professionnel de santé.

## Modifications

Toute modification de cette politique est publiée dans ce fichier, dont l'historique reste consultable sur GitHub. La date en haut indique la dernière mise à jour.
