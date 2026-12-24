# Banc d'essai de la lecture des documents

Mesures du 24 décembre 2026 sur le jeu de documents fictifs (`core/src/test/resources/reading/`,
fabriqué par `scripts/reading-bench/`, voir son [README](../scripts/reading-bench/README.md)).
Le banc : `ReadingBenchTest` (`./gradlew :core:test --tests 'fr.carnetsante.core.ReadingBenchTest' -i`).

> **Deux seuils non atteints avec Tesseract.** Les chiffres d'OCR ci-dessous viennent de
> **Tesseract 5.3.4** (langue `fra`, `--psm 6`), utilisé à la place de **PP-OCRv6 small**
> (PaddleOCR 3.8.0), dont les modèles n'étaient pas téléchargeables dans l'environnement où le
> banc a été construit. Avec Tesseract :
>
> - **valeurs de bilan justes : 83,7 % < 95 %** : les valeurs fausses viennent toutes de
>   mauvaises lectures de l'OCR (virgules perdues, « µ » lu « p », unités perdues), et toutes
>   sont marquées « à vérifier » ;
> - **part « à vérifier » : 59,6 % > 15 %** : Tesseract donne souvent une confiance sous le
>   plancher de 0,90 à des mots courts pourtant justes (« g/dL » 0,85, « G/L » 0,52), et tout
>   résultat dont une cellule passe sous ce plancher est à vérifier ;
> - **aucune proposition fausse sans « à vérifier »** (`wrongUnflagged` = 0, bornes et lignes
>   d'ordonnance comprises) ; médicaments justes
>   94,1 % (≥ 80 %) et caractères justes 98,8 % (≥ 97 %) sont atteints.
>
> Ces deux seuils sont ceux de la spécification pour PP-OCRv6 : `ReadingBenchTest` ne les vérifie
> que sur les fichiers dont `engine` vaut `paddle` (`labValuesMeetTheSpecWithTheTargetEngine`,
> `doubtStaysRareWithTheTargetEngine`, ignorés sinon) ; sans eux, il les affiche seulement, « non
> atteint (Tesseract 5.3.4) ». Les autres seuils valent pour tout moteur. La mesure qui décide demande de relire
> le jeu avec PP-OCRv6 sur la machine du mainteneur, puis de relancer le banc et de remplacer ce
> tableau (les règles, le jeu et les valeurs attendues ne changent pas) :
>
> ```bash
> python3 -I scripts/reading-bench/ocr.py --engine paddle
> ./gradlew :core:test --tests 'fr.carnetsante.core.ReadingBenchTest' -i
> ```
>
> Sur ce jeu imprimé, 5,9 % seulement des posologies restent mal comprises : le gain d'au moins
> 15 points attendu de l'IA du plan 3 ne peut pas s'y montrer. Le plan 3 aura besoin de documents
> plus difficiles (écriture proche du manuscrit, photos).

## Jeu

20 fichiers : 5 bilans (une colonne, deux colonnes, colonne « Antériorités », références entre
parenthèses, deux pages) et 5 ordonnances (une ligne par médicament, posologie sur la ligne
suivante, liste numérotée, renouvellement, vétérinaire), chacun en `scan` (200 points par pouce,
léger bruit, rotation de 0,5°) et en `photo` (perspective légère, ombre, rotation de 2°).

## Mesures

Moteur : Tesseract 5.3.4, fra, --psm 6
Fichiers : 20 (scan 10, photo 10) ; résultats attendus 96, proposés 92 ; lignes d'ordonnance attendues 34 ; champs proposés 166, dont 99 « à vérifier ».

| Mesure | scan | photo | ensemble | seuil |
| --- | --- | --- | --- | --- |
| Valeurs de bilan justes (`valuesRight`) | 87,0 % | 80,4 % | 83,7 % | ≥ 95 % |
| Valeurs fausses sans « à vérifier » (`wrongUnflagged`) | 0 | 0 | 0 | 0 |
| Part « à vérifier » (`doubtShare`) | 54,2 % | 65,1 % | 59,6 % | ≤ 15 % |
| Médicaments justes (`medicationsRight`) | 94,1 % | 94,1 % | 94,1 % | ≥ 80 % |
| Posologies entières justes (`posologyRight`) | 94,1 % | 94,1 % | 94,1 % | mesurée |
| Caractères justes de l'OCR (`charAccuracy`) | 99,4 % | 98,2 % | 98,8 % | ≥ 97 % |
| Dates justes (information) | 10/10 | 10/10 | 20/20 | — |
| Soignants justes (information) | 10/10 | 10/10 | 20/20 | — |

Seuils du moteur visé (PP-OCRv6, `engine` = `paddle`) :

- Valeurs de bilan justes ≥ 95 % : 83,7 %, non atteint (Tesseract 5.3.4)
- Part « à vérifier » ≤ 15 % : 59,6 %, non atteint (Tesseract 5.3.4)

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
| bilan-a-photo | LAB | 9 / 9 / 9 | 0 / 0 | 0 | 9 / 11 | 99,1 % |
| bilan-a-scan | LAB | 8 / 9 / 9 | 0 / 0 | 0 | 8 / 11 | 99,5 % |
| bilan-b-photo | LAB | 9 / 10 / 10 | 0 / 0 | 0 | 9 / 12 | 96,8 % |
| bilan-b-scan | LAB | 9 / 10 / 10 | 0 / 0 | 0 | 9 / 12 | 99,1 % |
| bilan-c-photo | LAB | 1 / 4 / 6 | 0 / 0 | 0 | 4 / 6 | 97,6 % |
| bilan-c-scan | LAB | 3 / 4 / 6 | 0 / 0 | 0 | 4 / 6 | 98,1 % |
| bilan-d-photo | LAB | 6 / 7 / 7 | 0 / 0 | 0 | 7 / 9 | 96,3 % |
| bilan-d-scan | LAB | 6 / 7 / 7 | 0 / 0 | 0 | 7 / 9 | 98,9 % |
| bilan-e-photo | LAB | 12 / 16 / 16 | 0 / 0 | 0 | 16 / 18 | 96,0 % |
| bilan-e-scan | LAB | 14 / 16 / 16 | 0 / 0 | 0 | 13 / 18 | 98,8 % |
| ordo-a-photo | PRESCRIPTION | 0 / 0 / 0 | 4 / 4 | 4 | 1 / 6 | 98,8 % |
| ordo-a-scan | PRESCRIPTION | 0 / 0 / 0 | 4 / 4 | 4 | 0 / 6 | 99,8 % |
| ordo-b-photo | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 3 / 5 | 99,4 % |
| ordo-b-scan | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 0 / 5 | 100,0 % |
| ordo-c-photo | PRESCRIPTION | 0 / 0 / 0 | 4 / 4 | 4 | 1 / 6 | 99,5 % |
| ordo-c-scan | PRESCRIPTION | 0 / 0 / 0 | 4 / 4 | 4 | 0 / 6 | 100,0 % |
| ordo-d-photo | PRESCRIPTION | 0 / 0 / 0 | 2 / 3 | 2 | 1 / 5 | 98,4 % |
| ordo-d-scan | PRESCRIPTION | 0 / 0 / 0 | 2 / 3 | 2 | 1 / 5 | 99,5 % |
| ordo-e-photo | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 3 / 5 | 100,0 % |
| ordo-e-scan | PRESCRIPTION | 0 / 0 / 0 | 3 / 3 | 3 | 3 / 5 | 100,0 % |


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
- 1 × « HbAlc 5,6 % 4,0 -6,0 5,8 (02/04/26) » (bilan-c-photo)
- 1 × « HbAïc 5,6 % 4,0 - 6,0 5,8 (02/04/26) » (bilan-c-scan)
- 1 × « TSH 2:31 mUIL 0,40 - 4,00 2,05 (02/04/26) » (bilan-c-scan)
- 1 × « Vitamine D (25-OH) SL ng/mL 30 - 100 24 (02/04/26) » (bilan-c-photo)


Les rangées d'en-tête qui portent un chiffre (adresse, date de naissance, date de prélèvement,
numéro de page) sont mises de côté sans dommage : la date et le laboratoire sont lus à part
(20 dates et 20 soignants justes). Les seules rangées de résultats perdues sont celles où
Tesseract a mal lu le nom (« HbAïc », « HbAlc » pour HbA1c), la valeur (« 2:31 », « SL ») ou l'unité.

