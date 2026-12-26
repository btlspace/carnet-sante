# Banc d'essai de la lecture des documents

Mesures du 24 décembre 2026 sur le jeu de documents fictifs (`core/src/test/resources/reading/`,
fabriqué par `scripts/reading-bench/`, voir son [README](../scripts/reading-bench/README.md)).
Le banc : `ReadingBenchTest` (`./gradlew :core:test --tests 'fr.carnetsante.core.ReadingBenchTest' -i`).

Le texte du jeu est lu par **la lecture de l'app elle-même** : `PageReader` (`core`), avec les modèles
**PP-OCRv6 small** livrés dans l'APK (`app/src/main/assets/ocr/`) exécutés par ONNX Runtime 1.32.0
pour la JVM, chaque image réduite à un grand côté de 2000 pixels comme les pages rendues par l'app :

```bash
python3 -I scripts/reading-bench/make_docs.py   # images dans scripts/reading-bench/out/, truthText et expected dans les .json
./gradlew :core:ocrBench                         # lecture de chaque image, écrit engine, engineVersion et document dans les .json
./gradlew :core:test --tests 'fr.carnetsante.core.ReadingBenchTest' -i
```

**Tous les seuils de la spécification sont atteints**, y compris les deux qui ne valent que pour le
moteur visé (`engine` = `paddle`, `labValuesMeetTheSpecWithTheTargetEngine`,
`doubtStaysRareWithTheTargetEngine`) : valeurs de bilan justes 100,0 % (≥ 95 %), part « à vérifier »
4,1 % (≤ 15 %), aucune proposition fausse sans « à vérifier ».

## Jeu

20 fichiers : 5 bilans (une colonne, deux colonnes, colonne « Antériorités », références entre
parenthèses, deux pages) et 5 ordonnances (une ligne par médicament, posologie sur la ligne
suivante, liste numérotée, renouvellement, vétérinaire), chacun en `scan` (200 points par pouce,
léger bruit, rotation de 0,5°) et en `photo` (perspective légère, ombre, rotation de 2°).

## Mesures

Moteur : PP-OCRv6 small, ONNX Runtime 1.32.0, lecture de l'app
Fichiers : 20 (scan 10, photo 10) ; résultats attendus 96, proposés 96 ; lignes d'ordonnance attendues 34 ; champs proposés 170, dont 7 « à vérifier ».

| Mesure | scan | photo | ensemble | seuil |
| --- | --- | --- | --- | --- |
| Valeurs de bilan justes (`valuesRight`) | 100,0 % | 100,0 % | 100,0 % | ≥ 95 % |
| Valeurs fausses sans « à vérifier » (`wrongUnflagged`) | 0 | 0 | 0 | 0 |
| Part « à vérifier » (`doubtShare`) | 5,9 % | 2,4 % | 4,1 % | ≤ 15 % |
| Médicaments justes (`medicationsRight`) | 100,0 % | 100,0 % | 100,0 % | ≥ 80 % |
| Posologies entières justes (`posologyRight`) | 100,0 % | 100,0 % | 100,0 % | mesurée |
| Caractères justes de l'OCR (`charAccuracy`) | 99,9 % | 99,7 % | 99,8 % | ≥ 97 % |
| Dates justes (information) | 10/10 | 10/10 | 20/20 | — |
| Soignants justes (information) | 10/10 | 10/10 | 20/20 | — |

Seuils du moteur visé (PP-OCRv6, `engine` = `paddle`) :

- Valeurs de bilan justes ≥ 95 % : 100,0 %, atteint (PP-OCRv6, 20 fichiers)
- Part « à vérifier » ≤ 15 % : 4,1 %, atteint (PP-OCRv6, 20 fichiers)

Définitions (`ReadingBenchTest`) : `valuesRight` = résultats proposés dont nom, valeur et unité
sont attendus ÷ résultats proposés ; `wrongUnflagged` = propositions fausses sans « à vérifier » :
résultat dont la valeur, l'unité ou les bornes de référence diffèrent de l'attendu (ou sans attendu
de ce nom), et ligne d'ordonnance dont le médicament, la dose, la fréquence ou la durée diffèrent
de la ligne attendue (ou sans ligne attendue) ; `doubtShare` = champs « à vérifier » ÷ champs
proposés (date, soignant, résultats, lignes) ; `medicationsRight` et `posologyRight` = lignes
justes ÷ lignes attendues (nom seul, puis nom, dose, fréquence et durée) ; `charAccuracy` =
1 − distance d'édition entre le texte lu et le texte imprimé, ÷ longueur du texte imprimé, moyenne
par fichier. Le texte lu est celui des rangées après regroupement (`ReadingLayout.rows`, rangées
jointes) : `charAccuracy` mesure donc l'OCR et le regroupement ensemble, pas l'OCR seul.

