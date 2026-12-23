# Lecture des ordonnances et bilans : conception

23 décembre 2026

## En bref

Quand une ordonnance ou un bilan entre dans le carnet en photo ou en PDF numérisé, l’app lit le document sur le téléphone et ouvre la fiche déjà remplie. Tu vérifies, tu corriges, tu enregistres.

- **La lecture est intégrée à l’app** et marche dès l’installation, sans téléchargement. Elle lit le texte imprimé, puis des règles remplissent les champs.
- **Une IA locale est proposée en option** pour compléter les ordonnances que les règles lisent mal. Son modèle (environ 1 Go) n’est téléchargé qu’après un accord explicite, sur un écran qui dit quoi, d’où et combien.
- **Rien ne sort du téléphone** : ni le document, ni le texte lu, ni les champs.
- **Rien n’est enregistré sans toi** : chaque champ proposé est marqué comme tel et montre l’extrait du document d’où il vient.

Décisions du mainteneur du 23 décembre 2026 : les documents visés sont les ordonnances et les bilans, en photo ou en PDF numérisé ; l’approche retenue est « lecture intégrée + IA en option » ; un modèle peut être téléchargé, avec le consentement explicite de l’utilisateur. Tout le reste de ce document est une proposition à valider.

## Pourquoi et jusqu’où

Aujourd’hui l’import ne prend qu’un PDF et tout se tape à la main : type, titre, date, soignant, puis chaque résultat ou chaque médicament. L’écran d’import le dit lui-même : « L’extraction automatique du contenu n’est pas encore disponible. » Le but est de ne plus recopier.

**Objectifs**

- Un bilan imprimé : la date, le laboratoire et les lignes de résultats (analyse, valeur, unité, valeurs de référence) arrivent remplis.
- Une ordonnance imprimée : la date, le prescripteur et les médicaments arrivent remplis, avec la posologie quand elle est lisible.
- Le document entre aussi par une photo prise dans l’app, pas seulement par un PDF.
- Le document original reste joint à la fiche, comme aujourd’hui.

**Hors périmètre de cette première version**

- Les ordonnances manuscrites. Aucun moteur de cette taille ne les lit correctement ; l’app le dit et ouvre la fiche vide avec le document joint.
- Les comptes rendus en texte libre (consultation, imagerie) : ils sont classés comme aujourd’hui, avec seulement la date et le soignant proposés.
- Le choix automatique du profil d’après le nom lu sur le document.
- Gemini Nano : absent du Galaxy S24, et fermé.

**Ce qui serait un échec, même si ça « marche »**

- Une valeur de bilan fausse enregistrée parce qu’elle avait l’air sûre.
- Une posologie inventée par le modèle et acceptée sans que l’extrait du document soit visible.
- Un téléchargement lancé sans accord clair, ou un octet de document envoyé sur le réseau.
- Un import devenu plus lent ou plus pénible qu’avant quand la lecture échoue.

## Ce que tu verras

Les esquisses ci-dessous décrivent le comportement. L’apparence sera dessinée dans la maquette « Maquette Carnet santé », qui fait foi, avant tout code.

### 1. Faire entrer le document

Dans la feuille « Ajouter », la ligne « Importer un PDF » devient « Scanner un document ». Elle propose les trois mêmes sources que les cartes et papiers du profil : appareil photo, photos du téléphone, PDF. Un document compte jusqu’à 10 pages. Un PDF partagé depuis une autre app suit le même chemin. Une photo est rangée en PDF dans le coffre, comme les papiers. L’appareil photo montre un cadre de page pour bien viser ; l’app redresse ensuite la page seule (rotation, légère inclinaison). Il n’y a pas de détection automatique des bords dans cette version.

### 2. La lecture

```
  Lecture du document
  Page 1 sur 2
  ▓▓▓▓▓▓▓▓░░░░░░░░
  Tout se passe sur ce téléphone.
                        [ Annuler ]
```

Quelques secondes par page. « Annuler » ouvre l’écran « Classer le document » d’aujourd’hui, document joint : on ne perd jamais le document.

### 3. La fiche déjà remplie

L’app devine le type (ordonnance, bilan, autre document) et ouvre **le formulaire habituel de ce type**, rempli. Il n’y a pas de nouvel écran de validation à apprendre : enregistrer la fiche, c’est valider.