## Ce qui reste faux

Toutes les erreurs de valeur restantes viennent de la lecture de Tesseract, et toutes sont
marquées « à vérifier » (`wrongUnflagged` = 0) :

- virgule perdue : « 1,2 » lu « 12 », « 2,31 » lu « 231 », « 12,7 » lu « 127 », « 5,1 » lu « 51 » ;
- unité mal lue : « µmol/L » lu « pmol/L » (gardée telle que lue : une autre lettre n'est jamais corrigée) ;
- unité perdue ou illisible (« T/L », « UI/L ») : résultat sans unité, à vérifier.

La part « à vérifier » vient surtout des confiances de Tesseract : sur un document propre, il
donne souvent moins de 0,90 aux mots courts (« g/dL » 0,85, « G/L » 0,52, « fL » 0,84), et tout
résultat dont une cellule passe sous 0,90 est à vérifier. Ce plancher porte une partie de « aucune
valeur fausse sans marque » : avant les règles de virgule perdue (valeur entière face à des bornes
décimales) et de dosage perdu, six valeurs fausses passaient sans marque sans lui. Mesuré sans
plancher avec les règles actuelles : part « à vérifier » 24,7 % (toujours au-dessus de 15 %), et
plus aucune proposition fausse sans marque sur ce jeu. Le plancher reste : sur d'autres documents,
une erreur de lecture que les règles ne voient pas n'est marquée que par lui. **Risque avec
PP-OCRv6** : si ses confiances sont plus hautes que celles de Tesseract, le plancher marquera moins
de mots, et « aucune valeur fausse sans marque » reposera davantage sur les règles ; la mesure avec
PP-OCRv6 doit regarder `wrongUnflagged` autant que la part « à vérifier ».

## Règles corrigées pendant le banc

- Rangées (`ReadingLayout`) : une page inclinée au-delà de la pente tolérée (la photo de biais
  atteint 3 % de la hauteur sur la largeur) est redressée avant le regroupement ; sans cela les
  valeurs glissaient d'une rangée. Deux lignes empilées ne forment jamais une rangée.
- Bilan (`LabReading`) : une unité de l'analyse lue avec ses barres confondues (« GIL », « UVL »,
  « TL », « mUIL ») est reprise, toujours « à vérifier ».