**Temps de lecture** (processeur de l'environnement de mesure, Intel Xeon 2,3 GHz, 4 cœurs, ONNX
Runtime pour la JVM, réglages par défaut) : 807 ms par page en moyenne sur les 22 pages du jeu (de
489 à 1258 ms selon le nombre de lignes), 530 ms pour la page de bilan de `PageReaderTest` réduite
à 1414 × 2000. La mesure qui compte (moins de 5 secondes par page) se fait sur le Galaxy S24+.

**Liste des médicaments.** `core/src/main/resources/medicaments-fr.txt` est une liste de secours
de 35 noms : la base publique des médicaments (BDPM) n'était pas joignable depuis l'environnement
où le banc a été construit. Elle contient les médicaments du jeu : « médicaments justes » mesure
donc le rapprochement des noms lus avec cette liste, pas avec la BDPM entière (des milliers
de spécialités, où les noms proches sont bien plus nombreux). Pour la remplacer, sur la machine du
mainteneur, télécharger `CIS_bdpm.txt` depuis la BDPM puis :

```bash
python3 -I scripts/reading-bench/bdpm_names.py CIS_bdpm.txt AAAA-MM-JJ > core/src/main/resources/medicaments-fr.txt
```

(`AAAA-MM-JJ` : date de mise à jour de la base téléchargée), et relancer le banc.

### Par fichier

| Fichier | type | résultats justes / proposés / attendus | médicaments justes / attendus | posologies justes | à vérifier / proposés | caractères justes |
| --- | --- | --- | --- | --- | --- | --- |
| bilan-a-photo | LAB | 9 / 9 / 9 | 0 / 0 | 0 | 0 / 11 | 99,5 % |
| bilan-a-scan | LAB | 9 / 9 / 9 | 0 / 0 | 0 | 1 / 11 | 99,8 % |
| bilan-b-photo | LAB | 10 / 10 / 10 | 0 / 0 | 0 | 0 / 12 | 99,6 % |
| bilan-b-scan | LAB | 10 / 10 / 10 | 0 / 0 | 0 | 0 / 12 | 99,6 % |
| bilan-c-photo | LAB | 6 / 6 / 6 | 0 / 0 | 0 | 0 / 8 | 99,4 % |
| bilan-c-scan | LAB | 6 / 6 / 6 | 0 / 0 | 0 | 0 / 8 | 99,6 % |
| bilan-d-photo | LAB | 7 / 7 / 7 | 0 / 0 | 0 | 0 / 9 | 100,0 % |
| bilan-d-scan | LAB | 7 / 7 / 7 | 0 / 0 | 0 | 0 / 9 | 100,0 % |
| bilan-e-photo | LAB | 16 / 16 / 16 | 0 / 0 | 0 | 0 / 18 | 99,5 % |
| bilan-e-scan | LAB | 16 / 16 / 16 | 0 / 0 | 0 | 2 / 18 | 99,8 % |
| ordo-a-photo | PRESCRIPTION | 0 / 0 / 0 | 4 / 4 | 4 | 0 / 6 | 99,8 % |
| ordo-a-scan | PRESCRIPTION | 0 / 0 / 0 | 4 / 4 | 4 | 0 / 6 | 100,0 % |
| ordo-b-photo | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 0 / 5 | 99,4 % |
| ordo-b-scan | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 0 / 5 | 100,0 % |
| ordo-c-photo | PRESCRIPTION | 0 / 0 / 0 | 4 / 4 | 4 | 0 / 6 | 100,0 % |
| ordo-c-scan | PRESCRIPTION | 0 / 0 / 0 | 4 / 4 | 4 | 0 / 6 | 100,0 % |
| ordo-d-photo | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 0 / 5 | 99,7 % |
| ordo-d-scan | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 0 / 5 | 100,0 % |
| ordo-e-photo | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 2 / 5 | 100,0 % |
| ordo-e-scan | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 2 / 5 | 100,0 % |

### Rangées non rangées (`unread`) les plus fréquentes

