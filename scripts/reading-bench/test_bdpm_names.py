"""Tests de bdpm_names.py sur un petit extrait fictif au format de CIS_bdpm.txt."""
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bdpm_names  # noqa: E402

# Spécialités fictives, mais au format de la BDPM : capitales sans accents, tabulations.
SAMPLE = (
    "60000001\tFICTIDOL 1000 mg, comprimé\tcomprimé\torale\tAutorisation active\n"
    "60000002\tFICTAMOL BIOLABO 1 g, comprimé\tcomprimé\torale\tAutorisation active\n"
    "60000003\tFICTAMOL BIOLABO 500 mg, gélule\tgélule\torale\tAutorisation active\n"
    "60000004\tZYX 5 mg, comprimé\tcomprimé\torale\tAutorisation active\n"
    "60000005\tIMAGINAX, crème\tcrème\tcutanée\tAutorisation active\n"
    "60000006\tABC GEL, gel\tgel\tcutanée\tAutorisation active\n"
)


class NamesTest(unittest.TestCase):
    def test_cut_and_title_case(self):
        self.assertEqual(bdpm_names.name_of("FICTIDOL 1000 mg, comprimé"), "Fictidol")
        self.assertEqual(bdpm_names.name_of("FICTAMOL BIOLABO 1 g, comprimé"), "Fictamol Biolabo")
        self.assertEqual(bdpm_names.name_of("IMAGINAX, crème"), "Imaginax")
        self.assertIsNone(bdpm_names.name_of("5 mg"))

    def test_list_is_sorted_unique_with_first_words_and_no_short_names(self):
        self.assertEqual(bdpm_names.names(SAMPLE.splitlines()),
                         ["Abc Gel", "Fictamol", "Fictamol Biolabo", "Fictidol", "Imaginax"])

    def test_script_reads_iso_8859_1_and_writes_utf8_with_the_source_line(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "CIS_bdpm.txt")
            with open(path, "wb") as f:
                f.write(SAMPLE.encode("iso-8859-1"))
            script = os.path.join(os.path.dirname(os.path.abspath(__file__)), "bdpm_names.py")
            out = subprocess.run([sys.executable, "-I", script, path, "2026-12-01"], capture_output=True, check=True).stdout.decode("utf-8")
        lines = out.splitlines()
        self.assertEqual(lines[0], bdpm_names.SOURCE + "2026-12-01")
        self.assertEqual(lines[1:], ["Abc Gel", "Fictamol", "Fictamol Biolabo", "Fictidol", "Imaginax"])

    def test_bad_date_is_refused(self):
        self.assertEqual(bdpm_names.main(["bdpm_names.py", "x", "01/12/2026"]), 2)


if __name__ == "__main__":
    unittest.main()
