# Le médicament au centre

Date : 3 décembre 2026. Choix du mainteneur : option A, « Le médicament au centre ».

## Problème

Un médicament (fiche du répertoire : nom, forme, stock) et un traitement (nom, dose, fréquence, voie, dates, rappel) partageaient le nom et une partie des caractéristiques sans que la différence soit visible : on ne savait pas où regarder. Sur le détail d'une ordonnance, les médicaments et le professionnel n'étaient pas cliquables, puis un encart « Liens » les répétait en cliquable.

## Décision

- **Une seule page par médicament.** La fiche du médicament montre, dans l'ordre : « Comment je le prends » (le traitement en cours : dose et fréquence, prescripteur, voie, depuis, jusqu'au, rappel ; « Noter une prise », « Modifier », « Arrêter »), le stock, les dernières prises, les ordonnances qui le prescrivent (« Prescrit sur ») et les traitements passés (« Avant »). Sans traitement en cours, la carte propose « Commencer », prérempli depuis la dernière ordonnance saisie qui le nomme.
- **Ouvrir un traitement ouvre la page de son médicament**, depuis n'importe quelle liste. Le traitement lui-même (documents, dossiers, éléments liés) s'ouvre par « Documents, dossiers et liens » ou depuis « Avant ».
- **Un nom qui a sa fiche s'ouvre là où il est affiché** (règle 18 de la maquette) : sur une ordonnance, « Prescrite par » et chaque ligne de médicament ; ailleurs, la ligne « Professionnel » et, pour une prise, la ligne « Médicament ». L'encart « Liens » disparaît. Une ligne d'ordonnance porte « En cours » si le médicament est pris, sinon « Commencer ».
- Un médicament nommé seulement sur des ordonnances a quand même sa page, construite depuis ces ordonnances.

## Données

Rien ne change : un traitement reste une entrée `MedicationStatement`, une fiche reste trouvée par son nom (`Directory.key`). « Arrêter » enregistre le statut « Arrêté » et la date du jour comme date de fin. La logique est dans `core/.../MedicationPage.kt`.

## Apparence

Maquette « Maquette Carnet santé » : écrans « Détail d'une ordonnance » et « Page d'un médicament », règle 18 du Système de design.

## Hors champ

La saisie d'un traitement redemande encore le nom et la voie ; la liste « Traitements » du Carnet reste une liste de traitements (chaque ligne ouvre la page du médicament). À reprendre si Sam le souhaite.
