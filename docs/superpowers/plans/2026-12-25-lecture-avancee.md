# Lecture de documents, plan 3 : lecture avancée des ordonnances (IA en option)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dans Réglages, « Lecture avancée des ordonnances », désactivée par défaut : après un accord explicite, l'app télécharge un modèle de langage, puis s'en sert, sur le téléphone, pour compléter les posologies que les règles ont laissées vides. Chaque ligne ainsi complétée est « À vérifier ».

**Architecture:** Le choix des lignes, la consigne donnée au modèle, la vérification de sa réponse et la fusion dans la proposition sont du Kotlin pur dans `core`, derrière une interface `PosologyModel` : un banc les mesure sur ordinateur avec le vrai modèle avant tout écran. L'app fournit le moteur (llama.cpp par la bibliothèque Llamatik), le téléchargement (OkHttp, reprise, empreinte), les réglages et les écrans. Rien ne change pour qui n'active pas l'option.

**Tech Stack:** Kotlin, Compose, OkHttp 5.5.1 et MockWebServer (déjà présents). Nouveau : `com.llamatik:core:2.7.0` (MIT, llama.cpp) dans `app` ; la permission `ACCESS_NETWORK_STATE` (sans dialogue, pour savoir si le téléphone est en Wi-Fi). Modèle : Qwen3.5-2B, quantification Q4_K_M, Apache 2.0.

