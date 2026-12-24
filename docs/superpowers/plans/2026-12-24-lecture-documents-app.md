# Lecture de documents, plan 2 : l'OCR dans l'app et les écrans

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** « Scanner un document » dans la feuille « Ajouter » : une photo ou un PDF est lu sur le téléphone, puis le formulaire habituel du bilan ou de l'ordonnance s'ouvre rempli, chaque champ lu portant sa marque et son extrait du document.

**Architecture:** La lecture d'une page (préparation de l'image, découpe des lignes, décodage du texte) est du Kotlin pur dans `core`, derrière une interface `OcrEngine` : elle se teste sur ordinateur avec les vrais modèles. L'app fournit seulement le moteur (ONNX Runtime pour Android), le rendu des pages (lecteur PDF d'Android, en mémoire) et les écrans. Le texte lu passe par `DocumentReader` (plan 1, déjà fusionné) ; l'état des marques est une fonction pure de la proposition et de la saisie en cours.

**Tech Stack:** Kotlin, Compose, CameraX (déjà présents). Nouveau : `com.microsoft.onnxruntime:onnxruntime-android:1.32.0` dans `app`, `com.microsoft.onnxruntime:onnxruntime:1.32.0` en `testImplementation` dans `core`. Modèles PP-OCRv6 small (détection et reconnaissance, Apache 2.0) au format ONNX, publiés par PaddlePaddle.

**Spec:** `docs/superpowers/specs/2026-12-23-lecture-documents-design.md` (étape 2). Maquette : page « Carnet », rangée « Scanner un document », planches `ScannerSource`, `ScannerPhoto`, `LectureEnCours`, `SaisieBilanLu`, `ExtraitLu`, `SaisieOrdonnanceLue`, `LectureEchec`, et `Ajouter` ; règle 61 « Ce que l'app lit, elle le montre ». Validées par le mainteneur le 24 décembre 2026.

Hors de ce plan (plan 3, lecture avancée) : la ligne « Lecture avancée des ordonnances » des Réglages, la carte violette « Une posologie n'a pas été comprise » de `SaisieOrdonnanceLue`, tout téléchargement.

## Global Constraints

