#!/usr/bin/env python3
"""Jeu de documents fictifs du banc de lecture : 5 bilans et 5 ordonnances, chacun en « scan » et en « photo ».

Usage : python3 -I scripts/reading-bench/make_docs.py [--out DOSSIER] [--json core/src/test/resources/reading]

Chaque document est dessiné directement en image, page A4 à 200 points par pouce (1654 × 2339 pixels) :
- scan : léger bruit, rotation de 0,5° ;
- photo : perspective légère, ombre, rotation de 2°, fond autour de la feuille, JPEG.
Les images vont dans --out (par défaut scripts/reading-bench/out/, non versionné) : elles se régénèrent à
l'identique (graine fixe). Pour chaque fichier, le .json du jeu reçoit name, source, truthText et expected ;
ocr.py y ajoute ensuite document (le texte lu), engine et engineVersion : relancer ocr.py après make_docs.py.

Tout est fictif : noms, adresses, numéros, valeurs. Médicaments : noms de medicaments-fr.txt ou inventés.
"""
import argparse
import json
import math
import os
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
WIDTH, HEIGHT = 1654, 2339          # A4 à 200 points par pouce
TOP, STEP = 150, 46                 # première rangée et pas entre rangées, en pixels
FONTS = {
    "regular": "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
    "bold": "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
}
SIZE = {"body": 30, "small": 26, "title": 40}

# Une rangée : liste de cellules (x en fraction de largeur, texte, style) ; un texte seul est une cellule à 0,08.
# None laisse une rangée vide. Style : "body", "bold", "small", "title".


def r(*cells):
    out = []
    for c in cells:
        out.append((0.08, c, "body") if isinstance(c, str) else (c[0], c[1], c[2] if len(c) > 2 else "body"))
    return out


def b(text, x=0.08):
    return [(x, text, "bold")]


def t(text, x=0.08):
    return [(x, text, "title")]


def lab_row(name, value, unit, refs, cols=(0.08, 0.45, 0.58, 0.72), extra=None):
    cells = [(cols[0], name), (cols[1], value), (cols[2], unit), (cols[3], refs)]
    if extra:
        cells.append(extra)
    return r(*cells)


def res(name, value, unit, low="", high=""):
    return {"name": name, "value": value, "unit": unit, "low": low, "high": high}


def line(medication, dose="", frequency="", duration=""):
    return {"medication": medication, "dose": dose, "frequency": frequency, "duration": duration}


HEADER = r("Analyse", (0.45, "Résultat"), (0.58, "Unité"), (0.72, "Valeurs de référence"))

# ---- Bilans ----

BILAN_A = {
    "name": "bilan-a",
    "pages": [[
        r((0.08, "Laboratoire du Parc", "title"), (0.60, "Mme Léa Fictive", "bold")),
        r("Biologie médicale", (0.60, "Née le 03/04/1985")),
        r("12 rue des Tilleuls, 00000 Ville-Fictive", (0.60, "Dossier n° 000123")),
        r("Tél. 01 00 00 00 00", (0.60, "Prélevé le 12/11/2026 à 08h15")),
        None,
        HEADER,
        b("HÉMATOLOGIE"),
        lab_row("Hématies", "4,52", "T/L", "3,80 - 5,20"),
        lab_row("Hémoglobine", "13,8", "g/dL", "12,0 - 16,0"),
        lab_row("Hématocrite", "41,2", "%", "37,0 - 47,0"),
        lab_row("VGM", "91", "fL", "80 - 100"),
        lab_row("Leucocytes", "6,4", "G/L", "4,0 - 10,0"),
        lab_row("Plaquettes", "245", "G/L", "150 - 400"),
        None,
        b("BIOCHIMIE"),
        lab_row("Glycémie à jeun", "0,92", "g/L", "0,70 - 1,10"),
        lab_row("Créatinine", "68", "µmol/L", "45 - 90"),
        lab_row("CRP", "2,1", "mg/L", "< 5,0"),
        None,
        r("Biologiste responsable : Dr Paul Exemple"),
        r("Compte rendu validé le 13/11/2026"),
    ]],
    "expected": {
        "kind": "LAB", "date": "2026-11-12", "practitioner": "Laboratoire du Parc",
        "results": [
            res("Hématies", "4,52", "T/L", "3,80", "5,20"), res("Hémoglobine", "13,8", "g/dL", "12,0", "16,0"),
            res("Hématocrite", "41,2", "%", "37,0", "47,0"), res("VGM", "91", "fL", "80", "100"),
            res("Leucocytes", "6,4", "G/L", "4,0", "10,0"), res("Plaquettes", "245", "G/L", "150", "400"),
            res("Glycémie à jeun", "0,92", "g/L", "0,70", "1,10"), res("Créatinine", "68", "µmol/L", "45", "90"),
            res("CRP", "2,1", "mg/L", "", "5,0"),
        ],
    },
}