```
  ←  Nouveau bilan                 Enregistrer
  ┌──────────────────────────────────────────┐
  │ [vignette]  bilan-labo.pdf · 2 pages      │
  │ Lu comme un bilan · Changer               │
  │ 14 champs proposés · 2 à vérifier         │
  └──────────────────────────────────────────┘
  Date            12 déc. 2026        ◆ proposé
  Laboratoire     Labo du Parc        ◆ proposé

  Résultats
  Hémoglobine     13,8  g/dL   13,0 – 17,0   ◆
  Glycémie à jeun 1,02  g/L    0,70 – 1,10   ◆
  Ferritine       ▲ 3?8 µg/L   30 – 400   à vérifier

  3 lignes non reconnues            Afficher
```

- **◆ proposé** : le champ vient de la lecture. Le toucher montre l’extrait du document, agrandi, à l’endroit où il a été lu. Dès que tu modifies le champ, la marque disparaît.
- **À vérifier** : la lecture doute (caractère incertain, unité inattendue, valeur hors de toute plage plausible). Toucher le champ montre l’extrait avec deux gestes : « C’est juste », qui lève le doute, ou corriger. Ces champs sont comptés en haut, et l’enregistrement demande une seule confirmation tant qu’il en reste.
- **Lignes non reconnues** : le texte lu que l’app n’a pas su ranger. On peut en faire une ligne de résultat d’un geste, ou l’ignorer.
- En haut, une ligne dit « Lu comme un bilan · Changer ». « Changer » propose Ordonnance, Bilan ou Autre document et rouvre le bon formulaire en gardant ce qui est commun (date, soignant, document). « Autre document » mène à l’écran « Classer le document » d’aujourd’hui, avec la date et le soignant proposés.

Pour une ordonnance, chaque médicament lu devient une ligne de l’ordonnance, avec sa posologie si elle a été comprise ; sinon la ligne porte le nom seul et le texte lu en clair, à compléter.

### 4. Quand la lecture ne donne rien

Photo floue, manuscrit, document d’un autre genre : un bandeau dit « Je n’ai pas pu lire ce document » et l’écran « Classer le document » s’ouvre, document joint, comme aujourd’hui. Pour une photo, « Reprendre la photo » est proposé.

### 5. L’IA en option

Elle se trouve dans Réglages, sous le nom « Lecture avancée des ordonnances », désactivée par défaut. L’app la propose aussi une fois, discrètement, la première fois qu’une ordonnance laisse des posologies vides.

```
  Lecture avancée des ordonnances

  Un modèle d'IA installé sur ce téléphone complète
  les posologies que la lecture simple ne comprend pas.

  • À télécharger : 1,1 Go, une seule fois
  • Depuis : huggingface.co (hébergeur du modèle)
  • Ce site verra l'adresse de ce téléphone,
    rien de ton carnet
  • Tes documents ne quittent jamais le téléphone
  • Supprimable à tout moment dans Réglages

  [x] En Wi-Fi uniquement

  [ Télécharger et activer ]      [ Pas maintenant ]
```

Le téléchargement montre sa progression, reprend après une coupure et peut être annulé. Une fois activée, la lecture avancée ajoute une étape « Analyse de l’ordonnance » de 10 à 30 secondes, annulable. Les champs qu’elle remplit portent la même marque « proposé » et le même extrait.

## Approches envisagées

Le mainteneur a choisi la première le 23 décembre 2026.

| Approche | Ce que ça donne | Ce que ça coûte | Verdict |
| --- | --- | --- | --- |
| **Lecture intégrée + IA en option** | Marche dès l’installation. Bilans et ordonnances simples lus par OCR et règles. Un modèle de texte d’environ 1 Go, téléchargé sur accord, complète les posologies. | APK d’environ 50 Mo au lieu de 18. Deux moteurs à maintenir. | **Retenue** |
| Lecture intégrée seule | Même socle, aucun téléchargement. | Sur une ordonnance, la posologie reste souvent à taper. | Écartée : c’est la première étape de l’approche retenue, pas une fin. |
| Tout par un modèle qui voit l’image | Un seul moteur, une chance sur le manuscrit. | Rien ne marche sans télécharger 2,6 Go ; 30 s à 1 min par page ; un chiffre de bilan peut être inventé sans qu’on puisse le recouper avec un texte lu. | Écartée |

Deux autres pistes ont été écartées plus tôt : Gemini Nano (absent du Galaxy S24, service Google fermé) et ML Kit (fermé). Tesseract reste un repli si l’OCR retenu déçoit sur le français.