- 6 × « Biologie médicale Née le 03/04/1985 » (bilan-a-photo, bilan-a-scan, bilan-c-photo, bilan-c-scan, bilan-e-photo, bilan-e-scan)
- 2 × « 12 rue des Tilleuls, 00000 Ville-Fictive » (bilan-c-photo, bilan-c-scan)
- 2 × « 12 rue des Tilleuls, 00000 Ville-Fictive Dossier n° 000123 » (bilan-a-photo, bilan-a-scan)
- 2 × « 12 rue des Tilleuls, 00000 Ville-Fictive Prélevé le 30/10/2026 » (bilan-e-photo, bilan-e-scan)
- 2 × « Biologie médicale - 4 avenue des Peupliers, 00000 Ville-Fictive » (bilan-b-photo, bilan-b-scan)
- 2 × « Biologie médicale - 7 chemin des Vignes, 00000 Ville-Fictive » (bilan-d-photo, bilan-d-scan)
- 2 × « Compte rendu validé le 13/11/2026 » (bilan-a-photo, bilan-a-scan)
- 2 × « Date de prélèvement : 21/09/2026 » (bilan-d-photo, bilan-d-scan)
- 2 × « Laboratoire du Parc - Mme Léa Fictive Page 2/2 » (bilan-e-photo, bilan-e-scan)
- 2 × « M. Hugo Fictif né le 14/02/1979 » (bilan-d-photo, bilan-d-scan)
- 2 × « Patient : M. Hugo Fictif Né le 14/02/1979 » (bilan-b-photo, bilan-b-scan)
- 2 × « Prélevé le 18/11/2026 » (bilan-c-photo, bilan-c-scan)
- 2 × « Prélèvement du 05/10/2026 Édité le 06/10/2026 » (bilan-b-photo, bilan-b-scan)
- 2 × « Suite des résultats page 2 Page 1/2 » (bilan-e-photo, bilan-e-scan)
- 2 × « Tél. 01 00 00 00 00 Prélevé le 12/11/2026 à 08h15 » (bilan-a-photo, bilan-a-scan)

Les seules rangées mises de côté sont des rangées d'en-tête qui portent un chiffre (adresse, date de
naissance, date de prélèvement, numéro de page) : la date et le laboratoire sont lus à part
(20 dates et 20 soignants justes). Aucune rangée de résultat n'est perdue.

## Ce qui reste « à vérifier »

Les 7 champs à vérifier (sur 170) sont :

- 4 lignes de l'ordonnance de vétérinaire (`ordo-e`, scan et photo) : « Vermitab » et
  « Dermacalm », médicaments inventés, absents de la liste des noms ; le nom est juste, la ligne
  est marquée parce qu'il n'est pas reconnu ;
- 3 résultats dont une cellule est lue avec une confiance sous le plancher de 0,90, valeur
  pourtant juste : « fL » 0,88 (`bilan-a-scan`), « 3,5 - 5,1 » 0,89 et « 5 - 36 » 0,87
  (`bilan-e-scan`).

**Risque, mesuré.** PP-OCRv6 donne des confiances bien plus hautes que Tesseract : 3 lignes lues
sur 660 seulement passent sous 0,90. Le plancher de confiance ne marque donc presque plus rien, et
« aucune valeur fausse sans marque » repose sur les règles (virgule perdue, unité confondue, dosage
perdu). Sur ce jeu imprimé, PP-OCRv6 ne fait aucune erreur de valeur, ce qui ne met pas ces règles
à l'épreuve : sur de vraies photos, `wrongUnflagged` reste la mesure à surveiller.

## Mesure précédente, avec Tesseract

Avant que les modèles PP-OCRv6 ne soient disponibles, le jeu avait été lu par **Tesseract 5.3.4**
(langue `fra`, `--psm 6`, `scripts/reading-bench/ocr.py --engine tesseract`), moteur de
remplacement. Mêmes règles, même jeu, mêmes attentes :

