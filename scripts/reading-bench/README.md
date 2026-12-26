# Banc de lecture des documents

Jeu de documents fictifs et lecture par OCR pour le banc d'essai des règles de lecture
(`core/src/test/kotlin/fr/carnetsante/core/ReadingBenchTest.kt`, résultats dans
[`docs/lecture-banc.md`](../../docs/lecture-banc.md)).

Tout est fictif : laboratoires, soignants, patients, numéros (RPPS 10000000001), adresses
(code postal 00000) et valeurs. Les médicaments viennent de `core/src/main/resources/medicaments-fr.txt`
ou sont inventés (« Vermitab », « Dermacalm » sur l'ordonnance de vétérinaire).

## Le jeu

10 mises en page, chacune en `scan` et en `photo`, soit 20 fichiers :

| Document | Mise en page |
| --- | --- |
| `bilan-a` | bilan sur une colonne |
| `bilan-b` | bilan sur deux colonnes |
| `bilan-c` | bilan avec colonne « Antériorités » |
| `bilan-d` | valeurs de référence entre parenthèses |
| `bilan-e` | bilan sur deux pages |
| `ordo-a` | une ligne par médicament |
| `ordo-b` | posologie sur la ligne suivante |
| `ordo-c` | liste numérotée |
| `ordo-d` | avec renouvellement |
| `ordo-e` | ordonnance de vétérinaire |

- `scan` : page A4 dessinée à 200 points par pouce, léger bruit, rotation de 0,5° (PNG).
- `photo` : même page, perspective légère, ombre en dégradé, rotation de 2°, fond autour de la feuille (JPEG).

Les images ne sont pas versionnées (`out/` est ignoré) : `make_docs.py` les refait à l'identique
(graine fixe). Les `.json` de `core/src/test/resources/reading/` sont versionnés ; chacun porte
`name`, `source`, `images`, `truthText` (le texte imprimé, rangée par rangée), `expected`
(type, date, soignant, résultats ou lignes d'ordonnance attendus), puis, écrits par `./gradlew :core:ocrBench` (ou `ocr.py`),
`engine`, `engineVersion` et `document` (le texte lu : segments, boîtes en fractions de page,
confiance de 0 à 1).

## Commandes

Python 3.10 ou plus récent, avec Pillow et NumPy, et la police Liberation Sans (paquet `fonts-liberation`) :

```bash
python3 -I scripts/reading-bench/make_docs.py                      # images dans scripts/reading-bench/out/, truthText et expected dans les .json
./gradlew :core:ocrBench                                           # lecture de l'app : PageReader et les modèles PP-OCRv6 de l'APK
```

Pour comparer, deux lectures hors de l'app (Python) restent possibles :

```bash
python3 -I scripts/reading-bench/ocr.py --engine paddle            # PaddleOCR 3.8.0, PP-OCRv6 small
python3 -I scripts/reading-bench/ocr.py --engine tesseract         # moteur de remplacement : Tesseract 5, français
```

puis le banc : `./gradlew :core:test --tests 'fr.carnetsante.core.ReadingBenchTest' -i`
(le tableau s'affiche dans la sortie de `printTheReport`).

`make_docs.py` réécrit les `.json` sans leur lecture : relancer `:core:ocrBench` (ou `ocr.py`) ensuite.

## Moteurs et versions

| Moteur | Version | Installation | Réglages |
| --- | --- | --- | --- |
| `paddle` (`:core:ocrBench`) | PP-OCRv6 small, ONNX Runtime 1.32.0, lecture de l'app | modèles de `app/src/main/assets/ocr/` (`scripts/ocr-models/fetch.sh`) | `OcrBenchMain` : image réduite à un grand côté de 2000 pixels, puis `PageReader` comme dans l'app ; une zone détectée = un segment ; confiance = moyenne des probabilités des caractères |
| `paddle` | PaddleOCR 3.8.0, `PP-OCRv6_small_det` + `PP-OCRv6_small_rec` | `pip install paddleocr==3.8.0` et PaddlePaddle 3 (voir la documentation de PaddleOCR) ; les modèles se téléchargent au premier lancement | détection et reconnaissance seulement (ni orientation, ni redressement) ; une ligne détectée = un segment ; confiance = score de reconnaissance |
| `tesseract` | Tesseract 5.3.4 (leptonica 1.82.0), langue `fra` | paquets `tesseract-ocr` et `tesseract-ocr-fra` | `--psm 6`, sortie TSV ; mots regroupés par bloc, paragraphe et ligne, puis coupés en segments là où l'espace entre deux mots dépasse 1,5 hauteur de ligne ; confiance = moyenne des confiances des mots ÷ 100 |

Les `.json` versionnés sont lus par `:core:ocrBench`, la lecture de l'app (PP-OCRv6 small) ; la
mesure précédente, avec Tesseract 5.3.4, est rappelée dans `docs/lecture-banc.md`.

`bdpm_names.py` (même dossier) produit la liste des noms de médicaments ; voir son en-tête.

## Lecture avancée

`llm.py` donne au modèle de la lecture avancée (Qwen3.5-2B, Q4_K_M, épinglé par son empreinte) chaque
ligne de `core/src/test/resources/posology/difficiles.json`, sous la consigne et le schéma de l'app, et y
écrit sa réponse brute (`answer`), le modèle et la durée. Le jugement est fait par `PosologyBenchTest`
(résultats dans `docs/lecture-banc.md`, section « Lecture avancée »).

```bash
pip install llama-cpp-python
python3 -I scripts/reading-bench/llm.py --model chemin/Qwen3.5-2B-Q4_K_M.gguf   # sans --model : téléchargé dans out/ puis vérifié
./gradlew :core:test --tests 'fr.carnetsante.core.PosologyBenchTest' -i
```
