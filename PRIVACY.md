# Politique de confidentialité de Carnet Santé

Dernière mise à jour : 24 décembre 2026.

Carnet Santé est un carnet de santé familial pour Android, qui fonctionne sans compte et sans serveur du développeur. Cette politique décrit ce que l'application fait des données. Elle vaut pour l'application `fr.carnetsante`, quel que soit le canal d'installation (Google Play, F-Droid, dépôt F-Droid du développeur, APK des GitHub Releases).

## En résumé

- **Aucune donnée ne quitte le téléphone sans une action volontaire de votre part** (export, sauvegarde, publication dans Health Connect, partage d'un profil).
- **Le développeur ne collecte, ne reçoit et ne voit aucune donnée.** L'application n'utilise ni compte, ni serveur du développeur, ni traceur, ni publicité, ni mesure d'audience, ni rapport de plantage.
- Les données sont **chiffrées sur le téléphone** et ne sont jamais vendues ni louées.
- Aucun serveur du développeur : le réseau ne sert qu'à joindre le stockage que vous choisissez, et, si vous activez la lecture avancée des ordonnances, à télécharger une fois son modèle depuis huggingface.co. La synchronisation est désactivée par défaut. Voir « Partage d'un profil » et « Lecture avancée des ordonnances ».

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

Ces données sont enregistrées dans le stockage privé de l'application, dans un **coffre chiffré** : base SQLCipher et documents chiffrés en AES-256-GCM. La clé est protégée par le Keystore Android et ne s'ouvre qu'après une authentification du téléphone (biométrie forte ou code). Le coffre se reverrouille automatiquement après le délai choisi. Une saisie en cours (formulaire modifié, pas encore enregistré, ou formulaire rempli par la lecture d'un document) reste alors dans la mémoire vive de l'application, avec les PDF qui lui sont joints et, pour un document lu, le texte lu, pour être retrouvée après le déverrouillage : elle n'est jamais écrite sur le stockage et disparaît si l'application est fermée. Les captures d'écran sont bloquées par défaut et les sauvegardes automatiques d'Android sont désactivées.

## Lecture des documents

Un PDF importé (choisi, partagé depuis une autre application ou issu de « Scanner un document ») et les photos prises avec « Scanner un document » sont **lus sur le téléphone**, par un modèle de lecture (OCR) livré dans l'application, pour proposer un formulaire rempli. La lecture marche hors ligne et n'envoie rien : aucune requête réseau, aucun service extérieur. Le PDF, les images des pages et le texte lu restent dans la mémoire vive de l'application, sans fichier temporaire : le PDF et les images sont effacés après usage, le texte lu est libéré (le système récupère ensuite cette mémoire) ; rien n'est écrit dans les journaux. Un formulaire rempli par la lecture et gardé pendant un verrouillage garde aussi le document et le texte lu jusqu'à ce qu'il soit enregistré ou abandonné. Rien n'est enregistré avant « Enregistrer » ou « Ajouter au carnet » : le document et la fiche vont alors dans le coffre chiffré, comme une saisie à la main. Le mode démo ne lit aucun document.

## Lecture avancée des ordonnances

La lecture avancée est **facultative et désactivée par défaut**. Elle ne s'active que dans Réglages, ou depuis la carte d'une ordonnance lue, après un écran qui dit ce qui sera téléchargé, et un appui sur « Télécharger et activer ». Elle n'est proposée que sur un téléphone arm64 d'au moins 6 Go de mémoire vive.

- **Le téléchargement.** Son activation télécharge une fois un modèle de langage (Qwen3.5-2B, licence Apache 2.0, 1,3 Go) depuis huggingface.co, le site qui l'héberge. Ce site voit alors l'adresse internet du téléphone et la requête d'un fichier public, et rien du carnet : la requête ne porte ni identifiant, ni en-tête propre à l'application ou au téléphone. Aucune requête n'est faite avant l'appui sur « Télécharger et activer ». Le fichier est vérifié à l'arrivée (taille et empreinte SHA-256 fixées dans l'application) et supprimé s'il ne correspond pas. Par défaut, le téléchargement attend le Wi-Fi.
- **Les documents ne sortent pas.** Le modèle tourne dans l'application, sur le téléphone, hors ligne. Il reçoit seulement le texte lu d'une ligne d'ordonnance dont la posologie n'a pas été comprise ; il ne voit jamais les valeurs d'un bilan. Ce texte et sa réponse restent dans la mémoire vive, jamais dans un fichier ni dans les journaux. Une ligne complétée par le modèle est toujours « À vérifier ».
- **Le modèle n'est pas une donnée de santé.** Il est rangé dans le stockage privé de l'application, hors du coffre, des sauvegardes et du partage. « Supprimer le modèle », dans Réglages, l'efface et désactive la lecture avancée ; la lecture simple continue de marcher.
- **Ce qui est gardé hors du coffre** : les réglages « En Wi-Fi uniquement » et « Analyser les ordonnances », le refus de la carte de proposition (« Non merci ») et un indicateur de téléchargement en cours, pour le reprendre à l'ouverture suivante.
- La permission d'état du réseau (`ACCESS_NETWORK_STATE`) sert seulement à savoir si le téléphone est en Wi-Fi, pour attendre le Wi-Fi.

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