## Comment ça marche

La lecture est une chaîne de quatre étapes, chacune utile seule. Elle remplit l’emplacement déjà réservé dans le code (`LocalDocumentExtractor`, `ExtractionProposal` dans `core/Model.kt`).

1. **Obtenir des images.** Une photo est redressée et recadrée. Un PDF est rendu page par page par le lecteur PDF d’Android. Dans cette version, toute page passe par l’OCR, même si le PDF contient déjà du texte : les documents visés sont des numérisations, dont le texte incrusté est souvent médiocre, et un seul chemin garde les mêmes garde-fous partout.
2. **Lire le texte (OCR).** PP-OCRv6 « small » de PaddleOCR, exécuté par ONNX Runtime, livré dans l’APK. Il rend des lignes de texte avec leur position sur la page et un score de confiance.
3. **Ranger dans les champs par des règles.** Pas de modèle ici : c’est du code déterministe, testable, qui ne peut pas inventer un chiffre.
4. **Compléter par l’IA, si elle est activée.** Uniquement pour les lignes d’ordonnance que les règles n’ont pas comprises.

### L’OCR

PP-OCRv6 (juin 2026, licence Apache 2.0) remplace le PP-OCRv5 de l’étude du 2 décembre. Un seul modèle couvre 50 langues dont 46 en alphabet latin. À vitesse égale, le niveau « small » lit mieux que l’ancien modèle mobile : sur le banc de PaddleOCR, son score global de reconnaissance est de 81,3 contre 73,7. Sur l’anglais imprimé il atteint 93,3 ; sur l’anglais manuscrit il tombe à 61,1, d’où l’exclusion du manuscrit. PaddleOCR ne publie pas de chiffre propre au français : l’étape 0 le mesure.

Le prétraitement (redressement, découpe des lignes) s’écrit en Kotlin, sans OpenCV, pour ne pas alourdir l’APK. Les bibliothèques natives de lecture sont livrées pour arm64 dans la version publiée ; les versions de test y ajoutent x86\_64 pour l’émulateur de la CI. Sur un téléphone d’une autre architecture, la lecture est absente et l’import se fait comme aujourd’hui.

### Les règles

- **Type de document** : mots repères (« ordonnance », « prescription », numéro RPPS d’un côté ; « laboratoire », « biologie », « prélèvement », colonnes de valeurs de l’autre).
- **Date** : date du prélèvement ou de la prescription, reconnue par son libellé ; à défaut, la date la plus plausible, marquée « à vérifier ».
- **Soignant et laboratoire** : rapprochés du répertoire de l’app (`core/Directory.kt`), qui tolère déjà la casse, les accents et « Dr ». Un inconnu est proposé comme nouveau nom, jamais créé d’office dans le répertoire.
- **Lignes de bilan** : le nom de l’analyse est rapproché du vocabulaire de l’app (`core/Vocabulary.kt`, codes LOINC, à enrichir de synonymes usuels des laboratoires français) ; valeur, unité et valeurs de référence sont lues sur la même ligne grâce aux positions. Une unité qui ne correspond pas à l’analyse met la ligne « à vérifier ».
- **Lignes d’ordonnance** : le nom du médicament est rapproché du répertoire de l’utilisateur, puis d’une liste des noms de médicaments français tirée de la Base de données publique des médicaments (licence ouverte, à citer avec sa date). Les posologies de forme courante (« 1 comprimé matin et soir pendant 7 jours ») sont comprises par une petite grammaire.

### L’IA en option

- **Moteur** : llama.cpp (licence MIT), intégré par une bibliothèque Kotlin existante ou une liaison JNI directe.
- **Modèle** : un modèle de texte de 1 à 2 milliards de paramètres sous licence libre, d’environ 1 Go. Le banc d’essai de l’étape 0 départage les candidats (Qwen3.5-0.8B, Qwen3.5-2B ; Gemma 4 E2B comme référence haute). Un seul modèle est proposé dans l’app, épinglé par son empreinte. L’option n’est offerte que sur un téléphone d’au moins 6 Go de mémoire vive.
- **Ce qu’on lui demande** : pour chaque ligne d’ordonnance non comprise, rendre un objet JSON au schéma imposé (médicament, dose, fréquence, durée, et l’extrait exact dont il tire chaque élément). La sortie est contrainte par le schéma : elle ne peut pas être autre chose qu’un JSON valide.
- **Ce qu’on ne lui demande jamais** : les valeurs de bilan, et tout ce que les règles ont déjà rempli.