| Mesure | Tesseract 5.3.4 | PP-OCRv6 small (lecture de l'app) | seuil |
| --- | --- | --- | --- |
| Valeurs de bilan justes (`valuesRight`) | 83,7 % | 100,0 % | ≥ 95 % |
| Valeurs fausses sans « à vérifier » (`wrongUnflagged`) | 0 | 0 | 0 |
| Part « à vérifier » (`doubtShare`) | 59,6 % | 4,1 % | ≤ 15 % |
| Médicaments justes (`medicationsRight`) | 94,1 % | 100,0 % | ≥ 80 % |
| Posologies entières justes (`posologyRight`) | 94,1 % | 100,0 % | mesurée |
| Caractères justes de l'OCR (`charAccuracy`) | 98,8 % | 99,8 % | ≥ 97 % |

Les erreurs de Tesseract tombaient sur les virgules (« 1,2 » lu « 12 »), les unités (« µmol/L »
lu « pmol/L ») et les noms courts (« HbAïc ») ; ses confiances sous 0,90 sur des mots courts
justes (« g/dL » 0,85, « G/L » 0,52) faisaient l'essentiel des doutes. PP-OCRv6 ne fait aucune de
ces erreurs sur ce jeu.

## Règles corrigées pendant le banc

Corrigées pendant la mesure avec Tesseract, et gardées :

- Rangées (`ReadingLayout`) : une page inclinée au-delà de la pente tolérée (la photo de biais
  atteint 3 % de la hauteur sur la largeur) est redressée avant le regroupement ; sans cela les
  valeurs glissaient d'une rangée. Deux lignes empilées ne forment jamais une rangée.
- Bilan (`LabReading`) : une unité de l'analyse lue avec ses barres confondues (« GIL », « UVL »,
  « TL », « mUIL ») est reprise, toujours « à vérifier ».
- Ordonnance (`PrescriptionReading`) : « 100 ug » est le dosage « 100 µg ».
- Ordonnance : un chiffre juste après le nom d'un médicament, non pris comme dosage
  (« LEVOTHYROX 75 pig » pour « 75 µg »), et une posologie qui porte des chiffres sans dose comprise
  rendent la ligne « à vérifier ».
- Bilan : une valeur entière face à des bornes toutes décimales, au-dessus du haut ou sous le
  dixième du bas (« Potassium 41 mmol/L 3,5 - 5,0 », « CRP 12 mg/L < 5,0 »), est « à vérifier » :
  virgule perdue, même quand la confiance est haute.
- En-tête (`ReadingHeader`) : une rangée qui finit sur un mot de naissance (« Date de naissance »,
  « Née le », « DDN : ») fait de la première date de la rangée suivante une date de naissance,
  jamais proposée.

Aucune règle n'a changé pour la mesure avec PP-OCRv6.

## Conclusion

1. **OCR** : la lecture de l'app (PP-OCRv6 small) lit 99,8 % des caractères justes (scan 99,9 %,
   photo 99,7 %).
2. **Règles** : valeurs justes 100,0 % (≥ 95 %), part « à vérifier » 4,1 % (≤ 15 %), médicaments
   justes 100,0 % (≥ 80 %, contre la liste de secours de 35 noms, pas la BDPM entière), aucune
   proposition fausse sans « à vérifier » : tous les seuils de la spécification sont atteints.
3. **Posologies** : toutes les posologies du jeu sont comprises ; le gain d'au moins 15 points
   attendu de l'IA du plan 3 ne peut pas s'y montrer. Le plan 3 aura besoin de documents plus
   difficiles (écriture proche du manuscrit, vraies photos).

## Lecture avancée (posologies difficiles)

Mesure du 26 décembre 2026, plan 3 (`docs/superpowers/plans/2026-12-25-lecture-avancee.md`, tâche 2).
Le jeu : `core/src/test/resources/posology/difficiles.json`, lignes fictives difficiles (paliers, « si
besoin » et maximum par jour, fourchettes, abréviations, nombres en lettres, moments multiples avec
consigne, QSP et renouvellement, formes non orales, médicaments vétérinaires inventés). Chaque ligne
est lue comme une rangée « médicament : posologie » par les règles (`PrescriptionReading`), puis, si
les règles l'ont laissée sans posologie, par la réponse enregistrée du modèle passée par les
garde-fous (`AdvancedReading.accept`). Le banc : `PosologyBenchTest`.

```bash
python3 -I scripts/reading-bench/llm.py --model chemin/Qwen3.5-2B-Q4_K_M.gguf   # réponses du modèle, écrites dans difficiles.json
./gradlew :core:test --tests 'fr.carnetsante.core.PosologyBenchTest' -i
```

Modèle : Qwen3.5-2B, Q4_K_M (`Qwen3.5-2B-Q4_K_M.gguf`, SHA-256 `aaf42c8b…699223`), llama-cpp-python
0.3.38, `temperature = 0`, `n_ctx = 1024`, 4 fils, sortie contrainte par `schema.json`, consigne
`consigne.txt` (les deux dans `core/src/main/resources/lecture-avancee/`). Le message envoyé est la
rangée seule.