L2, R2 = (0.06, 0.25, 0.32, 0.40), (0.54, 0.73, 0.80, 0.89)


def two(left, right):
    return r(*zip(L2, left), *zip(R2, right))


BILAN_B = {
    "name": "bilan-b",
    "pages": [[
        t("Laboratoire des Tilleuls"),
        r("Biologie médicale - 4 avenue des Peupliers, 00000 Ville-Fictive"),
        r("Patient : M. Hugo Fictif", (0.60, "Né le 14/02/1979")),
        r("Prélèvement du 05/10/2026", (0.60, "Édité le 06/10/2026")),
        None,
        r(*zip(L2, ("Analyse", "Valeur", "Unité", "Réf.")), *zip(R2, ("Analyse", "Valeur", "Unité", "Réf."))),
        two(("Hémoglobine", "14,6", "g/dL", "13,0-17,0"), ("Sodium", "139", "mmol/L", "136-145")),
        two(("Hématocrite", "44,0", "%", "40,0-52,0"), ("Potassium", "4,1", "mmol/L", "3,5-5,1")),
        two(("Leucocytes", "7,2", "G/L", "4,0-10,0"), ("Chlore", "102", "mmol/L", "98-107")),
        two(("Plaquettes", "231", "G/L", "150-400"), ("Créatinine", "81", "µmol/L", "59-104")),
        two(("Ferritine", "96", "µg/L", "30-400"), ("TSH", "1,85", "mUI/L", "0,40-4,00")),
        None,
        r("Résultats validés par le biologiste du laboratoire."),
    ]],
    "expected": {
        "kind": "LAB", "date": "2026-10-05", "practitioner": "Laboratoire des Tilleuls",
        "results": [
            res("Hémoglobine", "14,6", "g/dL", "13,0", "17,0"), res("Sodium", "139", "mmol/L", "136", "145"),
            res("Hématocrite", "44,0", "%", "40,0", "52,0"), res("Potassium", "4,1", "mmol/L", "3,5", "5,1"),
            res("Leucocytes", "7,2", "G/L", "4,0", "10,0"), res("Chlore", "102", "mmol/L", "98", "107"),
            res("Plaquettes", "231", "G/L", "150", "400"), res("Créatinine", "81", "µmol/L", "59", "104"),
            res("Ferritine", "96", "µg/L", "30", "400"), res("TSH", "1,85", "mUI/L", "0,40", "4,00"),
        ],
    },
}

C5 = (0.08, 0.42, 0.52, 0.64)


def prev(name, value, unit, refs, before):
    return lab_row(name, value, unit, refs, cols=C5, extra=(0.80, before))


BILAN_C = {
    "name": "bilan-c",
    "pages": [[
        r((0.08, "Laboratoire du Parc", "title"), (0.60, "Mme Léa Fictive", "bold")),
        r("Biologie médicale", (0.60, "Née le 03/04/1985")),
        r("12 rue des Tilleuls, 00000 Ville-Fictive"),
        r("Prélevé le 18/11/2026"),
        None,
        r("Analyse", (0.42, "Résultat"), (0.52, "Unité"), (0.64, "Références"), (0.80, "Antériorités")),
        prev("Ferritine", "54", "µg/L", "15 - 150", "38 (02/04/26)"),
        prev("Fer sérique", "15,2", "µmol/L", "10,0 - 30,0", "11,8 (02/04/26)"),
        prev("CRP", "1,2", "mg/L", "< 5,0", "3,4 (02/04/26)"),
        prev("TSH", "2,31", "mUI/L", "0,40 - 4,00", "2,05 (02/04/26)"),
        prev("Vitamine D (25-OH)", "31", "ng/mL", "30 - 100", "24 (02/04/26)"),
        prev("HbA1c", "5,6", "%", "4,0 - 6,0", "5,8 (02/04/26)"),
        None,
        r("Biologiste : Dr Paul Exemple"),
    ]],
    "expected": {
        "kind": "LAB", "date": "2026-11-18", "practitioner": "Laboratoire du Parc",
        "results": [
            res("Ferritine", "54", "µg/L", "15", "150"), res("Fer sérique", "15,2", "µmol/L", "10,0", "30,0"),
            res("CRP", "1,2", "mg/L", "", "5,0"), res("TSH", "2,31", "mUI/L", "0,40", "4,00"),
            res("Vitamine D (25-OH)", "31", "ng/mL", "30", "100"), res("Hémoglobine glyquée (HbA1c)", "5,6", "%", "4,0", "6,0"),
        ],
    },
}

