# Modèles de lecture des documents

`fetch.sh` télécharge les modèles PP-OCRv6 small de PaddlePaddle (licence Apache 2.0), vérifie leurs empreintes SHA-256 et écrit dans `app/src/main/assets/ocr/` :

| Fichier | Source |
| --- | --- |
| `det.onnx` | `PaddlePaddle/PP-OCRv6_small_det_onnx`, `inference.onnx` |
| `rec.onnx` | `PaddlePaddle/PP-OCRv6_small_rec_onnx`, `inference.onnx` |
| `dict.txt` | `PostProcess.character_dict` de `inference.yml` de `PaddlePaddle/PP-OCRv6_small_rec`, écrit par `dict.py` |

Les fichiers sont versionnés tels quels dans le dépôt (sans Git LFS) ; l'avis de licence est `app/src/main/assets/ocr/NOTICE.txt`.

Le dépôt ONNX de la reconnaissance ne publie pas d'`inference.yml` : le dictionnaire vient du dépôt Paddle du même modèle (`PP-OCRv6_small_rec`), dont la sortie a 18 710 classes, soit le blanc, les 18 708 entrées du dictionnaire et l'espace. L'`inference.yml` de la détection est téléchargé et vérifié pour relever ses réglages, mais n'est pas livré.

Prérequis : `curl`, `sha256sum`, Python 3 et PyYAML. Le script lance Python en mode isolé (`python3 -I`), qui ignore `PYTHONPATH` et le dossier des paquets de l'utilisateur (`pip install --user`) : PyYAML doit être installé pour le Python du système (paquet `python3-yaml`) ou dans un venv actif. Le script le vérifie avant de télécharger.

```sh
scripts/ocr-models/fetch.sh
```

Attendu : une ligne « OK » par fichier téléchargé, puis le nombre d'entrées du dictionnaire (18 708). Une empreinte différente arrête le script sans rien écrire.

## Réglages relevés dans `inference.yml`

Ils correspondent à ceux du code (`core/…/TextDetection.kt`, `TextRecognition.kt`) :

- détection : image BGR, normalisation ImageNet (moyenne 0,485 / 0,456 / 0,406, écart type 0,229 / 0,224 / 0,225, appliqués aux plans dans l'ordre B, G, R comme PaddleOCR) ; `DBPostProcess` avec `thresh` 0,2, `box_thresh` 0,45, `unclip_ratio` 1,4, `max_candidates` 3000 ;
- reconnaissance : image BGR, `image_shape` [3, 48, 320], `CTCLabelDecode`. Le fichier ne donne pas la normalisation de la reconnaissance : le code applique celle de PaddleOCR, (v / 255 − 0,5) / 0,5.

La sortie de `rec.onnx` (`fetch_name_0`, [N, T, 18710]) est déjà une probabilité : la somme sur les classes vaut 1 à chaque pas.

Le dictionnaire a une entrée qui n'est qu'un blanc : ligne 1749, l'espace idéographique U+3000. `dict.py` refuse une entrée vide ou contenant un saut de ligne, pour que la ligne i de `dict.txt` reste l'entrée i.

## Mettre à jour un modèle

1. Dans `fetch.sh`, changer la révision (`DET_REV`, `REC_REV` ou `REC_YML_REV`) et l'empreinte du fichier correspondant, relevée sur le fichier téléchargé et comparée à celle de la page Hugging Face.
2. Relancer `scripts/ocr-models/fetch.sh`, puis relever à nouveau les réglages de `inference.yml` et corriger le code s'ils changent.
3. Mettre à jour les révisions et empreintes de `app/src/main/assets/ocr/NOTICE.txt`.
4. Relancer les tests de `core`, dont `PageReaderTest` qui lit des pages avec les vrais modèles, et le banc de lecture de l'app, `./gradlew :core:ocrBench` (voir `scripts/reading-bench/README.md`), qui réécrit les `.json` du banc relus par `ReadingBenchTest`.
