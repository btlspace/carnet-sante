#!/usr/bin/env python3
"""Lit les images du banc et écrit le texte lu (champ document) dans chaque .json du jeu.

Usage :
  python3 -I scripts/reading-bench/ocr.py --engine paddle     [--images DOSSIER] [--json core/src/test/resources/reading]
  python3 -I scripts/reading-bench/ocr.py --engine tesseract  [--images DOSSIER] [--json core/src/test/resources/reading]

- paddle : PaddleOCR 3.x, PP-OCRv6 small (PP-OCRv6_small_det + PP-OCRv6_small_rec), détection et reconnaissance
  seulement (ni redressement, ni orientation). Une ligne détectée devient une ReadLine ; sa confiance est le score
  de reconnaissance (0 à 1).
- tesseract : Tesseract 5 en français (CLI `tesseract`, sortie TSV, --psm 6 : un bloc de texte uniforme, le meilleur des modes 3, 4, 6 et 11 sur ce jeu). Les mots sont regroupés en lignes
  par leurs numéros de bloc, de paragraphe et de ligne, puis une ligne est coupée là où l'espace entre deux mots
  dépasse 1,5 fois la hauteur de la ligne (une cellule de tableau, comme le ferait un détecteur de lignes).
  Confiance d'un segment : moyenne des confiances de ses mots ÷ 100.

Les boîtes sont en fractions de la largeur et de la hauteur de l'image (0 à 1, origine en haut à gauche). Chaque
.json reçoit engine et engineVersion. Les images viennent de make_docs.py (champ images du .json).
"""
import argparse
import csv
import io
import json
import os
import subprocess
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
GAP = 1.5           # coupure d'une ligne Tesseract : espace entre mots, en hauteurs de ligne
TESSERACT_PSM = "6"


def box(left, top, right, bottom, width, height):
    clamp = lambda v: round(min(1.0, max(0.0, v)), 5)
    return {"left": clamp(left / width), "top": clamp(top / height), "right": clamp(right / width), "bottom": clamp(bottom / height)}


# ---- PaddleOCR ----

class Paddle:
    DET, REC = "PP-OCRv6_small_det", "PP-OCRv6_small_rec"

    def __init__(self):
        import paddleocr  # noqa: import tardif, seulement pour ce moteur
        self.version = f"PaddleOCR {paddleocr.__version__}, {self.DET} + {self.REC}"
        self.ocr = paddleocr.PaddleOCR(
            text_detection_model_name=self.DET, text_recognition_model_name=self.REC,
            use_doc_orientation_classify=False, use_doc_unwarping=False, use_textline_orientation=False,
        )

    def read(self, path, page):
        width, height = Image.open(path).size
        lines = []
        for res in self.ocr.predict(path):
            for text, score, poly in zip(res["rec_texts"], res["rec_scores"], res["rec_polys"]):
                if not text.strip():
                    continue
                xs = [float(p[0]) for p in poly]; ys = [float(p[1]) for p in poly]
                lines.append({"page": page, "text": text.strip(), "box": box(min(xs), min(ys), max(xs), max(ys), width, height),
                              "confidence": round(float(score), 4)})
        return lines


# ---- Tesseract ----

class Tesseract:
    def __init__(self):
        out = subprocess.run(["tesseract", "--version"], capture_output=True, text=True, check=True)
        first = (out.stdout or out.stderr).splitlines()[0].strip()   # « tesseract 5.3.4 »
        self.version = f"{first[:1].upper()}{first[1:]}, fra, --psm {TESSERACT_PSM}"

    def read(self, path, page):
        width, height = Image.open(path).size
        out = subprocess.run(["tesseract", path, "stdout", "-l", "fra", "--psm", TESSERACT_PSM, "tsv"],
                             capture_output=True, text=True, check=True).stdout
        groups = {}
        for row in csv.DictReader(io.StringIO(out), delimiter="\t", quoting=csv.QUOTE_NONE):
            if row["level"] != "5" or not (row.get("text") or "").strip() or float(row["conf"]) < 0:
                continue
            key = (int(row["block_num"]), int(row["par_num"]), int(row["line_num"]))
            l, t, w, h = (int(row[k]) for k in ("left", "top", "width", "height"))
            groups.setdefault(key, []).append((l, t, l + w, t + h, row["text"].strip(), float(row["conf"]) / 100))
        lines = []
        for key in sorted(groups):
            words = sorted(groups[key])
            height_px = sorted(w[3] - w[1] for w in words)[len(words) // 2]
            segment = [words[0]]
            for w in words[1:]:
                if w[0] - segment[-1][2] > GAP * height_px:
                    lines.append(self.line(segment, page, width, height)); segment = []
                segment.append(w)
            lines.append(self.line(segment, page, width, height))
        return lines

    @staticmethod
    def line(words, page, width, height):
        return {"page": page, "text": " ".join(w[4] for w in words),
                "box": box(min(w[0] for w in words), min(w[1] for w in words), max(w[2] for w in words), max(w[3] for w in words), width, height),
                "confidence": round(sum(w[5] for w in words) / len(words), 4)}


def main():
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--engine", choices=("paddle", "tesseract"), required=True)
    p.add_argument("--images", default=os.path.join(HERE, "out"))
    p.add_argument("--json", default=os.path.join(ROOT, "core", "src", "test", "resources", "reading"))
    a = p.parse_args()
    engine = Paddle() if a.engine == "paddle" else Tesseract()
    for name in sorted(f for f in os.listdir(a.json) if f.endswith(".json")):
        target = os.path.join(a.json, name)
        with open(target, encoding="utf-8") as f:
            data = json.load(f)
        lines = []
        for page, image in enumerate(data["images"], start=1):
            lines += engine.read(os.path.join(a.images, image), page)
        data["engine"] = a.engine
        data["engineVersion"] = engine.version
        data["document"] = {"pages": len(data["images"]), "lines": lines}
        with open(target, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=1)
            f.write("\n")
        print(name, len(lines), "segments", file=sys.stderr)


if __name__ == "__main__":
    main()