D4 = (0.08, 0.48, 0.58, 0.72)

BILAN_D = {
    "name": "bilan-d",
    "pages": [[
        t("Laboratoire des Coteaux"),
        r("Biologie médicale - 7 chemin des Vignes, 00000 Ville-Fictive"),
        r("M. Hugo Fictif né le 14/02/1979"),
        r("Date de prélèvement : 21/09/2026"),
        None,
        b("BILAN LIPIDIQUE"),
        lab_row("Cholestérol total", "2,14", "g/L", "(1,50 - 2,00)", cols=D4),
        lab_row("Cholestérol HDL", "0,58", "g/L", "(> 0,40)", cols=D4),
        lab_row("Cholestérol LDL", "1,32", "g/L", "(< 1,60)", cols=D4),
        lab_row("Triglycérides", "1,08", "g/L", "(0,50 - 1,50)", cols=D4),
        None,
        b("BILAN HÉPATIQUE"),
        lab_row("ASAT (TGO)", "24", "UI/L", "(< 35)", cols=D4),
        lab_row("ALAT (TGP)", "19", "UI/L", "(< 45)", cols=D4),
        lab_row("Gamma-GT", "31", "UI/L", "(12 - 64)", cols=D4),
        None,
        r("Les valeurs de référence sont indiquées entre parenthèses."),
    ]],
    "expected": {
        "kind": "LAB", "date": "2026-09-21", "practitioner": "Laboratoire des Coteaux",
        "results": [
            res("Cholestérol total", "2,14", "g/L", "1,50", "2,00"), res("Cholestérol HDL", "0,58", "g/L", "0,40", ""),
            res("Cholestérol LDL", "1,32", "g/L", "", "1,60"), res("Triglycérides", "1,08", "g/L", "0,50", "1,50"),
            res("ASAT (TGO)", "24", "UI/L", "", "35"), res("ALAT (TGP)", "19", "UI/L", "", "45"),
            res("Gamma-GT", "31", "UI/L", "12", "64"),
        ],
    },
}