Lignes : 51, dont 10 à paliers (à ne pas compléter) ; 41 lignes jugées.

| Mesure | Valeur |
| --- | --- |
| Posologies justes, règles seules | 20 sur 41 (48,8 %) |
| Posologies justes, avec la lecture avancée | 28 sur 41 (68,3 %) |
| Gain | 19,5 points (seuil ≥ 15) |
| Lignes envoyées au modèle | 19 |
| Réponses jetées par les garde-fous | 11 |
| Réponses acceptées | 8, dont 0 fausses (0,0 %, seuil ≤ 10 %) |
| Lignes à paliers complétées | 0 (doit valoir 0) |
| Secondes par ligne (ordinateur, 4 cœurs) | 6,9 |

Posologies fausses des règles seules (information) :

- « Fictiprazole 20 mg : 1 gél le mat. à jeun x 28 j » : dose « 1 gélule », fréquence «  », durée « 28 jours », renouvellements 0


Un champ est jugé juste quand ses mots, sans ordre, sont ceux d'une des écritures attendues, une
fois les abréviations développées (`cp`, `gél`, `j`, `sem`, `x`, `mat.`) et les mots vides retirés
(« le », « par », « pendant »…) : « 1 cp » vaut « 1 comprimé », « 3 /j » ne vaut pas « 3 fois par
jour ». Une ligne est juste quand la dose, la fréquence, la durée et les renouvellements le sont.
Les lignes à paliers ne sont pas jugées : elles ne doivent pas être complétées.

**Une correction des garde-fous**, permise par le plan : la première mesure donnait 5 réponses
acceptées et fausses sur 16 (31 %), dont 4 rangeaient une limite (« maximum 8 par jour », « 3 par
jour au plus », « sans dépasser 6 », « max 6 cp/j ») dans la fréquence ou la durée, et une un délai
(« dans 3 mois ») dans la durée. Comme les règles, `accept` jette désormais une réponse dont la
fréquence porte « maximum », « max », « au plus », « plus de », « dépasser », « jusqu'à » ou
« dans », ou dont la durée porte l'un d'eux (sauf « jusqu'à »). Ni le jeu, ni les attentes, ni les
seuils, ni la consigne n'ont changé. Seuils du plan : gain ≥ 15 points, aucune ligne à paliers
complétée, au plus 10 % de réponses acceptées fausses : **tous atteints**.

Limites : 41 lignes jugées, écrites et jugées par l'agent qui a codé le plan ; les secondes sont
celles d'un processeur d'ordinateur, la mesure qui compte (moins de 30 secondes par ordonnance) se
fait sur le Galaxy S24+.

**Garde-fous ajoutés après relecture** (les réponses du modèle n'ont pas changé) : chaque nombre doit
se lire dans le texte avec son mot, en chiffres, en lettres ou en fraction (« ½ »), hors des limites
(« maximum 8 cp par jour » ne justifie pas une dose de 8) ; une fourchette (« 1 à 2 ») reste entière ; deux quantités
différentes (« 1 cp le matin et 2 cp le soir ») ne sont jamais fondues en une dose ; une limite du texte
garde la consigne des règles, comme un mot du texte que la réponse laisse de côté (« à jeun ») ; une durée écrite (« pendant 5 jours ») ne laisse pas la case durée vide ; à l'inverse, chaque nombre
du texte (hors nom du médicament, dosage, limites, renouvellements, « dans 3 mois » et minutes)
doit se retrouver dans la dose, la fréquence ou la durée avec son mot (« 6 heures » ne tient pas
par « 6 jours »), ce qui garde aussi les intervalles ; les renouvellements se lisent après
« renouveler » ; une ligne qui interdit ou arrête une prise (« ne pas prendre », « arrêter ») n'est
pas envoyée ; une condition du texte (« si douleurs ») une exception de jours (« sauf le dimanche »,
« un jour sur deux ») un moment de prise (« matin », « soir », « coucher ») ou une part (« et demi ») doit rester dans la dose ou la fréquence,
que le traitement reprend telles quelles (la durée y devient une date de fin) ; un nombre de
renouvellements écrit n'est jamais remis à zéro ; une durée en lettres est réécrite en chiffres. La mesure est passée de
26,8 à 19,5 points : trois bonnes réponses sont désormais jetées. Elles laissaient la condition
dans la consigne, ou venaient de la ligne « ne pas arrêter brutalement », que les règles tiennent
aussi pour un arrêt.
