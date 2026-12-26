#!/usr/bin/env python3
"""Réponses du modèle de la lecture avancée aux posologies difficiles du banc.

Lit core/src/test/resources/posology/difficiles.json, envoie au modèle chaque rangée telle que l'app l'enverrait
(« médicament : posologie », sans rien d'autre), sous la consigne et le schéma de l'app
(core/src/main/resources/lecture-avancee/), et écrit pour chaque ligne la réponse brute (`answer`), le modèle (`model`)
et la durée (`seconds`). Le jugement est fait par PosologyBenchTest, pas ici.

    pip install llama-cpp-python
    python3 -I scripts/reading-bench/llm.py --model chemin/Qwen3.5-2B-Q4_K_M.gguf

Sans --model, le fichier épinglé est téléchargé dans scripts/reading-bench/out/ puis vérifié (taille et SHA-256).
"""
import argparse
import hashlib
import json
import pathlib
import sys
import time
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[2]
DATA = ROOT / "core/src/test/resources/posology/difficiles.json"
RES = ROOT / "core/src/main/resources/lecture-avancee"
# Le modèle épinglé (voir AdvancedModel dans core).
FILE = "Qwen3.5-2B-Q4_K_M.gguf"
URL = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/f6d5376be1edb4d416d56da11e5397a961aca8ae/Qwen3.5-2B-Q4_K_M.gguf"
SHA256 = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223"
BYTES = 1_280_835_840
MAX_TOKENS = 160  # AdvancedReading.MAX_TOKENS


def sha256(path: pathlib.Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def model_file(given: str | None) -> pathlib.Path:
    path = pathlib.Path(given) if given else ROOT / "scripts/reading-bench/out" / FILE
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        print(f"Téléchargement de {URL}", file=sys.stderr)
        urllib.request.urlretrieve(URL, path)
    if path.stat().st_size != BYTES or sha256(path) != SHA256:
        sys.exit(f"{path} ne correspond pas à l'empreinte attendue.")
    return path


def row(line: dict) -> str:
    """La rangée lue, telle que PosologyBenchTest la donne aux règles et l'app au modèle."""
    return f"{line['medication']} : {line['text']}"


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model")
    parser.add_argument("--threads", type=int, default=4)
    args = parser.parse_args()

    from llama_cpp import Llama

    system = (RES / "consigne.txt").read_text(encoding="utf-8").strip()
    schema = json.loads((RES / "schema.json").read_text(encoding="utf-8"))
    lines = json.loads(DATA.read_text(encoding="utf-8"))
    llm = Llama(model_path=str(model_file(args.model)), n_ctx=1024, n_threads=args.threads, verbose=False)
    for line in lines:
        start = time.time()
        out = llm.create_chat_completion(
            messages=[{"role": "system", "content": system}, {"role": "user", "content": row(line)}],
            response_format={"type": "json_object", "schema": schema}, temperature=0, max_tokens=MAX_TOKENS)
        line["answer"] = out["choices"][0]["message"]["content"]
        line["model"] = FILE
        line["seconds"] = round(time.time() - start, 1)
        print(f"{line['seconds']:5.1f} s  {row(line)}\n        {line['answer']}", file=sys.stderr)
    DATA.write_text(json.dumps(lines, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
