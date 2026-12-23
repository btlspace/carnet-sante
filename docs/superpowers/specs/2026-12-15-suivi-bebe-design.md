# Suivi bébé : repas et couches — conception

Date : 15 décembre 2026. Demande du mainteneur : suivre ce que bébé mange (tétée, biberon de lait maternel, biberon autre ; volumes, heures, statistiques par jour, semaine et mois) et ses couches (pipi, selles, couleur, quantité, heures, notes, photos), à la manière des applications de suivi bébé (May, Huckleberry, Baby Tracker, Baby Daybook…).

Pour l'apparence, la référence est la maquette : page « Suivi bébé » (planches Accueil bébé clair et sombre, Tétée en cours, Saisie d'un repas, Saisie d'une couche, Repas, Couches) et règle 40 de la planche Système de design.

## Intention

Un parent note un repas ou une couche en deux touchers, souvent la nuit et d'une main, et retrouve sans calcul le dernier repas, le sein à proposer, la dernière couche et les tendances de la semaine à montrer au pédiatre.

## Objectifs

- Repas : tétée (sein gauche, droit ou les deux, chrono ou minutes saisies), biberon de lait maternel, biberon autre (lait infantile, eau, autre ; nom du lait facultatif) ; volume bu en mL, volume préparé facultatif.
- Couche : pipi, selles, les deux ou sèche ; quantité de pipi ; couleur, consistance et quantité des selles ; note ; photos (3 au plus).
- Statistiques par jour, semaine et mois : nombre de repas par type, volume, minutes au sein et part de chaque sein, intervalle moyen et le plus long, couches par jour, répartition des couleurs de selles, frise des repas.
- Selles décolorées : phrase du carnet de santé sous les couleurs et alerte « À surveiller » sur l'Accueil (choix du mainteneur, 15 décembre 2026).

## Hors périmètre

Synchronisation entre deux parents (autre conception, en cours), sommeil du bébé, tire-lait, diversification, croissance et courbes, rappels de repas, Health Connect (aucun type pour un repas de nourrisson).

## À éviter absolument

- Toute norme qui juge (« trop peu de tétées ») et toute comparaison avec d'autres bébés : les statistiques sont des faits.
- Toute analyse de photo, et toute photo qui quitte le coffre sans geste explicite.
- Un diagnostic : l'alerte des selles décolorées cite le carnet de santé, rien de plus.

## Approches envisagées

1. **Deux rubriques du journal, `FEEDING` et `DIAPER` (retenue).** Comme l'humeur et les notes de sommeil : une observation FHIR par événement, codée dans le système local du journal. Filtres, historique, recherche et export FHIR marchent déjà ; une entrée par événement limite les conflits quand deux parents noteront sur deux téléphones.
2. **Une seule rubrique « Bébé » avec un type interne.** Une valeur d'énumération de moins, mais filtres et statistiques doivent re-trier, et l'historique mélange tout. Écartée.
3. **Un compteur quotidien.** Perd les heures et les détails, conflits certains à deux. Écartée.

## Données (`core/BabyLog.kt`)

Aucune migration : les fiches sont stockées en JSON.

- **Repas** : `Observation`, code `feeding` (système `https://carnet.invalid/fhir/CodeSystem/journal`), `effectivePeriod` (début, fin facultative), `valueQuantity` en mL (UCUM `mL`) pour un biberon. Composants : `feeding-kind`, `breast-side`, `breast-left` et `breast-right` (min), `milk`, `milk-name`, `volume-prepared` (mL).
- **Couche** : `Observation`, code `diaper`, `effectiveDateTime`. Composants : `diaper-content`, `urine-amount`, `stool-color`, `stool-consistency`, `stool-amount`. Extension `https://carnet.invalid/fhir/StructureDefinition/pale-stool-seen` (`valueDateTime`) quand l'alerte a été vue ; elle reste à la modification tant que la couleur reste décolorée.
- **Couleurs** : jaune moutarde, jaune d'or, vert, marron, orangé, noir, rouge ou sang, puis les trois décolorées de la carte du carnet de santé (jaune pâle, beige, blanc ou gris mastic), toujours nommées en mots. Source : HAS, PNDS Atrésie des voies biliaires, novembre 2024 (couleurs 1 à 3 de la carte colorimétrique).
- **Profil** : `babyTracking: Boolean?`. Nul tant que l'interrupteur de la page Profil n'a pas été touché : le suivi est alors allumé pour une personne de moins d'un an ou qui a déjà un repas ou une couche. L'interrupteur est proposé avant 3 ans. Jamais pour un animal.
- **Sein à proposer** : l'autre si la dernière tétée n'en a utilisé qu'un ; si elle a utilisé les deux, celui qui a eu le moins de minutes.
- **Statistiques** (`BabyStats`) : jours locaux de minuit à minuit ; les moyennes portent sur les jours qui ont au moins un repas (ou une couche) ; l'intervalle se mesure entre deux débuts de repas.
- **Chrono** (`NursingTimer`) : début, sein en cours, millisecondes par sein, pause. Il vit hors du coffre, sans nom, dans une préférence en texte, pour que la notification et l'app le partagent pendant que le coffre est verrouillé. Au-delà de 180 minutes il est considéré comme oublié. « Terminer » remplit le formulaire de repas (minutes arrondies, fin = maintenant).

## Découpage

1. Cœur (ce lot) : rubriques, modèle, validations, statistiques, chrono, tests.
2. Noter : interrupteur Profil, formulaires, chrono avec notification, Accueil, listes de Suivi, alerte.
3. Statistiques : pages Repas et Couches.
4. Photos d'une couche (réutilise `CardPdf` et la capture en mémoire des cartes du profil).
5. Widget Bébé et PDF « Repas et couches » pour un soignant.

## Ce qui reste au builder

Les seuils fins de l'interface (pas de 5 mL du compteur, arrondi des minutes affichées) suivent la maquette. Le texte exact de la notification suit la planche « Tétée en cours ».

## Chrono facultatif du biberon (22 décembre 2026)

Maquette : page « Suivi bébé », planches SaisieRepas, BiberonEnCours, AccueilBebeBiberon, SaisieRepasChrono, SaisieRepasPlusTot et Repas, règle 40.

- La saisie d'un biberon ne change pas : un toucher sur « Enregistrer » suffit. Sous « Maintenant », la ligne « Chronométrer ce biberon » (nouveau biberon seulement) lance le chrono avec le contenu choisi.
- Le chrono est le même `NursingTimer`, avec le côté `bottle` : une seule durée, pas de changement de sein. Un seul chrono à la fois, tétée ou biberon. Hors du coffre s'ajoutent seulement le contenu du biberon (code de la tuile, jamais le nom du lait) et les volumes bu et préparé tapés avant de lancer le chrono (des nombres, pour les retrouver si Android ferme l'app : revue B31) ; le nom du lait et la note restent en mémoire.
- « Terminer » ouvre la saisie sur « Plus tôt », Début et Fin remplis ; il reste le volume bu. « Annuler ce chrono » demande confirmation, garde le biberon et rouvre la saisie depuis son début, sans heure de fin.
- Sous « Plus tôt », un biberon a un Début et une Fin facultative (enregistrée dans `effectivePeriod.end`, le lendemain si l'heure est plus petite). La liste des repas écrit sa durée après le nom du lait. Pas de statistique de durée des biberons.