BILAN_E = {
    "name": "bilan-e",
    "pages": [
        [
            r((0.08, "Laboratoire du Parc", "title"), (0.60, "Mme Léa Fictive", "bold")),
            r("Biologie médicale", (0.60, "Née le 03/04/1985")),
            r("12 rue des Tilleuls, 00000 Ville-Fictive", (0.60, "Prélevé le 30/10/2026")),
            None,
            HEADER,
            b("HÉMATOLOGIE"),
            lab_row("Hématies", "4,31", "T/L", "3,80 - 5,20"),
            lab_row("Hémoglobine", "12,7", "g/dL", "12,0 - 16,0"),
            lab_row("Hématocrite", "38,9", "%", "37,0 - 47,0"),
            lab_row("VGM", "90", "fL", "80 - 100"),
            lab_row("TCMH", "29,5", "pg", "27,0 - 32,0"),
            lab_row("CCMH", "32,6", "g/dL", "32,0 - 36,0"),
            lab_row("Leucocytes", "5,9", "G/L", "4,0 - 10,0"),
            lab_row("Polynucléaires neutrophiles", "3,42", "G/L", "1,80 - 7,50"),
            lab_row("Lymphocytes", "1,85", "G/L", "1,00 - 4,00"),
            lab_row("Plaquettes", "288", "G/L", "150 - 400"),
            None,
            r("Suite des résultats page 2", (0.80, "Page 1/2")),
        ],
        [
            r("Laboratoire du Parc - Mme Léa Fictive", (0.80, "Page 2/2")),
            None,
            HEADER,
            b("BIOCHIMIE"),
            lab_row("Sodium", "141", "mmol/L", "136 - 145"),
            lab_row("Potassium", "4,3", "mmol/L", "3,5 - 5,1"),
            lab_row("Urée", "5,1", "mmol/L", "2,5 - 7,5"),
            lab_row("Créatinine", "72", "µmol/L", "45 - 90"),
            lab_row("Glycémie à jeun", "0,88", "g/L", "0,70 - 1,10"),
            lab_row("Gamma-GT", "18", "UI/L", "5 - 36"),
            None,
            r("Biologiste responsable : Dr Paul Exemple"),
        ],
    ],
    "expected": {
        "kind": "LAB", "date": "2026-10-30", "practitioner": "Laboratoire du Parc",
        "results": [
            res("Hématies", "4,31", "T/L", "3,80", "5,20"), res("Hémoglobine", "12,7", "g/dL", "12,0", "16,0"),
            res("Hématocrite", "38,9", "%", "37,0", "47,0"), res("VGM", "90", "fL", "80", "100"),
            res("TCMH", "29,5", "pg", "27,0", "32,0"), res("CCMH", "32,6", "g/dL", "32,0", "36,0"),
            res("Leucocytes", "5,9", "G/L", "4,0", "10,0"), res("Polynucléaires neutrophiles", "3,42", "G/L", "1,80", "7,50"),
            res("Lymphocytes", "1,85", "G/L", "1,00", "4,00"), res("Plaquettes", "288", "G/L", "150", "400"),
            res("Sodium", "141", "mmol/L", "136", "145"), res("Potassium", "4,3", "mmol/L", "3,5", "5,1"),
            res("Urée", "5,1", "mmol/L", "2,5", "7,5"), res("Créatinine", "72", "µmol/L", "45", "90"),
            res("Glycémie à jeun", "0,88", "g/L", "0,70", "1,10"), res("Gamma-GT", "18", "UI/L", "5", "36"),
        ],
    },
}

# ---- Ordonnances ----


def doctor(name, specialty, date, patient):
    return [
        r((0.08, name, "title")),
        r(specialty),
        r("RPPS 10000000001"),
        r("3 place de la Mairie, 00000 Ville-Fictive"),
        None,
        r((0.55, f"Ville-Fictive, le {date}")),
        r((0.55, patient, "bold")),
        None,
    ]


FOOTER = [None, None, r((0.55, "Signature")), r("En cas d'urgence, appeler le 15.")]

ORDO_A = {
    "name": "ordo-a",
    "pages": [doctor("Dr Camille Martin", "Médecine générale", "12/11/2026", "Mme Léa Fictive") + [
        r("Doliprane 1000 mg : 1 comprimé matin et soir pendant 7 jours"),
        r("Spasfon 80 mg : 2 comprimés 3 fois par jour pendant 5 jours"),
        r("Gaviscon : 1 sachet 3 fois par jour après les repas pendant 10 jours"),
        r("Ventoline 100 µg : 2 bouffées si besoin"),
    ] + FOOTER],
    "expected": {
        "kind": "PRESCRIPTION", "date": "2026-11-12", "practitioner": "Dr Camille Martin",
        "lines": [
            line("Doliprane 1000 mg", "1 comprimé", "Matin et soir", "7 jours"),
            line("Spasfon 80 mg", "2 comprimés", "3 fois par jour", "5 jours"),
            line("Gaviscon", "1 sachet", "3 fois par jour", "10 jours"),
            line("Ventoline 100 µg", "2 bouffées", "Si besoin", ""),
        ],
    },
}

ORDO_B = {
    "name": "ordo-b",
    "pages": [doctor("Dr Noé Exemple", "Médecine générale", "03/12/2026", "M. Hugo Fictif") + [
        b("Amoxicilline 1 g"),
        r((0.12, "1 comprimé matin et soir pendant 6 jours")),
        None,
        b("Ibuprofène 400 mg"),
        r((0.12, "1 comprimé 3 fois par jour pendant 5 jours")),
        None,
        b("Smecta"),
        r((0.12, "1 sachet 3 fois par jour pendant 3 jours")),
    ] + FOOTER],
    "expected": {
        "kind": "PRESCRIPTION", "date": "2026-12-03", "practitioner": "Dr Noé Exemple",
        "lines": [
            line("Amoxicilline 1 g", "1 comprimé", "Matin et soir", "6 jours"),
            line("Ibuprofène 400 mg", "1 comprimé", "3 fois par jour", "5 jours"),
            line("Smecta", "1 sachet", "3 fois par jour", "3 jours"),
        ],
    },
}

