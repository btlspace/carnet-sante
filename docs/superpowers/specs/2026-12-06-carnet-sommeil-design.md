# Carnet du sommeil : conception

Date : 2026-12-06. Maquette : planches « Suivi › Sommeil », « Ma nuit : carnet du sommeil », « Exporter le carnet du sommeil », « Carnet du sommeil (PDF) » ; style du PDF : règle 36.

## Intention
Préparer une consultation avec un médecin du sommeil : noter chaque nuit les heures d'un agenda du sommeil, puis remettre un PDF simple où ces notes côtoient le sommeil mesuré par le téléphone (Health Connect).

## Buts
- Dans « Ma nuit » : coucher, extinction des lumières, endormissement, réveils nocturnes, réveil, lever, somnolence et siestes de la journée, notes. Aucune heure n'est obligatoire.
- Sur l'écran Sommeil : l'agenda des 7 dernières nuits.
- Un export PDF par période : moyennes notées et mesurées, agenda nuit par nuit, tableau des heures, journée et notes.

## Hors périmètre
- Aucun score, diagnostic ni conseil : le carnet décrit, le médecin interprète.
- Pas de rappel pour remplir le carnet, pas de questionnaire (Epworth, etc.).
- Pas de nouvelle règle de maquette.

## Approches
1. **Retenue : enrichir la note de nuit existante.** Les heures sont des `component` de l'Observation `sleep-quality` (catégorie `SLEEP`), datée du jour du réveil. Pas de migration, une seule note par nuit, sauvegarde et export FHIR inchangés.
2. Une nouvelle catégorie « carnet du sommeil » : deux notes pour une même nuit, doublons à réconcilier.
3. Des entrées séparées par événement (coucher, réveil…) : fidèle à FHIR mais lourd à saisir et à relire.

## Modèle
- Heures : `bedtime`, `lights-off`, `sleep-onset`, `wake-time`, `rise-time` (`valueDateTime`) ; périodes : `awakening`, `daytime-sleepiness`, `nap` (`valuePeriod`). Système `https://carnet.invalid/fhir/CodeSystem/journal`.
- La qualité (`valueInteger`) devient facultative : une note vaut par sa qualité ou par au moins une heure.
- La saisie donne des heures d'horloge ; `SleepDiaries.resolve` les place en remontant depuis le réveil du jour de la note (sans réveil : midi), et refuse une nuit de 24 h ou plus.
- Calculs : temps au lit, latence d'endormissement, éveil nocturne, sommeil estimé, efficacité. Affichés tels quels, sans seuil.

## Export
`SleepDiaryDoc.blocks` produit des blocs du moteur PDF partagé (`PdfBlock`, PR #65) ; l'agenda est une figure (`PdfFigure`) dessinée par le même code que la carte de l'écran Sommeil. Période d'un an au plus. Le fichier sort du coffre : même avertissement que les autres exports, refusé en mode démo.

## Choix du concepteur, à confirmer
- « Lever » et la puce « Sieste » s'ajoutent aux champs demandés : un agenda du sommeil clinique les contient.
- L'agenda va de 20 h à 20 h.

## Laissé à l'implémentation
Mise en page fine du PDF, libellés d'accessibilité, données du mode démo.