### Le téléchargement du modèle

- Il ne commence qu’après un appui sur « Télécharger et activer » sur l’écran de consentement. Aucun téléchargement automatique, aucune mise à jour silencieuse : une nouvelle version du modèle repasse par le même écran.
- La requête ne porte aucune donnée du carnet, aucun identifiant, aucun cookie. Elle utilise le client réseau déjà présent pour le partage.
- Wi-Fi uniquement par défaut, reprise après coupure, vérification de l’espace libre avant de commencer.
- L’empreinte SHA-256 du fichier est vérifiée contre celle inscrite dans l’app. Un fichier qui ne correspond pas est supprimé.
- Le modèle est rangé dans le stockage privé de l’app, hors du coffre, hors des sauvegardes et hors du partage. Réglages affiche sa taille et permet de le supprimer.
- En secours, Réglages permet aussi d’indiquer un fichier de modèle déjà téléchargé, vérifié par la même empreinte.

Le README promet aujourd’hui que « le réseau ne sert qu’à joindre le stockage que vous choisissez ». Cette phrase sera complétée : « et, si vous l’acceptez, à télécharger une fois le modèle de lecture avancée ».

## Confidentialité et garde-fous

- **Tout se passe dans l’app.** Aucune permission nouvelle : l’appareil photo et le réseau sont déjà déclarés. Le seul échange réseau ajouté est le téléchargement du modèle, sur accord.
- **Rien ne traîne.** Images de page, texte lu et réponse du modèle restent en mémoire et sont effacés après usage, comme le sont déjà les octets du PDF. Rien dans les journaux, aucun fichier temporaire en clair.
- **Une proposition sans preuve n’est pas montrée.** Chaque champ proposé porte l’extrait dont il vient. Pour l’IA, l’extrait cité doit se retrouver tel quel dans le texte lu ; sinon la proposition est jetée.
- **Les chiffres viennent du document.** Une valeur de bilan est toujours une suite de caractères lue par l’OCR, jamais une sortie de modèle de langage.
- **Le doute se voit.** Un caractère incertain dans une valeur, une unité inattendue ou une valeur implausible mettent le champ « à vérifier », et l’enregistrement le rappelle.
- **Rien n’est enregistré seul.** La fiche n’existe qu’après « Enregistrer ». Quitter le formulaire ne crée rien, hors le brouillon habituel.
- **Le mode démo** ne change pas : l’import y reste refusé, donc ni lecture ni téléchargement.

## Étapes et mesures