- Aucune donnée de santé réelle : pages de test dessinées par les tests, noms et valeurs fictifs. Aucun nom d'hôte interne, aucun prénom du mainteneur.
- Aucune permission nouvelle, aucun accès réseau nouveau à l'exécution. Rien dans les journaux (ni texte lu, ni nom de fichier).
- Rien ne traîne : octets du PDF, images de page et texte lu restent en mémoire, sont remis à zéro ou libérés après usage ; aucun fichier temporaire en clair (le PDF s'ouvre par `Os.memfd_create`, pas par un fichier du cache).
- Rien n'est enregistré seul : la fiche et son document n'existent qu'après « Enregistrer » ou « Ajouter au carnet ». Le document n'est jamais perdu : arrêt, échec ou refus mènent à « Classer le document », document joint.
- Le mode démo ne change pas : « Scanner un document » y répond `DemoLimits.IMPORT`.
- La maquette fait foi pour l'apparence et les libellés ; les libellés cités ici en sont recopiés. Les ajouts de texte que ce plan introduit sont listés dans « Textes ajoutés » : ne pas en inventer d'autres.
- Formulaires : `rememberDraft`, fermeture seulement si l'enregistrement est accepté (AGENTS.md).
- 10 pages au plus par document. Pages rendues avec un grand côté de 2000 px.
- Mesures de la spécification : moins de 5 secondes par page sur le Galaxy S24+ ; aucun plantage par manque de mémoire ; poids de l'APK publié mesuré et rapporté (voir tâche 9).
- Commits `type(portée): résumé` en français, portée `lecture`. `.github/`, Gradle, `scripts/` et manifeste modifiés sont signalés dans « Risques et points d'attention » de la PR.
- Vérification : `./gradlew :core:test` puis le job `build` de la PR ; les tests d'appareil tournent dans le job `device` quand la PR quitte l'état brouillon.

## Textes ajoutés (absents des planches, à reporter dans la note de la maquette par le fil de conception)

| Où | Texte |
| --- | --- |
| Confirmation à l'enregistrement, s'il reste des doutes | Titre « Enregistrer sans vérifier ? » ; texte : la phrase du bas de fiche (« Il reste 1 champ à vérifier : Ferritine ») ; boutons « Vérifier » et « Enregistrer » |
| Feuille ouverte par la carte « N lignes non rangées » | Titre « Lignes non rangées » ; par ligne, le texte lu et « Ajouter comme analyse » |
| Bandeau de « Classer le document », document de plus de 10 pages | « Ce document est trop long pour être lu » / « Il a N pages et la lecture s'arrête à 10. Il est gardé : classez-le à la main. » |
| Bandeau, téléphone sans lecture (ni arm64 ni x86_64) | « La lecture n'est pas disponible sur ce téléphone » / « Le document est gardé : classez-le à la main. » |
| Photographier, plus de 10 pages | Message « 10 pages au plus. » |

Deux écarts voulus avec la planche `ExtraitLu`, parce que les règles ne donnent ni le caractère douteux ni le numéro de ligne : la phrase est « L'app a lu **318**, sans en être sûre. Comparez avec le document. » et le repère est « Page 1 ». La planche est corrigée dans la maquette par le fil de conception.

## Review Focus

1. **Page de côté ou à l'envers** (PDF numérisé tourné de 90°). La lecture ne doit pas remplir une fiche de travers : elle finit en « Je n'ai pas pu lire ce document ». Test dans la tâche 3.
2. **Verrouillage ou rotation pendant la lecture ou la fiche ouverte.** Rien n'est écrit, rien ne plante ; la fiche gardée par les brouillons retrouve son document et ses marques, sinon tout est effacé de la mémoire. Test dans la tâche 5.
3. **Arrêt pendant la lecture.** « Arrêter et classer à la main » rend la main en moins d'une seconde et libère le moteur. Test dans les tâches 3 et 5.
4. **Champ corrigé puis remis à la valeur lue.** La marque suit la valeur : elle revient, et un doute levé par « C'est juste » reste levé. Test dans la tâche 4.
5. **PDF protégé, vide ou de 40 pages, photo de 50 mégapixels.** Chacun mène à la page d'erreur existante ou à « Classer le document », sans dépassement de mémoire. Tests dans les tâches 5 et 8.

---

## Structure des fichiers

| Fichier | Rôle |
| --- | --- |
| `scripts/ocr-models/fetch.sh`, `scripts/ocr-models/dict.py`, `scripts/ocr-models/README.md` | Téléchargement vérifié des modèles et extraction du dictionnaire |
| `app/src/main/assets/ocr/det.onnx`, `rec.onnx`, `dict.txt`, `NOTICE.txt` | Modèles livrés dans l'APK |
| `core/…/ScanPdf.kt` | Photos vers un PDF, une photo par page |
| `core/…/Ocr.kt` | `PageImage`, `OcrEngine`, `Recognized` |
| `core/…/TextDetection.kt` | Entrée du modèle de détection, zones de texte |
| `core/…/TextRecognition.kt` | Découpe d'une zone, décodage, `PageReader` |
| `core/…/ReadingForm.kt` | Marques, phrases de résumé, nom du fichier |
| `app/…/ocr/OnnxOcrEngine.kt`, `app/…/ocr/PdfPages.kt` | Moteur Android et rendu des pages |
| `app/…/ui/ScanViews.kt` | `ScannerSource`, `ScannerPhoto`, `LectureEnCours` |
| `app/…/ui/ReadMarks.kt` | Pastilles « Lu » et « À vérifier », carte d'en-tête, feuille de l'extrait, lignes non rangées |
| `app/…/ui/ExchangeDialogs.kt`, `Forms.kt`, `RecordFields.kt`, `PrescriptionLines.kt`, `AddSheet.kt`, `CarnetApp.kt`, `CarnetViewModel.kt`, `MainActivity.kt` | Modifiés |

`core/…` = `core/src/main/kotlin/fr/carnetsante/core/`, `app/…` = `app/src/main/java/fr/carnetsante/`.

---

### Task 1: Les modèles dans le dépôt

**Files:**
- Create: `scripts/ocr-models/fetch.sh`, `scripts/ocr-models/dict.py`, `scripts/ocr-models/README.md`
- Create: `app/src/main/assets/ocr/det.onnx`, `rec.onnx`, `dict.txt`, `NOTICE.txt`

**Interfaces:**
- Produces: `ocr/det.onnx`, `ocr/rec.onnx`, `ocr/dict.txt` (un caractère par ligne, dans l'ordre de `PostProcess.character_dict`), lus par les tâches 2, 3 et 5.

Sources, épinglées par révision et empreinte :

| Fichier | URL | SHA-256 |
| --- | --- | --- |
| `det.onnx` (9,88 Mo) | `https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx/resolve/5994b4f1a827310b6d38f6b13716af6381847be0/inference.onnx` | `d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e` |
| `rec.onnx` (21,2 Mo) | `https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/3d2d345e6a299891174f1397a72cdd81331359c7/inference.onnx` | `5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634` |
| `inference.yml` de la reconnaissance | même dépôt, même révision, `inference.yml` | à relever au premier téléchargement et à écrire dans `fetch.sh` |

Ces empreintes ont été relevées sur les pages du dépôt Hugging Face, pas sur les fichiers : si l'une ne correspond pas, s'arrêter et le signaler, ne pas la remplacer.

- [ ] **Step 1 :** écrire `fetch.sh` (`curl --fail --location`, `sha256sum --check`, échec si une empreinte diffère, sortie dans `app/src/main/assets/ocr/`) et `dict.py` (lit `inference.yml`, écrit `character_dict` dans `dict.txt`, une entrée par ligne, UTF-8, sans rien ajouter ; Python 3 standard et PyYAML).
- [ ] **Step 2 :** lancer `scripts/ocr-models/fetch.sh`. Attendu : trois « OK », `dict.txt` contient `é`, `è`, `à`, `ç`, `µ`, `°`. Si `huggingface.co` est refusé par le réseau de la session, c'est un blocage : le dire, ne pas chercher une autre source.
- [ ] **Step 3 :** relever dans `inference.yml` des deux modèles les valeurs de `PreProcess` et `PostProcess` et vérifier celles de ce plan (tâches 2 et 3) : détection `thresh 0.2`, `box_thresh 0.45`, `unclip_ratio 1.4`, moyenne et écart type ImageNet, image BGR ; reconnaissance `image_shape [3, 48, 320]`. Une différence se corrige dans le code et se note dans le README.
- [ ] **Step 4 :** `NOTICE.txt` (PP-OCRv6, PaddlePaddle, Apache 2.0, URL et révisions) et `README.md` (comment mettre à jour un modèle : changer révision et empreinte, relancer, relancer le banc).
- [ ] **Step 5 : Commit** `chore(lecture): modèles PP-OCRv6 small et leur téléchargement vérifié`.

### Task 2: Photos vers PDF, image de page et détection des lignes (`core`)

**Files:**
- Create: `core/…/ScanPdf.kt`, `core/…/Ocr.kt`, `core/…/TextDetection.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ScanPdfTest.kt`, `TextDetectionTest.kt`

**Interfaces:**
- Produces:

```kotlin
object ScanPdf {
    const val MAX_PAGES = 10
    /** Une photo par page, la page aux proportions de la photo (grand côté 842 pt), sans marge ni titre. */
    fun build(photos: List<CardPdf.Photo>): ByteArray
}

/** Pixels ARGB, rangée par rangée. */
class PageImage(val width: Int, val height: Int, val pixels: IntArray)

class Recognized(val steps: Int, val classes: Int, val probabilities: FloatArray)

interface OcrEngine : AutoCloseable {
    /** [input] : 1×3×[height]×[width], voir TextDetection.input. Rend [height]×[width] probabilités de 0 à 1. */
    fun detect(input: FloatArray, height: Int, width: Int): FloatArray
    /** [input] : 1×3×48×[width], voir TextRecognition.input. */
    fun recognize(input: FloatArray, width: Int): Recognized
}

/** Zone de texte tournée, en pixels de l'image de page : centre, largeur le long du texte, hauteur, angle en radians. */
data class TextRegion(val cx: Double, val cy: Double, val width: Double, val height: Double, val angle: Double, val score: Double)

object TextDetection {
    const val LONG_SIDE = 1280
    class Input(val data: FloatArray, val height: Int, val width: Int)
    fun input(image: PageImage): Input
    fun regions(probabilities: FloatArray, height: Int, width: Int, image: PageImage): List<TextRegion>
}
```

Valeurs fixées : `input` réduit l'image pour que son grand côté vaille au plus 1280 (jamais d'agrandissement), chaque côté arrondi au multiple de 32 le plus proche (32 au moins), interpolation bilinéaire, canaux dans l'ordre B, G, R, valeur `(v / 255 − moyenne) / écart type` avec moyennes `0.485, 0.456, 0.406` et écarts types `0.229, 0.224, 0.225` appliqués dans cet ordre de canaux. `regions` : seuil `0.2` sur la carte, composantes connexes (8 voisins), 3000 au plus ; pour chacune, axe principal par analyse en composantes principales de ses pixels, rectangle tourné qui les contient ; rejet si la moyenne des probabilités de la composante est sous `0.45` ou si le petit côté fait moins de 3 pixels de carte ; agrandissement de chaque côté de `aire × 1.4 / périmètre` ; retour en pixels de l'image de page ; tri de haut en bas puis de gauche à droite.

- [ ] **Step 1 : tests qui échouent.** `ScanPdfTest` : `build` de 3 photos JPEG (fabriquées par `javax.imageio`) rend un PDF qui commence par `%PDF-1.4`, contient `/Count 3` et trois `/MediaBox`, la première page d'une photo 1500×2000 ayant `MediaBox [0 0 631.5 842]` ; 0 ou 11 photos lèvent `IllegalArgumentException("Une à dix pages sont attendues.")`. `TextDetectionTest` : `input` d'une image 2000×1414 rend `height = 1280`, `width = 896` et `data.size = 3 × 1280 × 896` ; un pixel blanc donne `(1 − 0.485) / 0.229` sur le premier canal ; `regions` sur une carte synthétique de deux bandes horizontales (probabilité 0.9) rend deux zones, la plus haute d'abord, d'angle nul à 0,01 près, plus grandes que les bandes ; une bande inclinée de 2° rend un angle de 2° à 0,3° près ; une bande de probabilité 0.3 n'est pas rendue ; une tache de 2 pixels n'est pas rendue.
- [ ] **Step 2 :** `./gradlew :core:test --tests '*ScanPdfTest' --tests '*TextDetectionTest'`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire `ScanPdf` (même écriture d'objets PDF que `CardPdf.build`, une page et un flux par photo), `Ocr.kt`, `TextDetection`.
- [ ] **Step 4 :** relancer. Attendu : PASS.
- [ ] **Step 5 : Commit** `feat(lecture): PDF d'une photo par page et détection des lignes de texte`.

### Task 3: Reconnaissance et lecture d'une page (`core`)

**Files:**
- Create: `core/…/TextRecognition.kt`
- Modify: `core/build.gradle.kts` (`testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/TextRecognitionTest.kt`, `PageReaderTest.kt`, `JvmOcrEngine.kt` (moteur de test), `TestPages.kt` (pages dessinées)

**Interfaces:**
- Consumes: `PageImage`, `OcrEngine`, `Recognized`, `TextRegion`, `TextDetection` (tâche 2) ; `ReadLine`, `Box`, `ReadDocument`, `DocumentReader` (plan 1).
- Produces:

```kotlin
object TextRecognition {
    const val HEIGHT = 48
    class Input(val data: FloatArray, val width: Int)
    /** null pour une zone plus haute que large de moitié (texte vertical). */
    fun input(image: PageImage, region: TextRegion): Input?
    /** Texte et confiance, ou null si rien n'est lu. [dictionary] : les lignes de dict.txt. */
    fun decode(recognized: Recognized, dictionary: List<String>): Pair<String, Double>?
}

object PageReader {
    /** Les lignes lues d'une page, numérotée [page] à partir de 1. [check] est appelé entre deux lignes et peut lever pour arrêter. */
    fun read(image: PageImage, page: Int, engine: OcrEngine, dictionary: List<String>, check: () -> Unit = {}): List<ReadLine>
    /** Vrai quand la page semble tournée d'un quart de tour : plus de la moitié des zones détectées sont plus hautes que larges. */
    fun sideways(regions: List<TextRegion>): Boolean
}
```

Valeurs fixées : `input` échantillonne le rectangle tourné (bilinéaire) à une hauteur de 48 et une largeur `48 × largeur / hauteur` bornée de 16 à 3200, complète à droite par des zéros jusqu'à 320, canaux B, G, R, valeur `(v / 255 − 0.5) / 0.5`. `decode` : pour chaque pas, la classe la plus probable ; les répétitions voisines sont fondues, la classe 0 (vide) retirée ; la classe `i` vaut `dictionary[i − 1]` et la classe `dictionary.size + 1` vaut l'espace ; confiance = moyenne des probabilités des caractères gardés ; texte réduit de ses espaces de bord, null s'il est vide. `PageReader.read` : `ReadLine(page, texte, boîte, confiance)` où la boîte est le rectangle droit qui contient la zone tournée, en fractions de la page, bornée à 0..1 ; une page `sideways` rend une liste vide.

`JvmOcrEngine` (test) ouvre `../app/src/main/assets/ocr/*.onnx` avec `ai.onnxruntime` ; s'ils manquent, le test échoue avec « Lancer scripts/ocr-models/fetch.sh » (pas d'`assumeTrue`). `TestPages` dessine avec `java.awt` (police logique `SansSerif`, 34 px pour une page de 1654×2339, texte noir sur blanc, rotation au choix) un bilan fictif : « LABORATOIRE DU PARC », « Prélèvement du 12/11/2026 », « Ferritine 318 µg/L 30 - 400 », « Hémoglobine 14,2 g/dL 13,0 - 17,0 », « CRP < 0,5 mg/L < 5,0 », chaque rangée en quatre colonnes séparées.

- [ ] **Step 1 : tests qui échouent.** `TextRecognitionTest` : `decode` de pas dont les classes gagnantes sont `[0, 5, 5, 0, 5, 7, last]` rend les caractères 5, 5, 7 du dictionnaire puis rien (espace de fin retiré) et la moyenne des trois probabilités ; tout à 0 rend null ; `input` d'une zone 480×48 rend `width = 480`, d'une zone 100×50 rend `width = 320` dont la partie droite est à 0, d'une zone 20×60 rend null. `PageReaderTest`, avec `JvmOcrEngine` : la page droite rend une ligne dont le texte contient `Ferritine`, une qui contient `318`, une qui contient `µg/L`, `14,2` et `g/dL` ; les boîtes de `Ferritine` et `318` se recouvrent en hauteur ; la confiance de `318` dépasse 0,90 ; la même page tournée de 2° rend les mêmes textes ; `DocumentReader.read` sur ces lignes rend `kind == LAB`, la date `2026-11-12` et un résultat Ferritine de valeur `318`, unité `µg/L`, bornes `30` et `400` ; la page tournée de 90° rend une liste vide ; `check` qui lève `CancellationException` au deuxième appel arrête la lecture avec cette exception.
- [ ] **Step 2 :** `./gradlew :core:test --tests '*TextRecognitionTest' --tests '*PageReaderTest'`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire `TextRecognition`, `PageReader`, `JvmOcrEngine`, `TestPages`. Les noms des entrées et la forme des sorties des modèles se lisent sur la session (`session.inputNames`, `outputInfo`) ; la sortie de reconnaissance est déjà une probabilité par classe (sinon appliquer un softmax dans le moteur).
- [ ] **Step 4 :** relancer. Attendu : PASS. Si un texte attendu n'est pas lu, chercher la cause dans la préparation de l'image (ordre des canaux, normalisation, taille) avant de toucher aux attentes : les attentes sont le contrat.
- [ ] **Step 5 : mesure sur le jeu du banc**, si Python, Pillow et la police Liberation sont disponibles : ajouter à `core/src/test` un `OcrBenchMain` (tâche Gradle `:core:ocrBench`, `JavaExec` sur le chemin de classes de test) qui lit `scripts/reading-bench/out/*` produits par `make_docs.py`, passe chaque image par `PageReader` (image réduite à un grand côté de 2000) et écrit `document`, `engine = "paddle"`, `engineVersion = "PP-OCRv6 small, ONNX Runtime 1.32.0, lecture de l'app"` dans les `.json` de `core/src/test/resources/reading/`. Relancer `ReadingBenchTest`, remplacer le tableau de `docs/lecture-banc.md`. Les seuils de la spécification s'appliquent alors (`labValuesMeetTheSpecWithTheTargetEngine`, `doubtStaysRareWithTheTargetEngine`). S'ils ne sont pas atteints : ne modifier ni les seuils ni les attentes, garder les `.json` Tesseract, écrire les chiffres obtenus dans `docs/lecture-banc.md` et le dire dans la PR ; la suite du plan continue.
- [ ] **Step 6 : Commit** `feat(lecture): lecture d'une page par PP-OCRv6, testée avec les vrais modèles`.

### Task 4: Marques et phrases de la fiche lue (`core`)

**Files:**
- Create: `core/…/ReadingForm.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ReadingFormTest.kt`

**Interfaces:**
- Consumes: `DocumentProposal`, `Proposed`, `Evidence`, `ReadKind`, `ReadRow`, `ResultInput`, `PrescriptionLine` (plan 1).
- Produces:

```kotlin
enum class ReadMark { READ, DOUBT }

/** Ce que la personne a fait de la proposition : les doutes levés par « C'est juste ». */
data class ReadReview(val confirmed: Set<String> = emptySet()) {
    fun confirm(evidence: Evidence) = copy(confirmed = confirmed + ReadingForm.key(evidence))
}

object ReadingForm {
    fun key(evidence: Evidence): String                    // page, extrait et boîte
    /** La marque d'un champ : null dès que sa valeur n'est plus celle qui a été lue. */
    fun <T> mark(proposed: Proposed<T>?, current: T, review: ReadReview): ReadMark?
    fun result(proposal: DocumentProposal, current: ResultInput): Proposed<ResultInput>?
    fun line(proposal: DocumentProposal, current: PrescriptionLine): Proposed<PrescriptionLine>?
    /** Dose et fréquence vides : « Posologie à compléter ». */
    fun incomplete(line: PrescriptionLine): Boolean
    fun kindLine(kind: ReadKind): String                   // « Lu comme un bilan », « Lu comme une ordonnance »
    fun summary(proposal: DocumentProposal, doubts: Int): String
    /** Noms des champs encore à vérifier, dans l'ordre de la fiche. */
    fun doubts(proposal: DocumentProposal, date: String, practitioner: String, results: List<ResultInput>, lines: List<PrescriptionLine>, review: ReadReview): List<String>
    fun pending(doubts: List<String>): String?
    fun unread(row: ReadRow): ResultInput                  // nom = texte de la rangée, le reste vide
    fun fileName(kind: ReadKind, date: String?, today: java.time.LocalDate): String
    fun sourceLine(name: String, pages: Int, photos: Boolean): String
}
```

Textes fixés : `summary` d'un bilan « 8 champs lus · 1 à vérifier », sans la seconde partie quand il n'y a pas de doute, « 1 champ lu » au singulier ; d'une ordonnance « 3 médicaments lus · 1 à compléter » (nombre de lignes `incomplete`), « 1 médicament lu ». `pending` : null sans doute ; « Il reste 1 champ à vérifier : Ferritine » ; « Il reste 3 champs à vérifier ». Noms de `doubts` : « Date », « Laboratoire » ou « Prescripteur », le nom de l'analyse, le nom du médicament. `fileName` : `bilan-2026-11-12.pdf`, `ordonnance-2026-11-12.pdf`, `document-2026-12-24.pdf` (date lue, sinon [today]). `sourceLine` : « bilan-labo.pdf · 2 pages », « Photo · 1 page ».

- [ ] **Step 1 : tests qui échouent** (`ReadingFormTest`, proposition fictive : date lue, laboratoire lu, Ferritine 318 douteuse, Hémoglobine 14,2 sûre) : `mark` rend `DOUBT` pour Ferritine, `READ` pour Hémoglobine ; Ferritine changée en 310 rend null ; remise à 318 rend `DOUBT` ; après `review.confirm`, `READ`, et encore `READ` après un aller-retour 310 puis 318 ; `result` retrouve la proposition d'un résultat égal et rend null pour un résultat ajouté à la main ; `doubts` rend `["Ferritine"]` puis `[]` après confirmation ou correction ; chaque texte fixé ci-dessus ; `incomplete(PrescriptionLine("Paracétamol 1 g", instructions = "selon douleurs"))` est vrai, faux avec une dose.
- [ ] **Step 2 :** `./gradlew :core:test --tests '*ReadingFormTest'`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire `ReadingForm.kt`.
- [ ] **Step 4 :** relancer. Attendu : PASS.
- [ ] **Step 5 : Commit** `feat(lecture): marques « Lu » et « À vérifier » calculées depuis la saisie`.

### Task 5: Moteur Android, rendu des pages et déroulé de la lecture (`app`)

**Files:**
- Create: `app/…/ocr/OnnxOcrEngine.kt`, `app/…/ocr/PdfPages.kt`
- Modify: `app/build.gradle.kts`, `app/…/CarnetViewModel.kt`, `app/…/MainActivity.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/DocumentScanTest.kt`, `app/src/test/java/fr/carnetsante/ScanStateTest.kt`

**Interfaces:**
- Consumes: `OcrEngine`, `PageImage`, `PageReader`, `ScanPdf`, `DocumentReader`, `ReadingForm`.
- Produces:

```kotlin
// ocr/OnnxOcrEngine.kt
class OnnxOcrEngine(context: Context) : OcrEngine            // sessions créées depuis les octets des assets, 4 fils, libérées par close()
object Ocr {
    /** arm64-v8a ou x86_64 parmi Build.SUPPORTED_ABIS, et les assets présents. */
    fun available(context: Context): Boolean
    fun dictionary(context: Context): List<String>
}
// ocr/PdfPages.kt : PDF ouvert en mémoire (Os.memfd_create puis PdfRenderer), sans fichier
class PdfPages(bytes: ByteArray) : AutoCloseable {
    val count: Int
    fun render(index: Int, longSide: Int = 2000): PageImage  // fond blanc
    fun crop(index: Int, box: Box, margin: Double, longSide: Int = 2000): android.graphics.Bitmap
}

// CarnetViewModel.kt
sealed interface Scan {
    val profileId: String
    data class Source(override val profileId: String) : Scan
    data class Camera(override val profileId: String, val shots: List<android.graphics.Bitmap> = emptyList()) : Scan
    data class Reading(override val profileId: String, val page: Int, val pages: Int) : Scan
}
enum class ReadOutcome { READ, UNREADABLE, TOO_LONG, STOPPED, UNAVAILABLE }
class ReadResult(val pdf: PendingPdf, val pages: Int, val photos: Boolean, val proposal: DocumentProposal?, val outcome: ReadOutcome)
// UiState : val scan: Scan? = null, val read: ReadResult? = null

fun openScan()                                   // démo : message(DemoLimits.IMPORT)
fun closeScan()
fun scanFromCamera(); fun addScanShot(bitmap: Bitmap); fun finishScanShots()
fun scanPhotos(uris: List<Uri>)                  // 1 à 10 images
fun stopReading()
fun closeRead()                                  // efface les octets, sauf si un brouillon gardé les tient
fun classRead()                                  // « Changer » : la lecture devient un classement à la main (outcome STOPPED, date et soignant gardés)
fun retakeRead()                                 // « Reprendre la photo » : efface et rouvre Scan.Camera

object ScanFlow { fun outcome(available: Boolean, pages: Int, kind: ReadKind?): ReadOutcome }   // pages == 0 : UNREADABLE
```

Déroulé : un PDF choisi (`pick("pdf")`), un PDF partagé par une autre app (`ACTION_SEND`) et les photos suivent le même chemin. Les contrôles d'aujourd'hui restent (25 Mo, `checkPdf`, PDF protégé : page d'erreur existante). Les photos deviennent un PDF par `ScanPdf.build` (JPEG par `Documents.jpeg(bitmap, card = false)`), nommé « Photo » tant qu'il n'est pas classé. Puis : `Ocr.available` faux donne `UNAVAILABLE` ; plus de 10 pages donne `TOO_LONG` ; sinon `Scan.Reading(page, pages)` et, sur `Dispatchers.Default`, pour chaque page `PdfPages.render` puis `PageReader.read` avec `check = { ensureActive() }`, enfin `DocumentReader.read(ReadDocument(pages, lignes), snapshot, profil, LocalDate.now())`. Un type `OTHER` donne `UNREADABLE` (la date et le soignant proposés sont gardés), sinon `READ`, et le PDF prend le nom `ReadingForm.fileName`. `stopReading` annule le travail et donne `STOPPED`. Le moteur est créé au début de la lecture et fermé à la fin, quelle qu'elle soit. `read` remplace `pendingPdf` pour ce chemin : `pendingPdf` reste le support de « Classer le document » (tâche 8), rempli depuis `read` quand `outcome != READ`. Au verrouillage : mêmes règles que `formPdfs` (gardé si `drafts.onLock()`, sinon octets remis à zéro) ; une lecture en cours est arrêtée et son PDF effacé.

Gradle : `implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")` ; les bibliothèques d'ONNX Runtime sont retirées pour `armeabi-v7a` et `x86` dans toutes les variantes et pour `x86_64` dans `release` (`androidComponents.onVariants { it.packaging.jniLibs.excludes.add("lib/<abi>/libonnxruntime*.so") }`) : SQLCipher garde toutes ses architectures. `packaging.jniLibs.useLegacyPackaging = true` (bibliothèques compressées dans l'APK).

- [ ] **Step 1 : tests qui échouent.** `ScanStateTest` (JVM, fonctions pures extraites du modèle de vue : `ScanFlow.outcome(available, pages, kind)`) : `(false, 2, null)` rend `UNAVAILABLE`, `(true, 11, null)` rend `TOO_LONG`, `(true, 2, OTHER)` rend `UNREADABLE`, `(true, 2, LAB)` rend `READ`, `(true, 0, null)` rend `UNREADABLE`. `DocumentScanTest` (appareil) : une page de bilan fictif dessinée sur un `Bitmap` 1414×2000 (`Canvas.drawText`, mêmes lignes que `TestPages`), passée par `Documents.jpeg`, `ScanPdf.build`, `PdfPages`, `OnnxOcrEngine`, `PageReader`, `DocumentReader` rend `kind == LAB` et un résultat Ferritine de valeur `318` et d'unité `µg/L` ; `PdfPages(bytes).count` vaut 1 et `render(0)` a un grand côté de 2000 ; aucun fichier n'apparaît dans `cacheDir` ni `filesDir` pendant le test ; un `check` qui lève arrête la lecture et `close()` du moteur ne lève pas. Un `Bitmap` de 8000×6000 passé par `Documents.jpeg` rend une photo dont le grand côté vaut 2000 ; `scanPhotos` de 11 images ne lit rien et affiche « 10 pages au plus. ».
- [ ] **Step 2 :** `./gradlew :app:testDebugUnitTest --tests '*ScanStateTest'` (ou job `build`). Attendu : échec de compilation.
- [ ] **Step 3 :** écrire `OnnxOcrEngine`, `PdfPages`, l'état et les fonctions du modèle de vue, le routage de `MainActivity` (`"scanphotos"` : sélecteur de photos multiple, jusqu'à 10).
- [ ] **Step 4 :** relancer ; `:app:compileDebugAndroidTestSources` passe. Attendu : PASS (le test d'appareil tourne dans le job `device`).
- [ ] **Step 5 : Commit** `feat(lecture): moteur ONNX Runtime, pages rendues en mémoire, déroulé de la lecture`.

### Task 6: « Scanner un document » : source, photo, lecture en cours

**Files:**
- Create: `app/…/ui/ScanViews.kt`
- Modify: `app/…/ui/AddSheet.kt`, `app/…/ui/CarnetApp.kt`, `app/…/ui/PaperCamera.kt` (rendre `CardPreview` et la prise de vue réutilisables avec un cadre de page)
- Test: `app/src/androidTest/java/fr/carnetsante/ScanViewsTest.kt`

**Interfaces:**
- Consumes: `Scan`, fonctions du modèle de vue (tâche 5), `rememberCameraAccess`, `CameraRefused`, `pickImageWay`.
- Produces: `@Composable fun ScanSourceSheet(profileName: String, onCamera: () -> Unit, onPhotos: () -> Unit, onPdf: () -> Unit, onDismiss: () -> Unit)`, `@Composable fun ScanCameraDialog(ui: UiState, vm: CarnetViewModel, onPickPhotos: () -> Unit)`, `@Composable fun ReadingDialog(scan: Scan.Reading, onStop: () -> Unit)`.

Libellés (planches) : feuille « Ajouter », la ligne « Importer un PDF » devient « Scanner un document » (la tuile « Document » de « Dans le carnet » y mène aussi) ; `ScannerSource` : titre « Scanner un document », texte « Pour {profil}. L'app lit les ordonnances et les bilans imprimés, puis ouvre la fiche déjà remplie. Vous vérifiez avant d'enregistrer. », lignes « Photographier le document » / « Une page après l'autre, jusqu'à 10 », « Choisir des photos » / « Des photos déjà dans le téléphone », « Choisir un PDF » / « Un document numérisé ou téléchargé », pied « La lecture se fait sur ce téléphone. Le document n'est envoyé nulle part. » ; `ScannerPhoto` : titre « Document · page 2 », consigne « Placez la page entière dans le cadre, bien à plat et sans ombre. », vignette « Page 1 faite », bouton « Terminer » ; cadre aux proportions A4 (largeur ÷ hauteur = 0,707), 88 % de la largeur, photo recadrée au cadre ; appareil refusé : `CameraRefused` avec « Choisir des photos du téléphone » ; `LectureEnCours` : « Lecture du document », « Page 1 sur 2 », « Encore quelques secondes », « Tout se passe sur ce téléphone. Rien n'est envoyé. », bouton « Arrêter et classer à la main ». Le retour système pendant la lecture fait la même chose que ce bouton.

- [ ] **Step 1 : tests qui échouent** (`ScanViewsTest`, Compose) : la feuille « Ajouter » montre « Scanner un document » et plus « Importer un PDF » ; `ScanSourceSheet` montre les trois lignes et appelle le bon rappel pour chacune ; `ReadingDialog(Scan.Reading("p", 1, 2))` montre « Page 1 sur 2 » et « Arrêter et classer à la main » appelle `onStop` ; la barre de progression annonce « Lecture du document, page 1 sur 2 » au lecteur d'écran.
- [ ] **Step 2 :** `./gradlew :app:compileDebugAndroidTestSources`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire les trois écrans d'après les planches (couleurs et formes du thème, comme `PaperSheet` et `PaperCameraDialog`) et les brancher dans `CarnetApp` sur `ui.scan`.
- [ ] **Step 4 :** relancer. Attendu : la compilation passe ; PASS dans le job `device`.
- [ ] **Step 5 : Commit** `feat(lecture): « Scanner un document », photo page par page et lecture en cours`.

### Task 7: La fiche s'ouvre remplie, avec ses marques et son extrait

**Files:**
- Create: `app/…/ui/ReadMarks.kt`
- Modify: `app/…/ui/Forms.kt`, `app/…/ui/RecordFields.kt`, `app/…/ui/PrescriptionLines.kt`, `app/…/ui/CarnetApp.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/ReadFormTest.kt`

**Interfaces:**
- Consumes: `ReadResult`, `ReadingForm`, `ReadReview`, `ReadMark`, `PdfPages.crop`, `DocumentReader.input`.
- Produces: `EntryForm(…, read: ReadSource? = null)` où `class ReadSource(val proposal: DocumentProposal, val sourceLine: String, val crop: suspend (Evidence) -> ImageBitmap?, val onChange: () -> Unit)` ; `ResultsEditor(…, mark: (ResultInput) -> ReadMark? = { null }, onMark: (ResultInput) -> Unit = {})` ; `PrescriptionLinesEditor(…, mark: (PrescriptionLine) -> ReadMark? = { null }, onMark: (PrescriptionLine) -> Unit = {})` ; dans `ReadMarks.kt` : `ReadPill(mark: ReadMark, onClick: () -> Unit)`, `ReadGlyphButton`, `ReadHeaderCard`, `EvidenceSheet`, `UnreadSheet`.

Comportement : quand `ui.read?.outcome == READ`, `CarnetApp` ouvre `VaultEntryForm(null, …, initialInput = DocumentReader.input(proposal), read = …)`, le PDF lu étant le premier de `formPdfs`. `EntryForm` prend désormais `initialInput.results` et `initialInput.lines` comme valeurs de départ (aujourd'hui seuls `prior` et les valeurs vides servent). `ReadReview` est un `rememberDraft`. D'après `SaisieBilanLu`, `ExtraitLu` et `SaisieOrdonnanceLue` :

- En tête, carte : `sourceLine`, puis « Lu comme un bilan · Changer » (`Changer` appelle `vm.classRead()`), puis `ReadingForm.summary`.
- Pastille « Lu » (sarcelle, glyphe de lecture) à droite du libellé de la date et du laboratoire ou prescripteur ; sur une ligne de résultat sûre, le glyphe seul avant l'étiquette « Normal » ; sur une ligne douteuse, pastille ambre « À vérifier » à la place de l'étiquette, et bord ambre sur la case de la valeur ; sur une ligne d'ordonnance, « Lu » à droite de « Ligne 1 » ou le glyphe sur la ligne repliée. Une marque disparaît dès que le champ ne vaut plus ce qui a été lu (`ReadingForm.mark`).
- Toucher une marque ouvre `EvidenceSheet` : nom du champ, pastille, phrase (doute : « L'app a lu **318**, sans en être sûre. Comparez avec le document. » ; sinon « Lu sur le document. »), l'extrait (`crop` de la boîte de l'`Evidence`, élargie d'une hauteur de ligne au-dessus et au-dessous et à toute la largeur de la page, la boîte entourée d'ambre ou de sarcelle ; quand `box` est nul, le texte de `quote` entre guillemets), « Page 1 », « Voir la page entière » (la page rendue, zoomable, en plein écran), puis pour un doute le champ « Valeur · µg/L » et les boutons « Corriger » (ferme la feuille et place le curseur dans le champ) et « C'est juste » (`review.confirm`, ferme).
- Ligne d'ordonnance `incomplete` repliée : « Posologie à compléter. Lu : « {consigne} » ».
- Carte « 3 lignes non rangées » sous les résultats quand `proposal.unread` n'est pas vide (« Texte lu que l'app n'a pas su classer : « {première rangée} »… ») ; elle ouvre `UnreadSheet` ; « Ajouter comme analyse » ajoute `ReadingForm.unread(row)` aux résultats, nom ouvert en saisie, et retire la rangée de la feuille.
- Bas de fiche : au-dessus de « Enregistrer », `ReadingForm.pending` en ambre quand il n'est pas nul. « Enregistrer » avec des doutes ouvre une fois la confirmation « Enregistrer sans vérifier ? » (« Vérifier » ferme et fait défiler jusqu'au premier champ douteux ; « Enregistrer » enregistre).
- Fermer la fiche sans enregistrer suit le comportement des formulaires (confirmation d'abandon existante) puis `vm.closeRead()` : rien n'est gardé, le document non plus.

- [ ] **Step 1 : tests qui échouent** (`ReadFormTest`, Compose, proposition fictive construite à la main, `crop` qui rend null) : la fiche montre « Nouveau bilan », « Lu comme un bilan », « 4 champs lus · 1 à vérifier », la valeur `318`, « À vérifier », « Il reste 1 champ à vérifier : Ferritine » ; taper `310` dans la valeur retire « À vérifier » et la phrase du bas ; toucher « À vérifier » puis « C'est juste » les retire aussi et laisse `318` ; « Enregistrer » avec un doute montre « Enregistrer sans vérifier ? », sans doute appelle `onSave` avec les quatre résultats ; une ordonnance fictive montre « 2 médicaments lus · 1 à compléter » et « Posologie à compléter. Lu : « selon douleurs » » ; « Ajouter comme analyse » ajoute une ligne de résultat nommée comme la rangée.
- [ ] **Step 2 :** `./gradlew :app:compileDebugAndroidTestSources`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire `ReadMarks.kt` et les modifications des formulaires. Les formulaires ouverts sans lecture ne changent pas (paramètres par défaut) : `EntryFormTest`, `ResultsEditorTest` et `PrescriptionFormTest` passent sans modification.
- [ ] **Step 4 :** relancer. Attendu : la compilation passe ; PASS dans le job `device`.
- [ ] **Step 5 : Commit** `feat(lecture): la fiche s'ouvre remplie, chaque champ lu montre son extrait (règle 61)`.

### Task 8: « Classer le document » redessiné et les lectures sans fiche

**Files:**
- Modify: `app/…/ui/ExchangeDialogs.kt` (`PdfImportDialog`), `app/…/ui/CarnetApp.kt`, `app/…/CarnetViewModel.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/ClassDocumentTest.kt`

**Interfaces:**
- Consumes: `ReadResult`, `ReadOutcome`, `ReadingForm.sourceLine`.
- Produces: `PdfImportDialog(pdf, busy, profileName, onDismiss, onSave, read: ReadResult? = null, onRetake: (() -> Unit)? = null)`.

D'après `LectureEchec` : titre « Classer le document » ; bandeau selon `outcome` (`UNREADABLE` : « Je n'ai pas pu lire ce document » / « Il est peut-être manuscrit, flou ou d'un autre genre. Il est gardé : classez-le à la main, ou reprenez la photo. », la fin « , ou reprenez la photo » et le bouton « Reprendre la photo » seulement pour des photos ; `TOO_LONG` et `UNAVAILABLE` : textes du tableau « Textes ajoutés » ; `STOPPED` : pas de bandeau) ; carte du document (`sourceLine` avec la date du jour pour une photo, « Photo du 23 déc. 2026 · 1 page », et « Rangé dans le coffre chiffré ») ; « Type de document » en tuiles illustrées (Document, Ordonnance, Bilan, Examen, Consultation, composant des tuiles de formulaire, règle 41) à la place des boutons radio ; « Titre », « Date du document », « Soignant ou laboratoire (facultatif) », bouton « Ajouter au carnet ». La date et le soignant proposés par la lecture remplissent leurs champs. La phrase « L'extraction automatique du contenu n'est pas encore disponible. » disparaît.

- [ ] **Step 1 : tests qui échouent** (`ClassDocumentTest`) : pour `UNREADABLE` avec photos, le bandeau, « Reprendre la photo » (appelle `onRetake`) et les cinq tuiles sont montrés ; pour un PDF, pas de « Reprendre la photo » ni de « reprenez la photo » ; pour `STOPPED`, pas de bandeau ; pour `TOO_LONG` de 14 pages, « Il a 14 pages et la lecture s'arrête à 10. » ; la date proposée `2026-11-12` remplit « Date du document » ; « Ajouter au carnet » sans titre montre « Indiquez un titre et une date. » ; avec un titre, `onSave` reçoit la catégorie de la tuile choisie.
- [ ] **Step 2 :** `./gradlew :app:compileDebugAndroidTestSources`. Attendu : échec de compilation.
- [ ] **Step 3 :** écrire. `vm.savePdf` et `vm.discardImport` effacent aussi `read`.
- [ ] **Step 4 :** relancer. Attendu : la compilation passe ; PASS dans le job `device`.
- [ ] **Step 5 : Commit** `feat(lecture): « Classer le document » en tuiles, avec la raison quand la lecture n'a rien donné`.

### Task 9: Poids de l'APK, documentation, copie de la maquette

**Files:**
- Modify: `README.md`, `docs/DEVICE-VALIDATION.md`, `docs/lecture-banc.md`, `docs/design/` (copie de la maquette), `THIRD-PARTY` ou fichier de licences existant s'il y en a un

- [ ] **Step 1 : poids.** Lire dans le job de la PR la taille de `app-debug.apk`, et construire localement ou estimer `release` (arm64 seul). Attendu d'après les fichiers : APK actuel 18 Mo, bibliothèque ONNX Runtime arm64 13,7 Mo compressée (36,3 Mo sinon), modèles 31 Mo, soit environ 62 Mo. Écrire le chiffre mesuré dans la PR. La spécification visait moins de 60 Mo : si le chiffre dépasse, ne rien retirer, le signaler en tête de « Risques et points d'attention » (la décision revient au mainteneur : accepter, ou passer au modèle « tiny » après mesure sur le banc).
- [ ] **Step 2 :** README (la lecture, ce qui reste sur le téléphone, licences des modèles et d'ONNX Runtime) ; `docs/DEVICE-VALIDATION.md`, section « Lecture des documents (décembre 2026) » : photographier un bilan imprimé puis une ordonnance imprimée, choisir un PDF numérisé de 2 pages, partager un PDF depuis une autre app ; vérifier la durée par page (moins de 5 secondes), les marques, l'extrait, « C'est juste », l'arrêt en cours de lecture, le verrouillage pendant la lecture, un document manuscrit (« Je n'ai pas pu lire ce document »), le mode avion (la lecture marche).
- [ ] **Step 3 :** mettre à jour `docs/design` depuis la maquette (version qui porte les planches de lecture), comme le demande AGENTS.md.
- [ ] **Step 4 :** `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestSources` (ou job `build`). Attendu : succès.
- [ ] **Step 5 : Commit** `docs(lecture): validation sur téléphone, poids de l'APK, copie de la maquette`.

---

## Ce que ce plan ne décide pas

- Les seuils du banc avec PP-OCRv6 ne sont pas encore mesurés (le banc du plan 1 a tourné avec Tesseract). La tâche 3 les mesure avec la lecture même de l'app ; un seuil manqué se rapporte, il ne se contourne pas.
- Le poids final de l'APK (tâche 9).
- La durée par page sur le Galaxy S24+ : elle se mesure sur le téléphone du mainteneur.