ORDO_C = {
    "name": "ordo-c",
    "pages": [doctor("Dr Camille Martin", "Médecine générale", "20/11/2026", "Mme Léa Fictive") + [
        r("1. Amoxicilline 500 mg : 2 gélules matin et soir pendant 7 jours"),
        r("2. Paracétamol 500 mg : 2 comprimés 3 fois par jour pendant 5 jours"),
        r("3. Mopral 20 mg : 1 gélule le matin pendant 1 mois"),
        r("4. Kardegic 75 mg : 1 sachet par jour"),
    ] + FOOTER],
    "expected": {
        "kind": "PRESCRIPTION", "date": "2026-11-20", "practitioner": "Dr Camille Martin",
        "lines": [
            line("Amoxicilline 500 mg", "2 gélules", "Matin et soir", "7 jours"),
            line("Paracétamol 500 mg", "2 comprimés", "3 fois par jour", "5 jours"),
            line("Mopral 20 mg", "1 gélule", "Le matin", "1 mois"),
            line("Kardegic 75 mg", "1 sachet", "1 fois par jour", ""),
        ],
    },
}

ORDO_D = {
    "name": "ordo-d",
    "pages": [doctor("Dr Camille Martin", "Médecine générale", "08/12/2026", "M. Hugo Fictif") + [
        r("Levothyrox 75 µg : 1 comprimé le matin pendant 3 mois"),
        r("Atorvastatine 20 mg : 1 comprimé le soir pendant 3 mois"),
        r("Metformine 850 mg : 1 comprimé matin et soir pendant 3 mois"),
        None,
        r("À renouveler 2 fois"),
    ] + FOOTER],
    "expected": {
        "kind": "PRESCRIPTION", "date": "2026-12-08", "practitioner": "Dr Camille Martin",
        "lines": [
            line("Levothyrox 75 µg", "1 comprimé", "Le matin", "3 mois"),
            line("Atorvastatine 20 mg", "1 comprimé", "Le soir", "3 mois"),
            line("Metformine 850 mg", "1 comprimé", "Matin et soir", "3 mois"),
        ],
    },
}

ORDO_E = {
    "name": "ordo-e",
    "pages": [[
        r((0.08, "Clinique vétérinaire des Saules", "title")),
        r("Dr Alix Fictif"),
        r("Docteur vétérinaire - n° d'ordre 00000"),
        r("9 allée des Saules, 00000 Ville-Fictive"),
        None,
        r((0.55, "Ville-Fictive, le 02/12/2026")),
        r("Animal : Pipo, chat européen mâle, 4,2 kg"),
        r("Propriétaire : Mme Léa Fictive"),
        b("ORDONNANCE"),
        None,
        r("Amoxicilline 250 mg : 1/2 comprimé matin et soir pendant 7 jours"),
        r("Vermitab 20 mg : 1 comprimé par jour pendant 3 jours"),
        r("Dermacalm 0,1 % : 1 application matin et soir pendant 10 jours"),
        None, None,
        r((0.55, "Signature et cachet")),
    ]],
    "expected": {
        "kind": "PRESCRIPTION", "date": "2026-12-02", "practitioner": "Dr Alix Fictif",
        "lines": [
            line("Amoxicilline 250 mg", "1/2 comprimé", "Matin et soir", "7 jours"),
            line("Vermitab 20 mg", "1 comprimé", "1 fois par jour", "3 jours"),
            line("Dermacalm 0,1 %", "1 application", "Matin et soir", "10 jours"),
        ],
    },
}

DOCUMENTS = [BILAN_A, BILAN_B, BILAN_C, BILAN_D, BILAN_E, ORDO_A, ORDO_B, ORDO_C, ORDO_D, ORDO_E]

# ---- Dessin ----