| Étape | Contenu | Ce que le mainteneur reçoit |
| --- | --- | --- |
| 0. Banc d’essai | Une vingtaine de documents fictifs réalistes (bilans de plusieurs laboratoires, ordonnances imprimées ; PDF numérisé et photo). Mesure de l’OCR sur le français, des règles, et de deux ou trois modèles. Sur ordinateur : les règles sont déjà les vraies, écrites en Kotlin dans le module \`core\`, et nourries par le texte que l’OCR produit sur ordinateur. Seuils : sous 97 % de caractères justes en français imprimé, Tesseract est essayé en comparaison ; l’IA n’est gardée que si elle ajoute au moins 15 points de posologies justes par rapport aux règles seules. | Un tableau de résultats, et le choix du modèle d’IA. |
| 1. Maquette | Les écrans de ce document dessinés dans la maquette : entrée « Scanner un document », lecture, fiche remplie avec ses marques, échec de lecture, consentement et téléchargement, réglage. | Les planches à valider avant tout code. |
| 2. Lecture intégrée | Photo et PDF en entrée, OCR, règles, fiche remplie. Sans IA. | Une version installable, à essayer sur de vrais documents. |
| 3. IA en option | Consentement, téléchargement, analyse des ordonnances, garde-fous. | La même version, avec le réglage en plus. |
| 4. Bilan | Garder, ajuster ou retirer l’IA selon les mesures sur le téléphone. | Une décision. |

Les étapes 2 et 3 sont codées par un fil Opus, chacune dans sa PR.

**Mesures de réussite**, sur le jeu de documents fictifs et sur le Galaxy S24+ :

- Bilans imprimés : au moins 95 % des valeurs proposées sont justes, et aucune valeur fausse n’est présentée sans la marque « à vérifier », avec au plus 15 % des champs proposés marqués « à vérifier ».
- Ordonnances imprimées : au moins 80 % des médicaments sont proposés avec le bon nom ; avec l’IA, au moins 80 % avec la bonne posologie.
- Moins de 5 secondes par page pour la lecture, moins de 30 secondes pour l’analyse d’une ordonnance par l’IA.
- Aucun plantage par manque de mémoire ; le modèle est libéré dès l’analyse finie.
- L’APK publié reste sous 60 Mo.

**Tests.** Les règles se testent sur des textes d’OCR enregistrés, sans téléphone. Le jeu de documents est fictif et vit dans le dépôt : aucun vrai document n’y entre. La lecture de bout en bout et le téléchargement (serveur simulé, coupure, mauvaise empreinte) se testent sur l’émulateur de la CI. Les vrais documents du mainteneur ne servent que sur son téléphone.

## Mes choix à vérifier

Ce sont mes propositions, pas des décisions du mainteneur. Chacune peut être changée d’un mot.

1. **Pas d’écran de validation séparé** : la lecture remplit le formulaire habituel, avec une marque « proposé » par champ. Raison : rien de nouveau à apprendre, et la saisie récemment refaite sert aussi à corriger.
2. **L’OCR est dans l’APK** (environ 50 Mo au lieu de 18) plutôt que téléchargé. Raison : la lecture doit marcher dès l’installation et sans réseau.
3. **Le modèle vient de Hugging Face**, l’hébergeur d’origine, plutôt que d’une copie dans les releases GitHub du projet. Raison : pas de fichier de 1 Go à republier ; en échange, un tiers de plus voit l’adresse du téléphone pendant le téléchargement.
4. **Un seul modèle proposé**, choisi par le banc d’essai, pas une liste où choisir.
5. **Wi-Fi uniquement par défaut** pour le téléchargement.
6. **L’IA ne sert qu’aux ordonnances.** Les bilans restent aux règles.
7. **Une liste des noms de médicaments français est embarquée** (Base de données publique des médicaments), mise à jour à chaque version de l’app.
8. **Le nom « Lecture avancée des ordonnances »** pour le réglage, plutôt qu’un nom qui dit « IA ».
9. **L’app propose l’option une seule fois** après une ordonnance mal comprise, puis n’insiste plus.
10. Choix ajoutés après la relecture d’un relecteur qui s’est mis à la place du développeur :
    1. **« Scanner un document » remplace « Importer un PDF »** : une seule entrée pour faire entrer un document.
    2. **Toute page passe par l’OCR**, même un PDF qui contient du texte.
    3. **Pas de détection automatique des bords d’une photo** : un cadre de visée et un redressement simple.
    4. **10 pages au plus** par document.
    5. **« C’est juste »** lève un doute sans rien retaper, et au plus 15 % de champs peuvent être marqués « à vérifier ».
    6. **Le mode démo reste sans import.**
    7. **L’IA n’est offerte qu’à partir de 6 Go de mémoire vive.**
    8. **Seuils du banc d’essai** : 97 % de caractères justes pour l’OCR, 15 points de gain pour garder l’IA.

## Ce qui reste au fil de code

- Le choix entre une bibliothèque Kotlin pour llama.cpp (Llamatik, licence MIT) et une liaison JNI directe.
- La conversion ou la source des fichiers ONNX de PP-OCRv6 small, et la mesure du poids réel ajouté à l’APK.
- La liste de synonymes d’analyses et la grammaire des posologies, à faire grandir avec le jeu de documents.
- La spécification est à copier dans `docs/superpowers/specs/` avec la première PR, comme les autres.

## Sources

Consultées le 23 décembre 2026.

- [PP-OCRv6, présentation et bancs](https://www.paddleocr.ai/v3.7.0/en/version3.x/algorithm/PP-OCRv6/PP-OCRv6.html) et [PaddleOCR, page d’accueil](https://www.paddleocr.ai/latest/en/index.html)
- [ML Kit GenAI, appareils pris en charge](https://developers.google.com/ml-kit/genai)
- [Petits modèles de langage, décembre 2026](https://gpuwerk.com/blog/best-small-language-models/)
- [Llamatik](https://github.com/llamatik/Llamatik/wiki)
- [Base de données publique des médicaments, téléchargement et licence](https://base-donnees-publique.medicaments.gouv.fr/telechargement)
- Étude du 2 décembre 2026, dans les fichiers du projet (`ocr-ia-locale/`)
