# Carnet Santé

**Le carnet de santé de toute la famille, chiffré, sur votre téléphone.** Mesures, traitements, rendez-vous, analyses, humeur et sommeil, pour vous, vos enfants et vos animaux. Sans compte, sans serveur du développeur, sans publicité.

Application Android 12+ libre (GPL-3.0-or-later), en français, écrite en Kotlin et Jetpack Compose.

<p align="center">
  <img src="docs/captures/01-accueil.png" width="240" alt="Accueil : ce qui demande une action et les prises du jour">
  <img src="docs/captures/03-suivi.png" width="240" alt="Suivi : humeur, sommeil, prises et mesures dans le temps">
  <img src="docs/captures/04-carnet.png" width="240" alt="Carnet : l'essentiel à montrer à un soignant et les rubriques">
</p>

<p align="center"><sub>Captures prises en mode démo : Camille, Léo et Filou sont fictifs.</sub></p>

> Carnet Santé aide à garder une trace. Il ne pose pas de diagnostic et ne remplace pas l'avis d'un professionnel de santé.

## Sommaire

- [Ce que fait l'application](#ce-que-fait-lapplication)
- [Vos données restent chez vous](#vos-données-restent-chez-vous)
- [Installer](#installer)
- [Compiler et tester](#compiler-et-tester)
- [Interopérabilité et limites](#interopérabilité-et-limites)
- [Design](#design)
- [Contribuer](#contribuer) · [Licence](#licence)

## Ce que fait l'application

L'application tient en trois onglets. Le nom en haut de l'écran ouvre le menu du profil (changer de profil, voir le profil, réglages) ; la loupe cherche dans tout le carnet ; l'icône de partage mène à la page **Exporter**.

### Accueil : ce qui compte aujourd'hui

- **À surveiller** : stock de médicament bientôt épuisé, résultats hors normes récents, rappels de vaccins, notifications coupées, sauvegarde à faire.
- **Aujourd'hui** : les prises du jour à confirmer en un toucher, l'humeur du jour, la nuit dernière.
- **À venir** : les rendez-vous pris et ceux à prendre, avec ce qu'il faut préparer.
- Des boutons d'ajout rapide (prise, mesure, document…) et les dernières mesures en un coup d'œil.

### Suivi : ce qui évolue dans le temps

- **Humeur** : un smiley, des curseurs (stress, anxiété, fatigue, énergie, ennui, irritabilité) et une note.
- **Sommeil** : les nuits de Health Connect, avec une note et un commentaire par nuit.
- **Prises** : « 11 sur 13 prévues », les prises hors programme à part.
- **Mesures** : poids, taille, tension, fréquence cardiaque, glycémie, SpO₂, température, pas et activité, chacune avec sa courbe, ses statistiques et son historique. Les unités suivent celles du pays du téléphone et se changent dans les réglages.

<p align="center">
  <img src="docs/captures/05-humeur.png" width="240" alt="Saisie de l'humeur">
  <img src="docs/captures/06-sommeil.png" width="240" alt="Liste des nuits">
  <img src="docs/captures/02-accueil-bas.png" width="240" alt="Prises du jour sur l'Accueil">
</p>

### Carnet : le dossier médical

- **L'essentiel** à montrer à un soignant : allergies, traitements en cours, antécédents.
- **Rubriques** : consultations, vaccins, allergies, antécédents (dont familiaux), traitements, ordonnances, analyses biologiques, examens, documents PDF chiffrés avec lecteur intégré.
- **Médicaments** : une page par médicament réunit ses traitements, ses prises, son stock et ses ordonnances. Les rappels de prise sont discrets par défaut (sans nom de médicament).
- **Répertoire** des soignants et établissements : appel, itinéraire, lien de prise de rendez-vous, carte de visite (vCard).
- **Dossiers de suivi** pour regrouper ce qui concerne un même problème de santé, et des liens entre les éléments (une ordonnance et ses médicaments, une consultation et son compte rendu).
- **Cartes et papiers** de chaque profil (carte Vitale, carte mutuelle, attestation, pièce d'identité ; passeport et assurance pour un animal) : photographiés dans l'application, ou choisis en photo ou en PDF, puis envoyés en deux touchers depuis le nom du profil, par exemple à la pharmacie. Une carte photographiée devient un PDF à sa taille réelle, recto et verso.
- **Scanner un document** (feuille « Ajouter ») : une photo ou un PDF d'un bilan ou d'une ordonnance imprimés est lu sur le téléphone, puis le formulaire habituel s'ouvre rempli. Chaque champ lu porte la marque « Lu » ou « À vérifier » et montre l'extrait du document dont il vient ; rien n'est enregistré avant « Enregistrer ». Un document qui ne se lit pas (manuscrit, de travers, plus de 10 pages) est gardé et se classe à la main.
- **Historique** daté de tout le carnet, avec un sélecteur de date pour remonter vite dans le temps.
- **Suivi de grossesse** : une seule date suffit (dernières règles, début de grossesse ou terme prévu) ; l'application calcule le terme et les semaines d'aménorrhée et propose le calendrier des étapes du suivi en France (source : service-public.gouv.fr), à relier aux rendez-vous. Ce sont des repères, sans conseil médical.

<p align="center">
  <img src="docs/captures/07-medicament.png" width="240" alt="Page d'un médicament">
  <img src="docs/captures/08-soignant.png" width="240" alt="Fiche d'un soignant">
  <img src="docs/captures/12-grossesse.png" width="240" alt="Suivi de grossesse">
</p>

### Toute la famille, animaux compris

Un profil par personne : adulte, enfant ou animal. Un animal a ses vétérinaires et ses médicaments, et une icône emoji au choix. On passe d'un profil à l'autre depuis le nom en haut de l'écran.

<p align="center">
  <img src="docs/captures/10-menu-profil.png" width="240" alt="Menu du profil : Camille, Léo et Filou">
  <img src="docs/captures/11-filou-carnet.png" width="240" alt="Carnet de Filou, le chat">
  <img src="docs/captures/13-accueil-sombre.png" width="240" alt="Accueil en thème sombre">
</p>

### Exporter et partager avec un soignant

Une seule page **Exporter**, rangée par destinataire :

- **Pour un soignant** : un **résumé de santé** d'une page A4 (allergies, traitements, antécédents personnels et familiaux, vaccins, numéro de sécurité sociale si vous le souhaitez), le carnet détaillé par rubrique et par période, l'humeur, le sommeil et les prises. Tous les PDF partagent la même mise en page. Le **résumé en QR code** (SMART Health Card, hors ligne) s'affiche à l'écran pour être scanné, sans fichier.
- **Pour un autre logiciel** : FHIR R4 (JSON), CSV, ZIP avec les pièces jointes.
- **Sauvegarde** complète chiffrée par phrase secrète, restaurable sur un autre téléphone. L'Accueil rappelle de la faire.


### Et aussi

- **Health Connect** (facultatif) : lecture et écriture par type de mesure, pour un seul profil associé ; les doublons entre applications ne sont affichés qu'une fois.
- **Widgets d'écran d'accueil** : accès rapide (mesure, prise, document, recherche), humeur du jour, prises du jour, un widget tout-en-un compact qui réunit les trois, et un widget Bébé (tétée, biberon, couche). Ils n'ouvrent jamais le coffre.
- **Mode démo** : dès le premier lancement, « Essayer avec des données fictives » ouvre un carnet d'exemple (Camille, Léo et le chat Filou) dans un coffre séparé, sans jamais toucher au vrai.
- **Import FHIR R4** avec aperçu et choix du profil de destination, depuis un fichier ou en **scannant un QR code** SMART Health Card (caméra ou image). Les liens SMART Health Link demandent Internet et sont refusés.
- **Partage d'un profil** (facultatif) : garder un profil à jour entre plusieurs téléphones, chiffré de bout en bout, via un stockage que vous choisissez (voir ci-dessous).
- Thème clair ou sombre, grandes polices et affichage agrandi pris en charge.

## Vos données restent chez vous

- **Coffre chiffré** : base SQLCipher et documents AES-256-GCM dans le stockage privé ; la clé est protégée par le Keystore Android et ne s'ouvre qu'après la biométrie forte ou le code du téléphone.
- **Verrouillage automatique** après un délai réglable (immédiat, 1, 5 ou 15 minutes).
- **Aucun traceur, aucun compte.** Aucun serveur du développeur : le réseau ne sert qu'à joindre le stockage que vous choisissez, et, si vous activez la lecture avancée des ordonnances, à télécharger une fois son modèle depuis huggingface.co. La synchronisation est désactivée par défaut. Captures d'écran bloquées par défaut, sauvegardes automatiques d'Android désactivées.
- **Lecture des documents sur le téléphone** : elle marche hors ligne et n'envoie rien. Le PDF, les images des pages et le texte lu restent en mémoire, sans fichier temporaire, et sont effacés après usage ; rien n'est écrit dans les journaux.
- **Sauvegarde `.csbk`** chiffrée par Argon2id et AES-256-GCM. Sans la phrase secrète, personne ne peut la récupérer, pas même nous.
- Les exports lisibles (PDF, CSV, FHIR, QR code) sont une sortie volontaire du coffre, enregistrée là où vous le choisissez.

### Partage d'un profil

Facultatif, désactivé par défaut : tant que vous ne partagez aucun profil, l'application n'envoie aucune requête. Un profil partagé reste à jour entre les téléphones de ceux qui le rejoignent. Les données sont chiffrées de bout en bout (AES-256-GCM) avant de quitter le téléphone : le stockage ne voit que des fichiers chiffrés. La clé passe de téléphone à téléphone par un QR code montré en personne. La synchronisation ne tourne que pendant que le carnet est déverrouillé. Trois types de stockage :

- **Nextcloud, clé en main** : l'application se connecte avec la page de connexion de Nextcloud (29 ou plus), crée un dossier et un lien de partage protégé par mot de passe. Le QR code porte ce lien, son mot de passe et la clé, jamais votre compte. Supprimer le lien dans Nextcloud coupe l'accès.
- **WebDAV** : votre propre serveur ou NAS. Le QR code ne porte que la clé ; chaque personne saisit son propre accès. Le serveur doit accepter l'en-tête `If-None-Match: *` sur `PUT` (Nextcloud et Apache `mod_dav` le font).
- **Dossier du téléphone** : un dossier que l'application de votre choix garde synchronisé entre les téléphones. Syncthing est recommandé (de téléphone à téléphone, sans compte) ; FolderSync convient aussi. Avec une application de stockage en ligne, gardez ce dossier disponible hors connexion. Le QR code ne porte que la clé, et Carnet Santé n'utilise aucun réseau dans ce mode.

Ce qui est gardé hors du coffre pour que les rappels et les widgets fonctionnent coffre verrouillé, et chaque permission demandée, sont détaillés dans [PRIVACY.md](PRIVACY.md). La même politique est résumée dans l'application, écran **Confidentialité**.

## Installer

Les APK signés sont publiés dans les [GitHub Releases](https://github.com/btlspace/carnet-sante/releases) : télécharger `carnet-sante-release.apk`. Les mises à jour exigent la même clé de signature ; voir [docs/RELEASES.md](docs/RELEASES.md).

Un APK de test (`fr.carnetsante.debug`, « Carnet Santé (debug) ») s'installe à côté de la version normale. Il est signé par une clé publique et ne doit pas recevoir de données réelles.

Avant d'y mettre de vraies données, voir [la matrice de validation sur appareil](docs/DEVICE-VALIDATION.md) et [le relevé des vérifications](docs/VERIFICATION.md).

## Compiler et tester

Prérequis : JDK 17, Android SDK avec plateforme 37.1 et Build Tools 35.0.0 (Android Studio peut installer les composants manquants). `minSdk=31`, `targetSdk=36`, `compileSdk=37.1`.

```sh
git clone https://github.com/btlspace/carnet-sante.git
cd carnet-sante
# Définir ANDROID_HOME ou sdk.dir dans local.properties
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Les tests du module `core` valident les exports générés contre les définitions de base FHIR R4 avec HAPI (dépendances de test, non embarquées). Les tests sur appareil vérifient le stockage SQLCipher et un parcours de saisie :

```sh
./gradlew :app:connectedDebugAndroidTest
```

GitHub Actions compile, teste et analyse chaque pull request vers `main` et chaque commit sur `main`, sur les machines GitHub (`ubuntu-latest`). Une pull request ne produit aucun APK : les APK des Releases viennent uniquement de `main`. Le job `device` lance les tests instrumentés sur émulateur dès qu'une PR sort du brouillon. Dependabot propose chaque mois les mises à jour mineures et correctives, groupées par écosystème. Détails de la publication et des secrets de signature : [docs/RELEASES.md](docs/RELEASES.md).

Pour produire un APK release avec votre propre clé :

```sh
export CARNET_KEYSTORE=/chemin/prive/carnet-sante.jks
export CARNET_STORE_PASSWORD='votre-secret'
export CARNET_KEY_ALIAS=carnet-sante
export CARNET_KEY_PASSWORD="$CARNET_STORE_PASSWORD"
./gradlew :app:assembleRelease
```

Aucun keystore de distribution ni mot de passe n'est versionné.

### Organisation du code

- `core/` : modèle, invariants de profils, FHIR, chiffrement, archives, données du mode démo. Pur Kotlin/JVM.
- `app/` : stockage Android, Health Connect, rappels, widgets, cycle de vie et interface Compose.
- `docs/superpowers/specs/` : la conception de chaque fonction et ses raisons ([conception d'origine](docs/superpowers/specs/2026-11-17-carnet-sante-design.md)).

## Interopérabilité et limites

- FHIR **R4 4.0.1**, ressources JSON et Bundles ; pas de serveur FHIR ni de connexion à Mon espace santé. Les types interprétés sont décrits dans [docs/FHIR.md](docs/FHIR.md) ; les autres ressources sont conservées telles quelles.
- La biologie structurée est numérique ; un résultat qualitatif se garde dans son PDF et ses notes.
- Limites de taille : PDF 25 Mio, JSON FHIR 64 Mio et 20 000 ressources, sauvegarde 128 Mio comprimés.
- Health Connect est facultatif : sur Android 12–13, installer son application ; sur Android 14+, il est intégré au système.
- Les liens externes ne sont jamais téléchargés automatiquement.
- La lecture des documents (OCR PP-OCRv6 small, par ONNX Runtime) ne lit que l'imprimé, 10 pages au plus, sur un téléphone arm64 (et l'émulateur x86_64 des APK de test). Aucun modèle de langage n'est inclus et aucun service d'IA n'est appelé.
- Aucun diagnostic, calcul de posologie ou certification de profils FHIR nationaux n'est revendiqué.

## Design

L'interface suit une maquette de design, source de vérité décrite dans [AGENTS.md](AGENTS.md#design--la-maquette-est-la-source-de-vérité) : toute modification de l'interface commence par la maquette, puis le code suit. Une copie lisible est dans [docs/design](docs/design/README.md) : une image par page (accueil, carnet, médicaments, rendez-vous, sommeil, grossesse, suivi bébé, export, partage d'un profil, système de design) et les sources des écrans.

<p align="center"><a href="docs/design/pages/accueil.png"><img src="docs/design/pages/accueil.png" width="820" alt="Page Accueil et navigation de la maquette"></a></p>

## Contribuer

Les issues passent par des modèles (bug, idée, tâche technique). Avant une PR, lire [CONTRIBUTING.md](CONTRIBUTING.md) et le [code de conduite](CODE_OF_CONDUCT.md). Une faille de sécurité se signale en privé : [SECURITY.md](SECURITY.md). Les agents suivent en plus [AGENTS.md](AGENTS.md). Les tests et captures n'utilisent que des données fictives.

## Licence

Carnet Santé est un logiciel libre sous licence **GNU GPL version 3 ou ultérieure** (`GPL-3.0-or-later`), voir [LICENSE](LICENSE). La police Figtree est sous licence SIL Open Font License ([docs/licenses/Figtree-OFL.txt](docs/licenses/Figtree-OFL.txt)). La lecture des documents utilise ONNX Runtime de Microsoft (licence MIT, [docs/licenses/ONNX-Runtime-MIT.txt](docs/licenses/ONNX-Runtime-MIT.txt)) et les modèles PP-OCRv6 small de PaddlePaddle (détection et reconnaissance, licence Apache 2.0, [docs/licenses/PP-OCRv6-Apache-2.0.txt](docs/licenses/PP-OCRv6-Apache-2.0.txt)). Ces modèles sont dans `app/src/main/assets/ocr/`, avec leur avis de licence (`NOTICE.txt`) ; `scripts/ocr-models/fetch.sh` les télécharge et vérifie leurs empreintes.