def font(style):
    if style == "title":
        return ImageFont.truetype(FONTS["bold"], SIZE["title"])
    if style == "bold":
        return ImageFont.truetype(FONTS["bold"], SIZE["body"])
    return ImageFont.truetype(FONTS["regular"], SIZE["small" if style == "small" else "body"])


def truth(doc):
    """Le texte imprimé, rangée par rangée (cellules de gauche à droite jointes par une espace), page après page."""
    return "\n".join(" ".join(c[1] for c in sorted(row, key=lambda c: c[0])) for page in doc["pages"] for row in page if row)


def draw(page):
    image = Image.new("L", (WIDTH, HEIGHT), 255)
    pen = ImageDraw.Draw(image)
    y = TOP
    for row in page:
        if row:
            for x, text, style in row:
                f = font(style)
                # Les cellules d'une rangée partagent leur ligne de base.
                pen.text((int(x * WIDTH), y + SIZE["title"] - f.getmetrics()[0] + 8), text, font=f, fill=20)
        y += STEP + (14 if row and any(c[2] == "title" for c in row) else 0)
    return image


def noise(image, sigma, rng):
    a = np.asarray(image, dtype=np.float32)
    a = a + np.random.default_rng(rng.randrange(1 << 30)).normal(0, sigma, a.shape)
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))


def scan(image, rng):
    """PDF rendu à 200 points par pouce : léger bruit, rotation de 0,5°."""
    out = image.rotate(0.5, resample=Image.BICUBIC, fillcolor=255)
    return noise(out, 6, rng)


def perspective_coeffs(src, dst):
    """Coefficients de Image.transform(PERSPECTIVE) qui envoient dst sur src."""
    m = []
    for (x, y), (u, v) in zip(dst, src):
        m.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); m.append([0, 0, 0, x, y, 1, -v * x, -v * y])
    return np.linalg.solve(np.array(m, dtype=np.float64), np.array([c for p in src for c in p], dtype=np.float64)).tolist()


def photo(image, rng):
    """Photo au téléphone : perspective légère, ombre, rotation de 2°, fond autour de la feuille."""
    margin = 90
    canvas = Image.new("L", (WIDTH + 2 * margin, HEIGHT + 2 * margin), 120)
    canvas.paste(image, (margin, margin))
    w, h = canvas.size
    d = 0.025
    dst = [(w * d, h * d * 0.4), (w * (1 - d * 0.3), 0), (w, h), (0, h * (1 - d * 0.2))]
    src = [(0, 0), (w, 0), (w, h), (0, h)]
    out = canvas.transform((w, h), Image.PERSPECTIVE, perspective_coeffs(src, dst), resample=Image.BICUBIC, fillcolor=110)
    out = out.rotate(2.0, resample=Image.BICUBIC, fillcolor=110)
    # Ombre : la main du photographe assombrit un coin, en dégradé.
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    shade = 1.0 - 0.38 * np.clip(1.0 - np.hypot(xx / w - 1.0, yy / h - 1.0) / 0.9, 0, 1)
    light = 0.94 + 0.06 * (xx / w)
    a = np.asarray(out, dtype=np.float32) * shade * light
    out = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(0.8))
    return noise(out, 9, rng)


def main():
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--out", default=os.path.join(HERE, "out"))
    p.add_argument("--json", default=os.path.join(ROOT, "core", "src", "test", "resources", "reading"))
    a = p.parse_args()
    os.makedirs(a.out, exist_ok=True); os.makedirs(a.json, exist_ok=True)
    rng = random.Random(20261224)
    for doc in DOCUMENTS:
        pages = [draw(pg) for pg in doc["pages"]]
        for source, degrade, ext in (("scan", scan, "png"), ("photo", photo, "jpg")):
            name = f"{doc['name']}-{source}"
            images = []
            for i, pg in enumerate(pages, start=1):
                path = os.path.join(a.out, f"{name}-p{i}.{ext}")
                degrade(pg, rng).save(path, quality=85) if ext == "jpg" else degrade(pg, rng).save(path)
                images.append(os.path.basename(path))
            target = os.path.join(a.json, f"{name}.json")
            data = {"name": name, "source": source, "images": images, "truthText": truth(doc), "expected": doc["expected"]}
            with open(target, "w", encoding="utf-8") as f:
                json.dump(data, f, ensure_ascii=False, indent=1)
                f.write("\n")
            print(name, len(images), "page(s)")


if __name__ == "__main__":
    main()
