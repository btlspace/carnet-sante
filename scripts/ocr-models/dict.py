"""Écrit le dictionnaire de la reconnaissance : PostProcess.character_dict d'inference.yml,
une entrée par ligne, en UTF-8, dans l'ordre, sans rien ajouter.

Usage : python3 dict.py inference.yml dict.txt
"""
import sys

import yaml

# Séparateurs de lignes de BufferedReader.readLine (lecture de dict.txt par l'app et les tests).
LINE_BREAKS = ("\n", "\r")


def main(source, target):
    with open(source, encoding="utf-8") as f:
        post = yaml.safe_load(f)["PostProcess"]
    if post.get("name") != "CTCLabelDecode":
        sys.exit(f"PostProcess inattendu : {post.get('name')}")
    characters = post["character_dict"]
    for i, c in enumerate(characters):
        if not isinstance(c, str) or c == "" or any(b in c for b in LINE_BREAKS):
            sys.exit(f"Entrée {i + 1} illisible ligne à ligne : {c!r}")
    with open(target, "w", encoding="utf-8", newline="\n") as f:
        f.write("".join(c + "\n" for c in characters))
    print(f"{len(characters)} entrées écrites dans {target}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