- Ordonnance (`PrescriptionReading`) : « 100 ug » est le dosage « 100 µg ».
- Ordonnance : un chiffre juste après le nom d'un médicament, non pris comme dosage
  (« LEVOTHYROX 75 pig » pour « 75 µg »), et une posologie qui porte des chiffres sans dose comprise
  rendent la ligne « à vérifier » (ordo-d : le nom reste juste, le dosage perdu est marqué).
- Bilan : une valeur entière face à des bornes toutes décimales, au-dessus du haut ou sous le
  dixième du bas (« Potassium 41 mmol/L 3,5 - 5,0 », « CRP 12 mg/L < 5,0 »), est « à vérifier » :
  virgule perdue, même quand la confiance est haute.
- En-tête (`ReadingHeader`) : une rangée qui finit sur un mot de naissance (« Date de naissance »,
  « Née le », « DDN : ») fait de la première date de la rangée suivante une date de naissance,
  jamais proposée.

## Conclusion

1. **OCR** : Tesseract lit 98,8 % des caractères justes (scan 99,4 %, photo 98,2 %), au-dessus de 97 % ; mais ses erreurs tombent sur les virgules et les unités, et PP-OCRv6 reste à mesurer.
2. **Règles** : médicaments justes 94,1 % (≥ 80 %, contre la liste de secours de 35 noms, pas la BDPM entière) et aucune proposition fausse sans « à vérifier » ; avec Tesseract, valeurs justes 83,7 % (< 95 %) et part « à vérifier » 59,6 % (> 15 %) : seuils non atteints, à remesurer avec PP-OCRv6.
3. **Posologies** : 1 − `posologyRight` = 5,9 % des posologies restent non comprises sur ce jeu ; l'IA du plan 3 devrait gagner au moins 15 points pour être gardée, ce que ce jeu imprimé ne permet pas de montrer : le plan 3 aura besoin de documents plus difficiles (écriture proche du manuscrit, photos).