Les rappels sont facultatifs. Pour sonner quand le coffre est verrouillé, ils conservent **hors du coffre**, dans les préférences privées de l'application (exclues des sauvegardes Android) : l'identifiant opaque de chaque traitement concerné, ses heures de prise, ses dates de début et de fin, l'heure des alarmes, les réponses données depuis une notification jusqu'au prochain déverrouillage, l'heure de chaque prise reportée, la dernière heure à laquelle les rappels ont été programmés et, jusqu'à deux heures après l'heure prévue, les heures des prises déjà notées dans l'application, pour ne pas les rappeler. Cela vaut aussi pour un traitement **sans rappel** : son identifiant et ces heures restent alors hors du coffre jusqu'à la reprogrammation suivante des rappels (ouverture de l'application, redémarrage du téléphone ou modification d'un rappel), donc parfois plus de deux heures. Le prénom, le médicament et la dose n'y figurent qu'avec l'option « Rappel avec le nom du médicament » ; en mode discret, aucun nom n'est conservé ni affiché. Avec « Relancer une prise sans réponse » (activé au départ), ils gardent aussi, pour chaque prise rappelée et restée sans réponse, l'heure prévue et l'heure de sa seule relance, une heure après le rappel ; elle est effacée dès que la prise reçoit une réponse ou que la relance s'est affichée.

## Rappels de rendez-vous

Les rappels de rendez-vous sont facultatifs (Réglages › Rappels › Rendez-vous, et « Me le rappeler » sur chaque rendez-vous). Pour sonner quand le coffre est verrouillé, ils conservent **hors du coffre**, dans les préférences privées de l'application (exclues des sauvegardes Android) : l'identifiant opaque de chaque rendez-vous pris à venir dont le rappel est activé, sa date et son heure, le nombre de points de sa liste « À préparer » qui restent à faire et leur total, l'heure à laquelle ce rendez-vous a été vu pour la première fois avec cette date et les rappels déjà affichés. Elles sont effacées à l'ouverture suivante du carnet une fois le rendez-vous passé, supprimé ou son rappel désactivé. La spécialité ou l'objet, le soignant et le prénom (si le carnet a plusieurs profils) n'y figurent qu'avec le réglage « Afficher le soignant et l'objet », désactivé au départ ; sinon la notification dit seulement « Rendez-vous demain à 10:30 ». Sur l'écran verrouillé, elle dit seulement « Rappel de rendez-vous ».

## Chrono d'une tétée ou d'un biberon

Le suivi bébé est facultatif, et le chrono d'un biberon aussi. Pendant qu'une tétée ou un biberon est chronométré (un seul chrono à la fois), pour que les boutons de sa notification marchent coffre verrouillé, l'application garde **hors du coffre**, dans ses préférences privées (exclues des sauvegardes Android) : l'heure de début, les minutes passées à chaque sein ou la durée du biberon, le sein en cours, si le chrono est en pause, l'heure de fin quand « Terminer » a été touché, pour un biberon son contenu (lait maternel, lait infantile, eau ou autre, jamais le nom du lait) et les volumes tapés avant de lancer le chrono (bu et préparé, en millilitres ; la note n'y est jamais), l'identifiant opaque du profil (sans nom) et s'il a été lancé dans la démo. Ces données sont effacées dès que le repas est enregistré dans le coffre ou que le chrono est annulé ; celles d'un chrono lancé dans la démo le sont aussi en quittant la démo. Le chrono s'arrête de compter au bout de trois heures. La notification « Tétée en cours » ou « Biberon en cours » affiche le chrono et le sein ou l'heure de début, **sans nom**, y compris sur l'écran de verrouillage.

## Widgets et raccourcis

Les widgets d'écran d'accueil et les raccourcis de l'icône sont facultatifs : rien ne s'affiche tant que vous n'en posez pas un. Ils n'ouvrent jamais le coffre et ne montrent que ce qui est déjà gardé hors du coffre pour les rappels.