**Spec:** `docs/superpowers/specs/2026-12-23-lecture-documents-design.md` (étapes 3 et 4, « L'IA en option », « Le téléchargement du modèle », « Confidentialité et garde-fous »). Maquette : page « Carnet », rangée « Lecture avancée », planches `LectureAvancee`, `LectureAvanceeTelechargement`, `LectureAvanceeActive`, la ligne « Lecture avancée des ordonnances » des planches Réglages et la carte violette de `SaisieOrdonnanceLue`.

## Ce qui a été mesuré avant d'écrire ce plan (25 décembre 2026)

Douze posologies fictives difficiles (paliers, « si douleurs », abréviations, fourchettes), passées par les règles (`PosologyReading.parse`) puis par deux modèles sur ordinateur (llama.cpp, 4 cœurs, sortie contrainte par un schéma JSON). Scripts et lignes : `ocr-ia-locale/essai-modeles/` dans les fichiers du projet, à reprendre dans la tâche 2.

| | Posologies justes | Remarques |
| --- | --- | --- |
| Règles seules | 4 sur 12 | les 8 autres sont laissées vides, aucune n'est fausse |
| Qwen3.5-0.8B (533 Mo) | environ 5 sur 12 | invente (« 3 fois par jour », « à jeun ») : écarté |
| Qwen3.5-2B (1,28 Go) | 5 des 8 lignes laissées vides par les règles | faux sur les deux lignes à paliers (« puis ») ; une consigne inventée ; 10 secondes par ligne |

Règles puis modèle, garde-fous compris : environ 9 sur 12, soit 42 points de plus que les règles seules sur ces lignes. L'échantillon est petit et jugé à la main, et une seconde formulation de la consigne a donné moins bien (le dosage « 75 µg » pris pour la dose) : la consigne est donc fixée par ce plan, et la tâche 2 refait la mesure sur un jeu plus large avant tout écran.

## Global Constraints

- Aucune donnée de santé réelle : lignes, noms et valeurs fictifs. Aucun nom d'hôte interne, aucun prénom du mainteneur.
- **Rien sans accord.** Aucune requête vers `huggingface.co` avant l'appui sur « Télécharger et activer ». Le téléchargement ne porte ni identifiant, ni en-tête propre à l'app ou au téléphone au-delà de ce qu'envoie OkHttp ; aucun autre échange réseau n'est ajouté.
- **Les documents ne sortent pas.** Le modèle tourne dans le processus de l'app ; consigne, texte lu et réponse restent en mémoire, jamais dans les journaux ni dans un fichier.
- **Une proposition sans preuve est jetée** (garde-fous de la tâche 1). **Les valeurs d'un bilan ne passent jamais par le modèle.**
- **Toute ligne complétée par le modèle est « À vérifier »**, quel que soit son contenu (choix du concepteur, plus strict que la spécification, qui parlait de la marque « proposé »).
- Le modèle n'est chargé que pendant une analyse et libéré aussitôt ; l'option n'est proposée qu'à partir de 6 Go de mémoire vive (`ActivityManager.MemoryInfo.totalMem ≥ 5,5 × 10⁹`) et sur arm64 ; ailleurs, ni ligne de réglage ni carte.
- Le modèle est rangé dans `noBackupFilesDir/lecture-avancee/` : hors du coffre, hors des sauvegardes et du partage.
- Le mode démo ne change pas : la ligne de réglage y répond `DemoLimits.IMPORT`.
- Seuils : l'IA n'est gardée que si elle ajoute au moins 15 points de posologies justes sur le jeu de la tâche 2 ; moins de 30 secondes pour l'analyse d'une ordonnance sur le Galaxy S24+ (à mesurer sur le téléphone).
- La maquette fait foi pour l'apparence et les libellés, recopiés ici ; les textes ajoutés sont listés plus bas.
- Formulaires : `rememberDraft` ; commits `type(portée): résumé`, portée `lecture` ; `.github/`, Gradle, `scripts/` et manifeste modifiés sont signalés dans la PR. `PRIVACY.md` et l'écran Confidentialité sont mis à jour (tâche 8).

## Le modèle, épinglé

| | |
| --- | --- |
| Fichier | `Qwen3.5-2B-Q4_K_M.gguf`, 1 280 835 840 octets (« 1,3 Go » à l'écran) |
| URL | `https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/f6d5376be1edb4d416d56da11e5397a961aca8ae/Qwen3.5-2B-Q4_K_M.gguf` |
| SHA-256 | `aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223` (vérifié sur le fichier téléchargé le 25 décembre 2026) |
| Licence | Apache 2.0 (modèle de Qwen ; conversion GGUF publiée par unsloth, Qwen n'en publie pas) |

La taille affichée vient de cette constante, jamais d'un texte en dur : la planche dit « 1,1 Go », l'app dira « 1,3 Go ».

## Textes ajoutés (absents des planches, reportés dans la note de la maquette par le fil de conception)

| Où | Texte |
| --- | --- |
| Étape d'analyse (même écran que « Lecture du document ») | « Analyse de l'ordonnance » ; « Médicament 1 sur 2 » ; « De 10 à 30 secondes » ; « Tout se passe sur ce téléphone. Rien n'est envoyé. » ; bouton « Passer l'analyse » |
| Feuille de l'extrait, ligne complétée par le modèle | « Complété par la lecture avancée. Comparez avec le document. » |
| Écran d'accord, place insuffisante | « Il faut 1,6 Go libres. Il vous reste 0,9 Go. » ; « Télécharger et activer » désactivé |
| Téléchargement en attente | « En attente du Wi-Fi » ; « En pause » avec « Reprendre » |
| Téléchargement, échecs | « Le fichier reçu ne correspond pas à l'empreinte attendue. Il a été supprimé. » ; « Le téléchargement a échoué. » ; bouton « Réessayer » |
| Fin du téléchargement | Message « Lecture avancée activée » |
| Suppression | Confirmation « Supprimer le modèle ? » / « La lecture avancée sera désactivée. Vous pourrez le télécharger à nouveau. » / « Supprimer » |

## Review Focus

1. **Posologie à paliers** (« 3 comprimés 3 jours puis 2 puis 1 »). Une ligne de formulaire ne peut pas la porter : elle n'est pas envoyée au modèle et reste « à compléter ». Test dans la tâche 1.
2. **Le modèle invente** (un nombre, un moment, une consigne absents de la ligne). La réponse est jetée en entier et la ligne reste comme les règles l'ont laissée. Test dans la tâche 1.
3. **Coupure pendant le téléchargement** (réseau, appli fermée, Wi-Fi perdu avec « En Wi-Fi uniquement »). Le fichier partiel est gardé et le téléchargement reprend au même octet. Test dans la tâche 4.
4. **Fichier corrompu ou remplacé chez l'hébergeur.** Empreinte différente : fichier supprimé, option non activée, message clair. Test dans la tâche 4.
5. **Verrouillage, appel entrant ou « Passer l'analyse » pendant l'analyse.** L'analyse s'arrête, le modèle est libéré, la fiche s'ouvre avec ce que les règles avaient lu. Test dans la tâche 6.

---

## Structure des fichiers

| Fichier | Rôle |
| --- | --- |
| `core/…/AdvancedReading.kt` | Lignes à analyser, consigne, schéma, garde-fous, fusion ; interface `PosologyModel` |
| `core/src/main/resources/lecture-avancee/consigne.txt`, `schema.json` | Consigne et schéma, lus par l'app et par le banc |
| `core/…/ModelDownload.kt` | États, phrases et calculs du téléchargement (purs) |
| `core/src/test/resources/posology/difficiles.json`, `scripts/reading-bench/llm.py` | Jeu de posologies difficiles et réponses enregistrées du modèle |
| `app/…/advanced/AdvancedSettings.kt`, `ModelDownloader.kt`, `LlamaPosologyModel.kt` | Réglages, téléchargement, moteur |
| `app/…/ui/AdvancedReadingViews.kt` | Les trois pages, la ligne de Réglages, la carte de proposition |
| `app/…/CarnetViewModel.kt`, `ui/SettingsScreen.kt`, `ui/ScanViews.kt`, `ui/ReadMarks.kt`, `ui/Forms.kt`, `AndroidManifest.xml`, `app/build.gradle.kts` | Modifiés |

---

### Task 1: Lignes à analyser, consigne et garde-fous (`core`)

**Files:**
- Create: `core/…/AdvancedReading.kt`, `core/src/main/resources/lecture-avancee/consigne.txt`, `schema.json`
- Test: `core/src/test/kotlin/fr/carnetsante/core/AdvancedReadingTest.kt`

**Interfaces:**
- Consumes: `DocumentProposal`, `Proposed`, `Evidence`, `PrescriptionLine`, `ReadingForm.incomplete`, `Vocabulary.key` (plans 1 et 2).
- Produces:

```kotlin
interface PosologyModel : AutoCloseable {
    /** Réponse JSON du modèle à [line], sous la consigne et le schéma d'AdvancedReading. Bloquant ; [cancel] l'interrompt. */
    fun complete(system: String, line: String, schema: String, maxTokens: Int): String
    fun cancel()
}

object AdvancedReading {
    const val MAX_LINES = 8
    const val MAX_TOKENS = 160
    val system: String                                   // consigne.txt
    val schema: String                                   // schema.json
    /** Indices des lignes d'ordonnance à envoyer : posologie incomplète, texte lu présent, pas de palier ; MAX_LINES au plus. */
    fun candidates(proposal: DocumentProposal): List<Int>
    /** La ligne complétée, ou null si la réponse est illisible ou ne passe pas les garde-fous. */
    fun accept(line: Proposed<PrescriptionLine>, answer: String): Proposed<PrescriptionLine>?
    /** [candidates], [PosologyModel.complete] et [accept] pour chaque ligne ; [progress] reçoit (rang, total) ; [check] peut lever pour arrêter. */
    fun complete(proposal: DocumentProposal, model: PosologyModel, progress: (Int, Int) -> Unit = { _, _ -> }, check: () -> Unit = {}): DocumentProposal
}
```

`consigne.txt`, texte exact :

```
Tu lis une ligne d'ordonnance française et tu en extrais la posologie. Réponds en JSON. Recopie les mots de la ligne, n'invente rien, ne calcule rien. dose : la quantité par prise (exemple « 1 comprimé »). frequence : combien de fois ou à quels moments (exemple « 3 fois par jour », « matin et soir »). duree : la durée du traitement (exemple « 7 jours »). renouvellements : le nombre de renouvellements, 0 si la ligne n'en parle pas. consigne : les autres précisions de la ligne. Une information absente donne une chaîne vide.
```

`schema.json` : objet aux cinq propriétés requises `dose`, `frequence`, `duree` (chaînes), `renouvellements` (entier), `consigne` (chaîne). Le message envoyé au modèle est le texte lu de la ligne (`evidence.quote`), sans rien d'autre.

Règles fixées :

- `candidates` : ligne `ReadingForm.incomplete`, `evidence.quote` non vide, et dont la clé (`Vocabulary.key`) ne contient ni le mot « puis » ni « ensuite » ni « palier ».
- `accept` jette la réponse (rend null) si : le JSON est illisible ; `dose` est vide ; un champ dépasse 60 caractères ; `dose` contient une unité de dosage (`mg`, `µg`, `μg`, `g` isolé, `%`, `UI`) ; un nombre écrit en chiffres dans `dose`, `frequence` ou `duree` n'apparaît pas dans le texte lu (comparaison des suites de chiffres, virgule et point confondus) ; un mot de trois lettres ou plus de `dose`, `frequence` ou `duree` n'apparaît pas dans le texte lu, clés comparées, en acceptant les développements `cp`→`comprimé`, `gél`→`gélule`, `j`→`jour`, `sem`→`semaine`, `x`→`fois` ; `renouvellements` n'est pas entre 0 et 12, ou est non nul sans que le texte lu contienne « renouvel ».
- `consigne` : gardée seulement si chacun de ses mots de trois lettres ou plus apparaît dans le texte lu ; sinon elle est remplacée par la consigne que les règles avaient laissée (le reste de la réponse est gardé).
- Ligne acceptée : `PrescriptionLine(médicament inchangé, dose, fréquence, durée, renouvellements, consigne)`, `Evidence` inchangée sauf `doubt = true`.
- `complete` ne touche ni au type, ni à la date, ni au soignant, ni aux lignes non candidates ; une exception de `model.complete` autre que l'arrêt laisse la ligne telle quelle et continue.

- [ ] **Step 1 : tests qui échouent** (`AdvancedReadingTest`, faux `PosologyModel` qui rend des réponses choisies) : sur une proposition à trois lignes (une complète, une « Paracétamol 1 g » incomplète de texte lu « Paracétamol 1 g : 1 comprimé toutes les 6 heures si douleurs, pendant 5 jours », une à paliers), `candidates` rend `[1]` ; la réponse `{"dose":"1 comprimé","frequence":"toutes les 6 heures","duree":"5 jours","renouvellements":0,"consigne":"si douleurs"}` est acceptée, la ligne porte ces valeurs et `doubt == true` ; sont jetées : `"dose":"2 comprimés"` (nombre absent), `"frequence":"3 fois par jour"` (absents), `"dose":"1 g"` (dosage), `"dose":""`, `"renouvellements":2` sans « renouvel » dans le texte, du texte qui n'est pas du JSON ; une consigne `"à jeun"` absente du texte est remplacée par la consigne des règles et la ligne est gardée ; `"dose":"1 comprimé"` pour un texte lu « 1 cp » est acceptée ; `complete` appelle le modèle une fois, `progress` reçoit `(1, 1)`, les deux autres lignes sont inchangées ; un `check` qui lève arrête sans modifier la proposition ; 12 lignes incomplètes donnent 8 appels.
- [ ] **Step 2 :** `./gradlew :core:test --tests '*AdvancedReadingTest'`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire `AdvancedReading.kt` et les deux ressources.
- [ ] **Step 4 :** relancer. Attendu : PASS.
- [ ] **Step 5 : Commit** `feat(lecture): lignes à compléter, consigne et garde-fous de la lecture avancée`.

### Task 2: Le banc qui décide (`core`, `scripts`)

**Files:**
- Create: `core/src/test/resources/posology/difficiles.json`, `scripts/reading-bench/llm.py`, `core/src/test/kotlin/fr/carnetsante/core/PosologyBenchTest.kt`
- Modify: `scripts/reading-bench/README.md`, `docs/lecture-banc.md`

**Interfaces:**
- Consumes: `AdvancedReading`, `PosologyReading`, `PrescriptionReading`.
- Produces : dans `difficiles.json`, 40 lignes fictives au moins, chacune `{ "text", "expected": { "dose", "frequency", "duration", "renewals" } | null, "answer" }` ; `expected` nul veut dire « ne doit pas être complétée » (paliers) ; `answer` est la réponse brute du modèle, écrite par `llm.py`.

Le jeu reprend les douze lignes de `ocr-ia-locale/essai-modeles/essai.py` et en ajoute dans les mêmes familles : « si besoin » et maximum par jour, fourchettes (« 1 à 2 »), abréviations (`cp`, `gél`, `x 3 /j`, `pdt`), nombres en lettres, moments multiples avec consigne, « QSP » et renouvellement, formes non orales (bouffées, applications, gouttes), paliers (8 lignes au moins), médicaments vétérinaires inventés. `llm.py` (llama-cpp-python, modèle et empreinte du tableau « Le modèle, épinglé », `temperature = 0`, `n_ctx = 1024`, consigne et schéma lus dans `core/src/main/resources/lecture-avancee/`) écrit `answer`, `model` et `seconds` par ligne.

- [ ] **Step 1 :** écrire le jeu (`text`, `expected`) et `llm.py` ; lancer `python3 -I scripts/reading-bench/llm.py`. Si `huggingface.co` ou la compilation de llama-cpp-python sont refusés, c'est un blocage : le dire.
- [ ] **Step 2 :** écrire `PosologyBenchTest` : pour chaque ligne, les règles seules (`PrescriptionReading` sur une rangée « Médicament-fictif 10 mg : {text} »), puis `AdvancedReading.accept` avec `answer`. Mesures affichées et écrites dans `docs/lecture-banc.md`, section « Lecture avancée » : posologies justes par les règles seules ; avec la lecture avancée ; gain en points ; réponses jetées par les garde-fous ; réponses acceptées et fausses (liste entière) ; lignes à paliers complétées (doit valoir 0) ; secondes par ligne.
- [ ] **Step 3 : assertions** : gain d'au moins 15 points ; aucune ligne `expected == null` complétée ; parmi les réponses acceptées, au plus 10 % de fausses.
- [ ] **Step 4 : décision.** Si une assertion échoue : ne modifier ni le jeu, ni les seuils, ni les attentes pour passer. Une correction des garde-fous ou une seule reformulation de la consigne sont permises, avec le jeu entier remesuré ; si cela ne suffit pas, s'arrêter ici, laisser le test en échec sur la branche, écrire les chiffres dans la PR et le dire au mainteneur : les tâches 3 à 8 ne se font pas.
- [ ] **Step 5 : Commit** `test(lecture): banc des posologies difficiles, avec et sans lecture avancée`.

### Task 3: États et phrases du téléchargement (`core`)

**Files:**
- Create: `core/…/ModelDownload.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ModelDownloadTest.kt`

**Interfaces:**
- Produces:

```kotlin
object AdvancedModel {
    const val URL: String; const val SHA256: String; const val BYTES: Long = 1_280_835_840
    const val FILE = "Qwen3.5-2B-Q4_K_M.gguf"; const val HOST = "huggingface.co"
    /** Place demandée avant de commencer : le fichier et un quart de marge. */
    const val NEEDED: Long = BYTES + BYTES / 4
}
enum class DownloadFailure { HASH, NETWORK, SPACE }
sealed interface DownloadState {
    data object Off : DownloadState
    data class Running(val done: Long, val bytesPerSecond: Long) : DownloadState
    data class Waiting(val done: Long) : DownloadState          // en attente du Wi-Fi
    data class Paused(val done: Long) : DownloadState
    data class Failed(val reason: DownloadFailure) : DownloadState
    data class Ready(val day: String) : DownloadState           // AAAA-MM-JJ du téléchargement
}
object ModelDownload {
    fun size(bytes: Long): String                               // « 420 Mo », « 1,3 Go », « 96 Go »
    fun progress(state: DownloadState.Running): String          // « 420 Mo sur 1,3 Go · environ 4 min »
    fun settingsLine(state: DownloadState, enabled: Boolean): String
    fun space(free: Long): String                               // « Il vous reste 96 Go libres sur ce téléphone. »
    fun spaceMissing(free: Long): String?                       // null si la place suffit
    fun installed(state: DownloadState.Ready): String           // « 1,3 Go · téléchargé le 23 déc. 2026 depuis huggingface.co »
}
```

Textes : `size` en Mo entiers sous 1 Go, en Go à une décimale (virgule) jusqu'à 10 Go, entiers au-delà ; durée « moins d'une minute », « environ 4 min », omise quand le débit est nul ; `settingsLine` : « Désactivée · un modèle d'IA à télécharger », « Téléchargement · 38 % », « En attente du Wi-Fi », « Téléchargement en pause », « Activée », « Installée · désactivée », « Le téléchargement a échoué » ; `spaceMissing` : « Il faut 1,6 Go libres. Il vous reste 0,9 Go. ».

- [ ] **Step 1 : tests qui échouent** pour chaque texte ci-dessus (420 000 000 sur le total à 3 500 000 octets par seconde donne « 420 Mo sur 1,3 Go · environ 4 min »).
- [ ] **Step 2 :** `./gradlew :core:test --tests '*ModelDownloadTest'`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire `ModelDownload.kt`.
- [ ] **Step 4 :** relancer. Attendu : PASS.
- [ ] **Step 5 : Commit** `feat(lecture): états et phrases du téléchargement du modèle`.

### Task 4: Réglages et téléchargement (`app`)

**Files:**
- Create: `app/…/advanced/AdvancedSettings.kt`, `app/…/advanced/ModelDownloader.kt`
- Modify: `app/src/main/AndroidManifest.xml` (`ACCESS_NETWORK_STATE`), `app/…/CarnetApplication.kt`
- Test: `app/src/test/java/fr/carnetsante/ModelDownloaderTest.kt`

**Interfaces:**
- Consumes: `AdvancedModel`, `DownloadState`, `DownloadFailure`.
- Produces:

```kotlin
class AdvancedSettings(context: Context) {            // préférences « carnet_settings », comme ThemeSettings
    val wifiOnly: StateFlow<Boolean>                  // vrai par défaut
    val analyse: StateFlow<Boolean>                   // « Analyser les ordonnances », vrai dès l'installation
    val offerDismissed: StateFlow<Boolean>
    val downloadedOn: String?                         // AAAA-MM-JJ
    fun setWifiOnly(on: Boolean); fun setAnalyse(on: Boolean); fun dismissOffer()
    companion object { fun eligible(context: Context): Boolean }   // arm64 et 6 Go
}
class ModelDownloader(private val dir: File, private val client: OkHttpClient, private val url: String = AdvancedModel.URL,
                      private val bytes: Long = AdvancedModel.BYTES, private val sha256: String = AdvancedModel.SHA256,
                      private val onWifi: () -> Boolean, private val free: () -> Long, private val scope: CoroutineScope) {
    val state: StateFlow<DownloadState>
    val file: File                                    // dir/FILE ; le partiel est dir/FILE.part
    fun start(wifiOnly: Boolean); fun pause(); fun resume(); fun cancel()   // cancel supprime le partiel
    fun delete()                                      // supprime le modèle, retour à Off
    fun networkChanged()                              // appelé par le NetworkCallback : Waiting ↔ Running
}
```

Comportement : un seul téléchargement à la fois, dans la portée de l'application (il continue quand on change d'écran, s'arrête avec le processus, et reprend à l'ouverture suivante de l'app s'il était en cours). Requête `GET` avec `Range: bytes=<taille du partiel>-` ; une réponse 200 repart de zéro, une 206 continue, une 416 avec partiel complet passe à la vérification ; redirections suivies (l'hébergeur redirige vers son CDN). Écriture au fil de l'eau dans `FILE.part`. À la fin : taille égale à `bytes` et SHA-256 égal à `sha256`, puis renommage en `FILE` et `Ready` ; sinon suppression et `Failed(HASH)`. `Failed(SPACE)` si `free() < AdvancedModel.NEEDED` au départ. « En Wi-Fi uniquement » : hors Wi-Fi (`NetworkCapabilities.TRANSPORT_WIFI` absent), `Waiting`. Une erreur réseau donne `Failed(NETWORK)`, le partiel est gardé. Au lancement de l'app : `FILE` présent donne `Ready`, `FILE.part` seul donne `Paused`.

- [ ] **Step 1 : tests qui échouent** (`ModelDownloaderTest`, MockWebServer, fichier de 1 Mo et son empreinte passés au constructeur, dossier temporaire) : téléchargement complet donne `Ready` et un fichier à la bonne empreinte ; coupure à mi-chemin puis `resume` envoie `Range: bytes=524288-` et finit en `Ready` ; un octet modifié donne `Failed(HASH)` et aucun fichier ni partiel ; un 404 donne `Failed(NETWORK)` ; `free` trop petit donne `Failed(SPACE)` sans aucune requête ; `onWifi` faux avec `wifiOnly` donne `Waiting` sans requête, puis `networkChanged` avec `onWifi` vrai démarre ; `pause` garde le partiel, `cancel` le supprime ; `delete` après `Ready` supprime le fichier et rend `Off` ; aucune requête n'est faite tant que `start` n'est pas appelé ; la requête ne porte aucun en-tête hors `Range`, `Host`, `User-Agent`, `Accept-Encoding`, `Connection`.
- [ ] **Step 2 :** `./gradlew :app:testDebugUnitTest --tests '*ModelDownloaderTest'` (ou job `build`). Attendu : échec de compilation.
- [ ] **Step 3 :** écrire les deux classes ; créer le `ModelDownloader` dans `CarnetApplication` avec `noBackupFilesDir/lecture-avancee`, un `OkHttpClient` propre (pas celui du partage) et un `ConnectivityManager.NetworkCallback`.
- [ ] **Step 4 :** relancer. Attendu : PASS.
- [ ] **Step 5 : Commit** `feat(lecture): téléchargement du modèle sur accord, avec reprise et empreinte`.

### Task 5: Le moteur (`app`)

**Files:**
- Create: `app/…/advanced/LlamaPosologyModel.kt`
- Modify: `app/build.gradle.kts`
- Test: `app/src/androidTest/java/fr/carnetsante/LlamaPosologyModelTest.kt`

**Interfaces:**
- Consumes: `PosologyModel` (tâche 1).
- Produces: `class LlamaPosologyModel(file: File) : PosologyModel` ; le constructeur charge le modèle et lève `IllegalStateException("Le modèle n'a pas pu être chargé.")` en cas d'échec ; `close()` libère tout.

Avec Llamatik 2.7.0 (`LlamaBridge`) : `initGenerateModel(chemin)`, `updateGenerateParams(temperature = 0, maxTokens = 160, topP = 1, topK = 1, repeatPenalty = 1, contextLength = 1024, numThreads = 4, useMmap = true, flashAttention = false, batchSize = 256, gpuLayers = 0)`, `generateJsonWithContext(system, "", line, schema)`, `nativeCancelGenerate()`, `shutdown()`. `LlamaBridge` est un objet unique : une seule instance de `LlamaPosologyModel` à la fois (verrou), l'analyse étant déjà seule dans le modèle de vue. Lire les signatures exactes dans la documentation de la version (Context7, `/llamatik/llamatik`) avant d'écrire.

Gradle : `implementation("com.llamatik:core:2.7.0")` ; ses bibliothèques natives (`libllama*.so`, `libggml*.so`, `libomp.so`, `libwhisper.so`, `libparakeet.so`) sont retirées pour `armeabi-v7a` et `x86` dans toutes les variantes et pour `x86_64` dans `release`, par le même mécanisme que celles d'ONNX Runtime.

- [ ] **Step 1 : test qui échoue** (appareil, sans modèle) : `LlamaPosologyModel(File(cacheDir, "absent.gguf"))` lève `IllegalStateException` sans faire tomber le processus ; un fichier de 16 octets aléatoires aussi ; `LlamaBridge.shutdown()` après un échec ne lève pas.
- [ ] **Step 2 :** `./gradlew :app:compileDebugAndroidTestSources`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire le moteur et la configuration Gradle.
- [ ] **Step 4 :** relancer ; lire dans le job de la PR le poids de `app-debug.apk` et estimer `release`. Attendu d'après l'archive de la bibliothèque : environ 24 Mo de plus, soit un APK publié d'environ 82 Mo. Écrire le chiffre mesuré en tête de « Risques et points d'attention » de la PR.
- [ ] **Step 5 : Commit** `feat(lecture): moteur llama.cpp de la lecture avancée`.

### Task 6: L'analyse dans le déroulé de la lecture

**Files:**
- Modify: `app/…/CarnetViewModel.kt`, `app/…/ui/ScanViews.kt`, `app/…/ui/ReadMarks.kt`, `app/…/ui/CarnetApp.kt`
- Test: `app/src/test/java/fr/carnetsante/AdvancedFlowTest.kt`, `app/src/androidTest/java/fr/carnetsante/AnalysisViewsTest.kt`

**Interfaces:**
- Consumes: `AdvancedReading.complete`, `AdvancedSettings`, `ModelDownloader.state`, `LlamaPosologyModel`, `Scan`, `ReadResult` (plan 2).
- Produces: `data class Scan.Analysing(override val profileId: String, val line: Int, val lines: Int) : Scan` ; `fun skipAnalysis()` ; `ScanFlow.analyses(kind: ReadKind?, candidates: Int, ready: Boolean, enabled: Boolean): Boolean` ; `ReadResult.advanced: Set<String>` (clés `ReadingForm.key` des lignes complétées par le modèle).

Déroulé : après `DocumentReader.read`, si `ScanFlow.analyses` (ordonnance, au moins une ligne candidate, modèle `Ready`, « Analyser les ordonnances » activé), l'état passe à `Scan.Analysing` ; sur `Dispatchers.Default`, `LlamaPosologyModel(file).use { AdvancedReading.complete(proposal, it, progress, check = { ensureActive() }) }`. `skipAnalysis`, le retour système et le verrouillage appellent `model.cancel()`, annulent le travail et ouvrent la fiche avec la proposition des règles. Une exception au chargement ouvre aussi la fiche des règles, sans message d'erreur bloquant. Durée bornée : au-delà de 60 secondes, l'analyse s'arrête d'elle-même et garde les lignes déjà complétées. L'écran d'analyse est `ReadingDialog` avec les textes du tableau « Textes ajoutés ». Dans `EvidenceSheet`, une ligne dont la clé est dans `advanced` dit « Complété par la lecture avancée. Comparez avec le document. ».

- [ ] **Step 1 : tests qui échouent.** `AdvancedFlowTest` : `analyses(PRESCRIPTION, 2, true, true)` est vrai ; faux pour `LAB`, pour 0 candidate, modèle absent, ou réglage coupé. `AnalysisViewsTest` : `ReadingDialog` pour `Scan.Analysing("p", 1, 2)` montre « Analyse de l'ordonnance », « Médicament 1 sur 2 », et « Passer l'analyse » appelle `onStop` ; `EvidenceSheet` d'une ligne complétée montre la phrase ci-dessus et la pastille « À vérifier ».
- [ ] **Step 2 :** `./gradlew :app:testDebugUnitTest --tests '*AdvancedFlowTest'`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire.
- [ ] **Step 4 :** relancer ; `:app:compileDebugAndroidTestSources` passe. Attendu : PASS.
- [ ] **Step 5 : Commit** `feat(lecture): analyse des ordonnances par la lecture avancée, arrêtable`.

### Task 7: Réglages, accord, téléchargement, état activé, carte de proposition

**Files:**
- Create: `app/…/ui/AdvancedReadingViews.kt`
- Modify: `app/…/ui/SettingsScreen.kt`, `app/…/ui/Forms.kt`, `app/…/CarnetViewModel.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/AdvancedReadingViewsTest.kt`

**Interfaces:**
- Consumes: `DownloadState`, `ModelDownload`, `AdvancedSettings`, `ModelDownloader`.
- Produces: `@Composable fun AdvancedReadingScreen(state: DownloadState, wifiOnly: Boolean, analyse: Boolean, free: Long, actions: AdvancedActions, onBack: () -> Unit)` qui montre la page d'accord (`Off`, `Failed`), de téléchargement (`Running`, `Waiting`, `Paused`) ou l'état activé (`Ready`) ; `class AdvancedActions(val start: () -> Unit, val setWifiOnly: (Boolean) -> Unit, val pause: () -> Unit, val resume: () -> Unit, val cancel: () -> Unit, val setAnalyse: (Boolean) -> Unit, val delete: () -> Unit)` ; `@Composable fun AdvancedOfferCard(onDismiss: () -> Unit, onMore: () -> Unit)`.

Libellés (planches) :

- Réglages, sous « Vérifier le coffre » : « Lecture avancée des ordonnances » et `ModelDownload.settingsLine`. Absente si `AdvancedSettings.eligible` est faux.
- `LectureAvancee` : titre « Lecture avancée » ; « Compléter les ordonnances » ; « Un modèle d'IA installé sur ce téléphone comprend les posologies que la lecture simple laisse vides. » ; « Avant de télécharger » ; « 1,3 Go à télécharger, une seule fois » / `ModelDownload.space` ; « Depuis huggingface.co » / « C'est le site qui héberge le modèle. Il verra l'adresse internet de ce téléphone, et rien de votre carnet. » ; « Vos documents restent ici » / « Le modèle lit sur le téléphone. Aucun document, aucun texte n'est envoyé. » ; « Supprimable à tout moment » / « Dans Réglages. La lecture simple continue de marcher sans lui. » ; interrupteur « En Wi-Fi uniquement » / « Le téléchargement attend le Wi-Fi » ; boutons « Télécharger et activer » et « Pas maintenant ».
- `LectureAvanceeTelechargement` : « Téléchargement » ; `ModelDownload.progress` ; « En Wi-Fi » ; « S'il se coupe, le téléchargement reprend où il en était. » ; « Vérifié à l'arrivée » / « Le fichier est comparé à l'empreinte attendue. S'il ne correspond pas, il est supprimé. » ; « Vous pouvez continuer » / « La lecture simple marche pendant ce temps. Vous serez prévenu à la fin. » ; « Mettre en pause » ; « Annuler le téléchargement ». La fin est annoncée par le message « Lecture avancée activée » si l'app est ouverte, sans notification système.
- `LectureAvanceeActive` : « Activée » ; « Les ordonnances scannées passent par une analyse de 10 à 30 secondes, que vous pouvez arrêter. » ; interrupteur « Analyser les ordonnances » / « Seulement les posologies non comprises » ; « Modèle installé » / `ModelDownload.installed` ; « Hors du coffre et des sauvegardes » / « Ce n'est pas une donnée de santé : il n'est ni sauvegardé, ni partagé » ; « Supprimer le modèle » / « Libère 1,3 Go. La lecture simple reste. », avec la confirmation du tableau « Textes ajoutés ».
- Carte violette de `SaisieOrdonnanceLue`, sous « Ajouter un médicament » : « Une posologie n'a pas été comprise » ; « La lecture avancée peut la compléter, avec un modèle installé sur ce téléphone. » ; « Non merci » (`dismissOffer`, la carte ne revient jamais) ; « En savoir plus » (ouvre la page d'accord, la fiche restant ouverte derrière). Montrée seulement si : fiche ouverte par une lecture, une ligne `incomplete`, état `Off`, `eligible`, pas en démo, `offerDismissed` faux.

- [ ] **Step 1 : tests qui échouent** (`AdvancedReadingViewsTest`) : pour `Off`, la page montre « 1,3 Go à télécharger, une seule fois », « Depuis huggingface.co », l'interrupteur coché, et « Télécharger et activer » appelle `start` ; avec 0,9 Go libres, le bouton est désactivé et « Il faut 1,6 Go libres. Il vous reste 0,9 Go. » est montré ; pour `Running(420 Mo, 3,5 Mo/s)`, « 420 Mo sur 1,3 Go · environ 4 min » et « Mettre en pause » appelle `pause` ; pour `Paused`, « Reprendre » ; pour `Failed(HASH)`, le message et « Réessayer » ; pour `Ready("2026-12-23")`, « Activée », « 1,3 Go · téléchargé le 23 déc. 2026 depuis huggingface.co », « Supprimer le modèle » demande confirmation puis appelle `delete` ; la carte : « Non merci » appelle `onDismiss`, « En savoir plus » `onMore`.
- [ ] **Step 2 :** `./gradlew :app:compileDebugAndroidTestSources`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire d'après les planches.
- [ ] **Step 4 :** relancer. Attendu : la compilation passe ; PASS dans le job `device`.
- [ ] **Step 5 : Commit** `feat(lecture): réglage, accord et suivi du téléchargement de la lecture avancée`.

### Task 8: Confidentialité, documentation, copie de la maquette

**Files:**
- Modify: `PRIVACY.md`, l'écran Confidentialité (`PrivacyActivity`), `README.md`, `docs/DEVICE-VALIDATION.md`, `docs/lecture-banc.md`, `docs/design/`

- [ ] **Step 1 :** `PRIVACY.md` et l'écran Confidentialité : la lecture avancée est facultative ; son activation télécharge un fichier depuis huggingface.co, qui voit alors l'adresse internet du téléphone et rien du carnet ; aucun document ni texte n'est envoyé ; le modèle se supprime dans Réglages ; la permission d'état du réseau sert seulement à attendre le Wi-Fi. README : la promesse « le réseau ne sert qu'à joindre le stockage que vous choisissez » gagne cette exception, dite en clair.
- [ ] **Step 2 :** `docs/DEVICE-VALIDATION.md`, section « Lecture avancée » : accord, téléchargement en Wi-Fi, coupure et reprise, passage en données mobiles avec « En Wi-Fi uniquement », suppression ; une ordonnance imprimée avec « si douleurs » : durée de l'analyse (moins de 30 secondes), ligne complétée « À vérifier », extrait ; « Passer l'analyse » ; verrouillage pendant l'analyse ; mémoire (pas de fermeture de l'app) ; mode avion : l'analyse marche.
- [ ] **Step 3 :** mettre à jour `docs/design` depuis la maquette.
- [ ] **Step 4 :** `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestSources` (ou job `build`). Attendu : succès.
- [ ] **Step 5 : Commit** `docs(lecture): confidentialité et validation de la lecture avancée`.

---

## Ce que ce plan ne décide pas

- **Garder ou non l'IA** (étape 4 de la spécification) : le banc de la tâche 2 donne un premier oui ou non ; la décision finale se prend après l'essai sur le téléphone du mainteneur, avec ses vrais documents.
- **La bibliothèque native.** Llamatik ajoute environ 24 Mo à l'APK de tout le monde pour une option que peu activeront. L'autre voie est de compiler llama.cpp dans la CI (quelques Mo, mais une chaîne de compilation C++ à entretenir et un dépôt de plus à joindre) : `PosologyModel` isole ce choix, changer de moteur ne touche que la tâche 5.
- La durée d'analyse sur le Galaxy S24+ : 10 secondes par ligne ont été mesurées sur un processeur d'ordinateur à 4 cœurs.
