# Carnet Santé

Carnet de santé familial pour **Android 12+**, en français, écrit en Kotlin et Jetpack Compose. Fonctionnement local, sans compte ni serveur.

## Fonctions

- Coffre commun protégé par biométrie forte ou code système ; profils parent/enfant séparés.
- Saisie de mesures, biologie numérique, traitements, prescriptions déclarées, allergies, vaccins, antécédents, consultations et examens.
- Suivi de grossesse : une grossesse en cours se note avec une seule date (dernières règles, début de grossesse ou terme prévu) ; l'application calcule le terme et l'avancement en semaines d'aménorrhée, et propose le calendrier des étapes du suivi en France (source : service-public.gouv.fr), à relier aux rendez-vous et aux éléments du carnet. Ce sont des repères, sans conseil médical, sans rappel ni alerte de retard.
- PDF chiffrés, lecteur intégré, classement et dossiers de suivi avec liens multiples.
- Trois onglets, l'application s'ouvre sur le premier : **Accueil** (ce qui demande une action : stocks bas, résultats hors normes récents, rappels de vaccins, notifications coupées, sauvegarde ; les prises du jour, l'humeur et la nuit dernière ; quatre boutons d'ajout ; les dernières mesures en un coup d'œil), **Suivi** (ce qui évolue dans le temps : humeur, sommeil et prises au quotidien, puis une fiche par type de mesure avec dernière valeur, courbe, statistiques et historique ; activité à part), **Carnet** (dossier médical par rubrique : consultations, vaccins, allergies, antécédents, traitements, ordonnances, analyses, examens, documents ; une carte « Dossiers de suivi » y ouvre les dossiers de suivi). Sur l'accueil de Suivi ou de Carnet, le bouton retour revient à Accueil. Le nom en haut de l'écran ouvre le menu du profil : le profil affiché (**Voir le profil** : identité, poids, taille, IMC, Health Connect, suppression), les autres profils à toucher pour changer, « Ajouter un profil », puis **Réglages** (sauvegarde, sécurité, rappels, Health Connect, thème, à propos). Sans profil, l'écran d'accueil propose « Créer un profil » et « Réglages et sauvegardes » (restauration d'une sauvegarde, import).
- Suivi : humeur (smiley et curseurs), notes de sommeil reliées aux nuits Health Connect, export PDF ou CSV par jour, semaine ou mois.
- Prises de médicaments ponctuelles ou en réponse à un rappel quotidien discret ; export par période.
- Les mesures lues en double dans Health Connect (même mesure écrite par deux applications, séances qui se chevauchent) ne sont affichées qu'une fois ; le coffre conserve tous les enregistrements.
- QR code SMART Health Card, hors ligne : « Résumé en QR code » (allergies, traitements en cours, antécédents, antécédents familiaux, vaccins) à faire scanner, et « Scanner un QR code » dans « Ajouter au carnet » (caméra ou image), avec le même aperçu que l'import FHIR. Les liens SMART Health Link demandent Internet et sont refusés.
- Import FHIR R4 JSON avec aperçu et affectation des patients ; export PDF, FHIR/JSON, CSV et ZIP avec pièces jointes. La boîte d'export plein écran (Format, Données, Période) permet de choisir les rubriques et la période. La synthèse PDF commence par une page structurée (allergies, traitements en cours, antécédents, derniers résultats hors normes en gras, vaccinations) avant le détail ; exportée depuis un dossier de suivi, elle ne contient que les fiches de ce dossier. L'export de Suivi (humeur, sommeil et prises) inclut « humeur-prises » (moyennes d'humeur et observance des prises).
- Import FHIR R4 JSON avec aperçu et affectation des patients. Une seule page « Exporter », rangée par destinataire : pour un soignant (résumé de santé d'une page, carnet détaillé, humeur, sommeil et prises), pour un autre logiciel (FHIR/JSON, CSV, ZIP avec pièces jointes) et la sauvegarde chiffrée. Le résumé de santé tient sur une page A4 : allergies, traitements en cours, antécédents médicaux, antécédents familiaux et vaccins, avec le numéro de sécurité sociale si vous l'avez renseigné et laissé coché. Le carnet détaillé donne les rubriques et la période choisies, après les résultats hors normes du dernier bilan ; exporté depuis un dossier de suivi, il ne contient que les fiches de ce dossier. Tous les PDF partagent la même mise en page (en-tête d'identité, tableaux, pied de page numéroté).
- Antécédents familiaux (maladie, membre de la famille, âge au diagnostic) et numéro de sécurité sociale facultatif sur le profil, vérifié par sa clé et masqué à l'écran.
- Sauvegarde complète `.csbk` chiffrée par phrase secrète, écrite et lue en flux (format `CSBK0002`, les sauvegardes `CSBK0001` restent restaurables) ; restauration sur un autre appareil. Une ligne d'Accueil propose la sauvegarde dès le premier profil, insiste après 30 jours avec au moins une modification depuis la dernière sauvegarde, ou après 20 modifications (« Plus tard » la masque 7 jours) ; la date de la dernière sauvegarde figure dans les réglages.
- Health Connect : poids, taille, tension, fréquence cardiaque, glycémie, SpO₂, température, pas, sommeil et activité. Lecture/écriture par type, après déverrouillage et pour un seul profil associé. Pas et fréquence cardiaque sont conservés en un résumé par jour ; les pas publiés par l'application elle-même sont soustraits.

L'OCR et le LLM locaux sont réservés à une prochaine étape. Aucun modèle ni appel à un service d'IA n'est inclus.

## Compiler et tester

Prérequis : JDK 17, Android SDK avec plateforme 37.1 et Build Tools 35.0.0. Android Studio peut installer les composants manquants. `minSdk=31`, `targetSdk=36` (minimum exigé par Google Play depuis le 31 août 2026), `compileSdk=37.1`.

```sh
git clone https://github.com/btlspace/carnet-sante.git
cd carnet-sante
# Définir ANDROID_HOME ou sdk.dir dans local.properties
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Les tests du module `core` incluent une validation des exports générés contre les définitions de base FHIR R4 avec HAPI. Les dépendances de validation ne sont pas embarquées dans l'application.

Les tests sur appareil vérifient le stockage SQLCipher et un parcours Compose de saisie :

```sh
./gradlew :app:connectedDebugAndroidTest
```

Le workflow GitHub Actions compile, teste et analyse le code à **chaque commit sur `main`**, y compris les commits de merge. Il publie ensuite l'APK release signé (préversion `v0.1.0-main.<numéro>`) et l'APK de test (paquet `fr.carnetsante.debug`, préversion tournante `debug-latest`) dans les GitHub Releases, d'où le dépôt F-Droid privé les reprend. Les jobs tournent sur un runner auto-hébergé (PC poste-ci, WSL2) : voir [docs/CI-RUNNER.md](docs/CI-RUNNER.md) pour l'installer, ou pour revenir aux machines GitHub.

Téléchargement : F-Droid (canaux stable et debug), ou **GitHub → Releases**. Les pull requests vers `main` exécutent les mêmes vérifications et publient aussi un APK de test en artefact `carnet-sante-debug-pr-<numéro>` (3 jours, si le quota de stockage GitHub le permet), pour essayer une modification avant de la fusionner.

Un second job publie un **APK release signé** dans [GitHub Releases](https://github.com/btlspace/carnet-sante/releases), sous forme de préversion à chaque commit sur `main`, une fois les secrets de signature configurés. Télécharger `carnet-sante-release.apk` directement dans les fichiers de la release. Voir [la configuration initiale](docs/RELEASES.md). Les Releases du dépôt privé nécessitent aussi une connexion GitHub autorisée.

Le job `device` exécute les tests instrumentés (`connectedDebugAndroidTest`, émulateur Android 36) à chaque pull request prête vers `main` (pas sur les brouillons, mais dès qu'une PR sort du brouillon) ; il reste lançable à la main depuis Actions avec l'option « Run instrumented Android tests ». Dependabot propose chaque mois, en un groupe par écosystème (Gradle et GitHub Actions), les mises à jour mineures et correctives. L'APK debug est un paquet distinct (`fr.carnetsante.debug`, « Carnet Santé (debug) ») signé par la clé debug publique versionnée `app/debug.keystore` : il s'installe à côté de la release, est destiné aux essais et ne doit pas recevoir de données réelles. À chaque push sur `main`, il est aussi republié dans la préversion `debug-latest`, consommée par le canal debug du dépôt F-Droid privé. Voir [docs/RELEASES.md](docs/RELEASES.md#apk-debug-et-dépôt-f-droid).

## Signature de distribution

L'APK debug est réservé aux essais. Pour produire un APK release avec votre clé pérenne :

```sh
export CARNET_KEYSTORE=/chemin/prive/carnet-sante.jks
export CARNET_STORE_PASSWORD='votre-secret'
export CARNET_KEY_ALIAS=carnet-sante
export CARNET_KEY_PASSWORD="$CARNET_STORE_PASSWORD"
./gradlew :app:assembleRelease
```

Conserver la clé de signature et son secret hors du dépôt. La même clé et un `versionCode` supérieur sont nécessaires pour les mises à jour. Aucun keystore de distribution ni mot de passe n'est versionné.

## Protection des données

Base Room/SQLCipher et documents AES-256-GCM dans le stockage privé. Clé maître enveloppée par Android Keystore après authentification système. Verrouillage automatique après un délai réglable hors de l'application (immédiat, 1, 5 ou 15 minutes ; 5 minutes par défaut), sans reverrouillage pendant le choix d'un fichier, l'enregistrement d'un export ou les écrans Health Connect. Captures d'écran bloquées par défaut (autorisables dans Réglages → Sécurité) et sauvegardes Android automatiques désactivées. Aucun accès réseau applicatif, traceur, journalisation technique des données de santé ou compte utilisateur.

Rappels de médicaments : pour sonner coffre verrouillé, ils gardent hors du coffre, dans les préférences privées de l'application (exclues des sauvegardes Android), l'identifiant opaque de chaque traitement rappelé, ses heures de prise, ses dates de début et de fin, l'heure des alarmes posées, les réponses données depuis une notification (identifiant, heure prévue, prise ou non, heure de la réponse) jusqu'au prochain déverrouillage, l'heure prévue d'une prise reportée avec « Plus tard » et, pendant deux heures au plus après l'heure prévue, les heures des prises déjà notées dans l'application, pour ne pas les rappeler ; cela vaut aussi pour un traitement sans rappel, dont l'identifiant et ces heures restent alors hors du coffre, pour un rappel activé ensuite, jusqu'à ce que les rappels soient reprogrammés plus de deux heures après la prise (lancement de l'appli, redémarrage du téléphone ou modification d'un rappel). Ils gardent aussi la dernière heure à laquelle les rappels ont été programmés, pour qu'un recul de l'horloge ne fasse pas revenir une prise. En mode « Rappel avec le nom du médicament » seulement, le libellé « Prénom · médicament · dose » y est aussi conservé pour être affiché ; en mode discret, aucun nom. Permissions demandées pour les rappels : notifications (`POST_NOTIFICATIONS`, demandée quand un rappel est activé), alarmes exactes (`SCHEDULE_EXACT_ALARM`, facultative) et redémarrage (`RECEIVE_BOOT_COMPLETED`, pour reprogrammer les rappels).

Les exports lisibles sont une sortie volontaire du coffre. Ils sont préparés dans un cache privé, puis enregistrés avec le sélecteur Android ; nettoyage après transfert, expiration et redémarrage. Les copies déjà enregistrées hors du coffre restent sous le contrôle de l'utilisateur.

Les sauvegardes utilisent Argon2id (64 Mio, trois passes) et AES-256-GCM. La restauration valide les références et empreintes des PDF, prépare une nouvelle génération du coffre puis remplace atomiquement le pointeur actif. Sans phrase secrète ni ancien appareil accessible, aucune récupération par serveur n'est possible.

## Interopérabilité et limites explicites

- FHIR **R4 4.0.1**, ressources JSON et Bundles ; pas de serveur FHIR ni de connexion à Mon espace santé.
- Les types interprétés sont documentés dans [FHIR.md](docs/FHIR.md). Les autres ressources sont conservées sans interprétation. Les patients contenus doivent être fournis comme ressources séparées.
- Les liens externes ne sont jamais téléchargés automatiquement. Le carnet détaillé en PDF nomme les PDF joints ; les originaux sont dans le ZIP ou les ressources Binary de l'export JSON.
- La saisie biologique structurée est numérique ; un résultat qualitatif peut être conservé dans son PDF et ses notes.
- PDF : 25 Mio maximum ; JSON FHIR : 64 Mio et 20 000 ressources ; sauvegarde : 128 Mio comprimés / 256 Mio décomprimés. Ces limites préviennent des traitements démesurés sur téléphone.
- Health Connect est facultatif. Sur Android 12–13, installer son application ; sur Android 14+, utiliser le module système. Les droits historiques et types disponibles dépendent du système.
- Une mesure publiée garde son type ; une correction de type exige une nouvelle saisie et, si souhaité, la suppression explicite de l'ancienne publication. Les imports ne sont jamais republiés automatiquement.
- Aucun diagnostic, calcul de posologie ou certification de profils FHIR nationaux n'est revendiqué.

Voir [la matrice de validation sur appareil](docs/DEVICE-VALIDATION.md) et [le relevé des vérifications](docs/VERIFICATION.md) avant d'utiliser de vraies données.

## Organisation

`core/` : modèle, invariants de profils, FHIR, chiffrement et archives. `app/` : stockage Android, Health Connect, cycle de vie et interface Compose. [Conception approuvée](docs/superpowers/specs/2026-11-17-carnet-sante-design.md). Le design de l'interface suit la [maquette Carnet santé](https://claude.ai/artifact/TXag93ZaG17q4B87c4oLPt) (privée), source de vérité décrite dans [AGENTS.md](AGENTS.md).

## Confidentialité

Ce que l'application fait des données, permission par permission : [PRIVACY.md](PRIVACY.md). La même politique est résumée dans l'application, écran **Confidentialité**.

Carnet Santé aide à garder une trace ; il ne pose pas de diagnostic et ne remplace pas l'avis d'un professionnel de santé.

## Contribuer

Les issues passent par des modèles (bug, idée, tâche technique). Avant une PR, lire [CONTRIBUTING.md](CONTRIBUTING.md) et le [code de conduite](CODE_OF_CONDUCT.md). Une faille de sécurité se signale en privé : [SECURITY.md](SECURITY.md). Les agents suivent en plus [AGENTS.md](AGENTS.md).

## Licence

Carnet Santé est un logiciel libre sous licence **GNU GPL version 3 ou ultérieure** (`GPL-3.0-or-later`), voir [LICENSE](LICENSE). La police Figtree est sous licence SIL Open Font License ([docs/licenses/Figtree-OFL.txt](docs/licenses/Figtree-OFL.txt)).