- **Prises du jour** affiche les heures des prises du jour des traitements avec rappel, et le nom du médicament seulement avec « Rappel avec le nom du médicament ». Pour savoir quelles prises sont déjà notées, l'application garde aussi hors du coffre, pour la journée, l'identifiant opaque du traitement, l'heure prévue et le statut (prise ou non prise) des prises notées dans le carnet. « Pris » sur le widget est gardé comme une réponse à une notification, jusqu'au prochain déverrouillage.
- **Humeur** garde hors du coffre, jusqu'au prochain déverrouillage, le niveau choisi (de 1 à 5) et l'heure, puis l'ajoute au journal de la personne affichée (ou de la première personne du carnet). Le widget montre ce niveau pendant une heure ; quiconque voit l'écran d'accueil du téléphone le voit aussi.
- **Carnet santé** (tout-en-un) réunit les trois : la prochaine prise avec « Pris », les visages d'humeur et l'accès rapide, avec les mêmes données et les mêmes règles que ci-dessus.
- **Accès rapide**, **Bébé** (tétée, biberon, couche) et les raccourcis n'affichent aucune donnée, pas même le prénom du bébé : ils ouvrent l'application, qui demande le déverrouillage, puis le formulaire.

L'application garde aussi hors du coffre ses réglages d'affichage (thème, unités de la glycémie et de la tension) et l'identifiant opaque du dernier profil affiché (un identifiant aléatoire, sans nom), pour rouvrir le carnet sur cette personne. Après « Vérifier le coffre », elle garde seulement la date de la vérification et le nombre de points relevés, jamais le nom d'un fichier ou d'un élément.

Ces préférences sont privées à l'application et exclues des sauvegardes Android.

## Permissions demandées

| Permission | Pourquoi |
| --- | --- |
| Biométrie (`USE_BIOMETRIC`) | Déverrouiller le coffre |
| Health Connect | Voir la partie précédente ; chaque type est demandé séparément |
| Notifications (`POST_NOTIFICATIONS`) | Afficher les rappels (demandée quand un rappel est activé) et le chrono d'une tétée ou d'un biberon en cours |
| Alarmes exactes (`SCHEDULE_EXACT_ALARM`) | Sonner à l'heure précise, facultative |
| Démarrage (`RECEIVE_BOOT_COMPLETED`) | Reprogrammer les rappels après un redémarrage |
| Internet (`INTERNET`) | Partage d'un profil : joindre le stockage que vous avez choisi. Rien n'est envoyé tant que vous ne partagez aucun profil. Lecture avancée des ordonnances, si vous l'activez : télécharger une fois son modèle depuis huggingface.co |
| État du réseau (`ACCESS_NETWORK_STATE`) | Lecture avancée seulement : savoir si le téléphone est en Wi-Fi, pour que le téléchargement du modèle attende le Wi-Fi. Sans dialogue |
| Appareil photo (`CAMERA`) | Scanner un QR code de santé, photographier une carte (carte Vitale, mutuelle…) pour la ranger dans « Cartes et papiers », ou une couche dans le suivi bébé ; demandée à l'ouverture de l'appareil photo. L'image d'un QR code n'est ni enregistrée ni envoyée ; la photo d'une carte ou d'une couche va directement dans le coffre chiffré, jamais dans la galerie, et n'est jamais analysée. Les photos de « Scanner un document » sont lues sur le téléphone (voir « Lecture des documents ») et ne vont pas dans la galerie. « Choisir une image » et « Choisir des photos » fonctionnent sans elle |

L'application ne demande **pas** l'accès à la localisation, aux contacts ni au micro. Le choix d'un dossier pour le partage passe par le sélecteur de dossiers d'Android et ne demande aucune permission.

## Partage d'un profil

Le partage d'un profil est **facultatif et désactivé par défaut** : tant que vous n'en activez pas un, l'application ne fait aucune requête réseau pour le partage. Aucun serveur du développeur : le réseau ne sert qu'à joindre le stockage que vous choisissez, et, si vous activez la lecture avancée des ordonnances, à télécharger une fois son modèle depuis huggingface.co. La synchronisation est désactivée par défaut.

