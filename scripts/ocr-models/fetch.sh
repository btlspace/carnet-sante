#!/usr/bin/env bash
# Télécharge les modèles PP-OCRv6 small (PaddlePaddle, Apache 2.0), vérifie leurs empreintes
# et écrit app/src/main/assets/ocr/{det.onnx,rec.onnx,dict.txt}. Voir README.md.
set -euo pipefail

if ! python3 -I -c 'import yaml' 2>/dev/null; then
  echo "PyYAML manque : installez-le pour le Python 3 du système ou d'un venv actif (python3 -m pip install pyyaml), puis relancez." >&2
  exit 1
fi

HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$HERE/../../app/src/main/assets/ocr"
HF=https://huggingface.co/PaddlePaddle

DET_REV=5994b4f1a827310b6d38f6b13716af6381847be0
REC_REV=3d2d345e6a299891174f1397a72cdd81331359c7
# Le dépôt ONNX de la reconnaissance n'a pas d'inference.yml : il vient du dépôt Paddle du même modèle.
REC_YML_REV=bd619643acac4b9650c040234da8d944476ee3f1

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# Hugging Face répond parfois 429 : quelques nouvelles tentatives espacées.
fetch() { curl --fail --location --silent --show-error --retry 3 --retry-delay 5 --output "$WORK/$1" "$2"; }

fetch det.onnx "$HF/PP-OCRv6_small_det_onnx/resolve/$DET_REV/inference.onnx"
fetch det.yml "$HF/PP-OCRv6_small_det_onnx/resolve/$DET_REV/inference.yml"
fetch rec.onnx "$HF/PP-OCRv6_small_rec_onnx/resolve/$REC_REV/inference.onnx"
fetch rec.yml "$HF/PP-OCRv6_small_rec/resolve/$REC_YML_REV/inference.yml"

(cd "$WORK" && sha256sum --check --strict) <<'SUMS'
d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e  det.onnx
193f435274bf9f0b5f71a929bbfbcf148282df7e633b34e7c373e8f44741b516  det.yml
5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634  rec.onnx
ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1  rec.yml
SUMS

python3 -I "$HERE/dict.py" "$WORK/rec.yml" "$WORK/dict.txt"

mkdir -p "$OUT"
# Copie sous un nom temporaire dans le dossier de sortie, puis renommage : un fichier livré est entier ou absent.
for f in det.onnx rec.onnx dict.txt; do
  cp "$WORK/$f" "$OUT/.$f.tmp"
  mv -f "$OUT/.$f.tmp" "$OUT/$f"
done
printf 'Modèles écrits dans %s\n' "$OUT"
