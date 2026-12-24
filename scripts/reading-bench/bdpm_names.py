#!/usr/bin/env python3
"""Liste des noms de médicaments pour core/src/main/resources/medicaments-fr.txt.

Usage : python3 -I scripts/reading-bench/bdpm_names.py <CIS_bdpm.txt> <AAAA-MM-JJ> > core/src/main/resources/medicaments-fr.txt

CIS_bdpm.txt se télécharge à la main depuis la page « Téléchargement » de la Base de données
publique des médicaments (ISO-8859-1, séparateur tabulation) ; il n'est pas versionné.
Un nom est le début de la dénomination (colonne 2), coupé avant le premier chiffre ou la
première virgule, en capitale initiale par mot ; le premier mot seul est ajouté quand le nom
en a plusieurs ; les noms de moins de 4 lettres sont écartés. Rien d'autre n'est modifié
(condition de la licence).
"""
import re
import sys

SOURCE = "# Source : Base de données publique des médicaments, https://base-donnees-publique.medicaments.gouv.fr, mise à jour du "
CUT = re.compile(r"[0-9,]")


def name_of(denomination):
    """« DOLIPRANE 1000 mg, comprimé » → « Doliprane » ; None si rien ne reste."""
    m = CUT.search(denomination)
    words = (denomination[:m.start()] if m else denomination).split()
    return " ".join(w[:1].upper() + w[1:].lower() for w in words) or None


def letters(text):
    return sum(c.isalpha() for c in text)


def names(lines):
    out = set()
    for line in lines:
        cols = line.rstrip("\r\n").split("\t")
        if len(cols) < 2:
            continue
        name = name_of(cols[1])
        if not name:
            continue
        for n in (name, name.split()[0]):
            if letters(n) >= 4:
                out.add(n)
    # Ordre des points de code : identique à l'ordre naturel des String Kotlin pour ces noms.
    return sorted(out)


def render(lines, date):
    return SOURCE + date + "\n" + "".join(n + "\n" for n in names(lines))


def main(argv):
    if len(argv) != 3 or not re.fullmatch(r"\d{4}-\d{2}-\d{2}", argv[2]):
        sys.stderr.write("usage : bdpm_names.py <CIS_bdpm.txt> <AAAA-MM-JJ>\n")
        return 2
    with open(argv[1], encoding="iso-8859-1", newline="") as f:
        text = render(f, argv[2])
    sys.stdout.buffer.write(text.encode("utf-8"))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