- **Ce qui est envoyé** : le contenu du profil partagé (mesures, dossier médical, documents PDF, notes), sous forme de fichiers **chiffrés de bout en bout** (AES-256-GCM) avec une clé qui ne quitte jamais les téléphones. Le stockage voit des fichiers chiffrés, leurs noms techniques, leurs tailles et leurs dates, jamais le contenu ni le nom du profil. Le nom du fichier d'une pièce jointe est l'empreinte (SHA-256) du PDF en clair : quelqu'un qui a accès au stockage et possède déjà un fichier peut vérifier s'il figure parmi les pièces jointes, sans pouvoir lire les autres.
- **Où** : seulement à l'adresse que vous avez saisie ou scannée. Aucun serveur du développeur n'est impliqué.
- **La clé** passe d'un téléphone à l'autre par un QR code, montré en personne. Quiconque photographie ce QR code peut lire le profil : ne le montrez qu'à la personne concernée.
- **Quand** : la synchronisation ne tourne que pendant que le carnet est déverrouillé.
- **Trois types de stockage** :
  - **Nextcloud, clé en main** : l'application se connecte à votre Nextcloud par sa page de connexion, ouverte dans votre navigateur, puis crée un dossier et un lien de partage protégé par un mot de passe. Le mot de passe d'application de Nextcloud reste dans le coffre du téléphone qui partage, nulle part ailleurs. Le QR code porte le lien public, son mot de passe et la clé, **jamais l'identifiant ni le mot de passe d'un compte**. Supprimer le lien dans Nextcloud révoque l'accès des autres téléphones. Le mot de passe d'application donne accès à **tout votre compte** Nextcloud, pas seulement au dossier du partage, et **reste valide** après la fin du partage (quitter le partage, supprimer le profil, restaurer une sauvegarde) : pour le révoquer, ouvrez dans Nextcloud les paramètres personnels, rubrique Sécurité, et supprimez l'appareil « Carnet Sante (Android) » de la liste des appareils et sessions.
  - **WebDAV** : votre serveur ou votre NAS. Le QR code ne porte que la clé ; chaque personne garde son propre accès, qu'elle saisit elle-même.
  - **Dossier du téléphone** : **Carnet Santé n'utilise aucun réseau dans ce mode**. Les fichiers chiffrés sont déposés dans un dossier ; c'est l'application de synchronisation que vous avez choisie (Syncthing, FolderSync, une application de stockage en ligne…) qui les transporte. Cette application, et son nuage ou ses relais s'il y en a, ne voit que des noms techniques, des tailles et des dates. Le QR code ne porte que la clé.
- **Quitter un partage** supprime seulement le lien de synchronisation sur ce téléphone : le profil et ses données restent sur le téléphone, et rien n'est effacé du stockage. Le partage ne figure ni dans les sauvegardes `.csbk` ni dans les exports. Après une restauration, ou après avoir quitté un partage, le profil est encore sur le téléphone et l'application refuse de le rejoindre tel quel : supprimez d'abord la copie du profil sur ce téléphone, puis rejoignez le partage avec une nouvelle invitation. Les modifications faites seulement sur cette copie sont alors perdues.
- **Démo** : le mode démo ne partage jamais rien.

## Exports et sauvegardes

- Les exports PDF, FHIR/JSON, CSV et ZIP sont une **sortie volontaire** du coffre : ils sont lisibles par quiconque les reçoit. Ils sont préparés dans un cache privé puis enregistrés là où vous le choisissez. Ce cache, comme les fichiers préparés pour l'envoi d'un papier, d'un document, d'un QR code ou d'une fiche, est vidé dix minutes après leur préparation (au plus tard au verrouillage ou au démarrage suivant). Une fois enregistrés hors de l'application, ils restent sous votre contrôle.
- Les cartes et papiers d'un profil (carte Vitale, carte mutuelle, attestation…) restent dans le coffre chiffré et la sauvegarde chiffrée, jamais dans les exports FHIR, CSV ou ZIP. « Envoyer » les copie en PDF lisible, à leur nom, vers l'application que vous choisissez dans le partage Android : le destinataire les reçoit en clair.
- Le numéro de sécurité sociale, facultatif, reste dans le coffre chiffré et s'affiche masqué. Il n'est écrit que dans le PDF « Résumé de santé », où vous pouvez le décocher, et dans la sauvegarde chiffrée ; jamais dans les exports FHIR, CSV, ZIP ou QR code.
- Le partage d'une fiche de soignant ou d'établissement (carte de visite vCard) et « Ajouter aux contacts du téléphone » ne transmettent que ses coordonnées (nom, spécialité, établissement, téléphone, e-mail, adresse, lien), jamais ses notes ni les éléments du carnet. Le contact n'est créé qu'une fois validé dans l'application Contacts, qui le garde alors hors du coffre. L'application n'obtient aucun accès à vos contacts.
- La sauvegarde complète `.csbk` est chiffrée par une phrase secrète que vous choisissez (Argon2id et AES-256-GCM). **Personne ne peut la récupérer à votre place** : sans elle, la sauvegarde est illisible. Elle contient aussi les réglages de l'application (thème, verrouillage automatique, captures d'écran, unités, relance des prises et rappels de rendez-vous), qui sont repris à sa restauration ; elle ne contient pas les partages.
- L'import d'un fichier (FHIR, PDF, sauvegarde) ou d'un QR code scanné ne se fait que sur votre action, après un aperçu. La signature d'un QR code SMART Health Card n'est pas vérifiée, car l'application ne contacte aucun annuaire d'émetteurs : l'aperçu le rappelle.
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
