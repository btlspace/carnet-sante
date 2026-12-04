# Rendez-vous à venir

Date : 3 décembre 2026. Idée du mainteneur : « indiquer les rendez-vous à venir pour pouvoir les préparer, et pourquoi pas les ajouter à l'agenda du téléphone ».

## Décision

- **Un rendez-vous est une consultation datée d'aujourd'hui ou plus tard.** Pas de nouveau type de donnée : la même entrée `Encounter`, que le carnet lit comme « à venir » tant que son jour n'est pas passé, puis comme la consultation qu'elle est devenue (on y joint alors le compte rendu, l'ordonnance…).
- **Saisie.** « Rendez-vous à venir » en tête de la feuille « Ajouter au carnet » (Accueil › Autre, et Carnet) ouvre le formulaire de consultation daté du lendemain. Le formulaire de consultation accepte désormais une date future et une heure facultative ; une date d'aujourd'hui ou plus tard l'intitule « Nouveau rendez-vous » et fait apparaître la liste « À préparer ».
- **Préparer.** Une liste de points (une question à poser, un document à apporter), cochés sur la page du rendez-vous. La page suggère aussi quoi emporter : les éléments liés au rendez-vous, puis la dernière ordonnance, le dernier bilan et le dernier examen du même soignant ; « Ajouter » écrit « Apporter : … » dans la liste.
- **Accueil.** Une section « À venir » entre « Aujourd'hui » et « Ajouter » : les 3 prochains rendez-vous, avec quand (« 8 déc. à 10:30 · dans 6 jours ») et ce qui reste à préparer ; au-delà, « Voir les N autres rendez-vous ». Vide, la section disparaît.
- **Agenda du téléphone.** « Ajouter à l'agenda » ouvre l'application d'agenda sur un événement prérempli (`Intent.ACTION_INSERT`), que la personne enregistre elle-même : aucune permission d'agenda, et le carnet ne lit jamais l'agenda. Un agenda est souvent synchronisé en ligne : par défaut l'événement ne porte que « Rendez-vous Dr Martin », la date (30 minutes, ou la journée sans heure) et l'adresse de la fiche du soignant ; un interrupteur ajoute la spécialité au titre, le motif et la liste en description.

## Données

- `Encounter.status` vaut `planned` quand la consultation est enregistrée avant son heure (ou son jour), sinon `finished`. Le statut n'est pas réécrit le jour passé : le carnet décide « à venir » d'après la date.
- La liste « À préparer » est écrite dans l'`Encounter`, une extension `https://carnet.invalid/fhir/StructureDefinition/appointment-preparation` par point, avec les sous-extensions `text` (`valueString`) et `done` (`valueBoolean`). Dans le formulaire, elle passe par le détail caché `preparation` (un point par ligne, « [x] » devant un point fait). Logique : `core/.../Appointments.kt`.
- Une consultation importée garde sa source : sa liste se lit sans se cocher.

## Apparence

Maquette « Maquette Carnet santé » : Accueil (section « À venir »), « Rendez-vous à venir », « Ajouter un rendez-vous à l'agenda », « Saisie d'un rendez-vous », règle 22 du Système de design.

## Hors champ

- Rappel du rendez-vous par le carnet lui-même : l'agenda du téléphone s'en charge.
- Prochains rendez-vous sur la fiche d'un soignant (fil « Enrichir les fiches soignants ») : à ajouter plus tard si utile.
- Mise à jour de l'événement d'agenda quand le rendez-vous change : l'agenda ne garde aucun lien avec le carnet ; on l'ajoute à nouveau.
