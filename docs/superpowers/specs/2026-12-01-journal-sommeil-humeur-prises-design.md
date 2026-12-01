# Journal : sommeil, humeur et prises de médicaments — conception

Demande d'Sam (2026-12-01) : une note sur le sommeil avec commentaire et export par jour, semaine et mois, reliée aux données de sommeil du téléphone ; une note d'humeur avec un smiley de triste à joyeux et des curseurs (stress, fatigue, ennui…), exportable ; l'enregistrement des prises de médicaments, ponctuelles ou à l'aide d'un rappel pour les médicaments quotidiens.

Base de code : branche de la PR #3 (`claude/project-thread-qq6d5g`, nouvelle interface et vue Historique), au-dessus des PR #1 et #2.

## Principes retenus

1. **Un onglet « Journal »** rejoint la barre de navigation, entre Mesures et Suivis (Carnet, Mesures, Journal, Suivis, Profil). Il regroupe ce qui se note au quotidien : humeur du jour, nuit dernière, prises du jour, avec un accès à l'historique de chacun et à l'export. Le Carnet (dossier médical) et sa vue Historique n'affichent pas ces notes.
2. **Tout reste dans le coffre**, comme le reste du carnet : chaque note est une `Entry` du `Snapshot` avec sa ressource FHIR R4. Pas de nouvelle table, pas de migration Room, `Snapshot.version` reste 1. Sauvegarde `.csbk`, export FHIR/ZIP et suppression de profil les couvrent sans code dédié.
3. **Trois nouvelles catégories** : `MOOD` (« Humeur »), `SLEEP` (« Notes de sommeil »), `INTAKE` (« Prises de médicaments »). Elles ne sont jamais publiées vers Health Connect.
4. **Représentation FHIR**
   - Humeur : `Observation`, catégorie `survey`, code `mood` du système local `https://carnet.invalid/fhir/CodeSystem/journal`, `valueInteger` 1 à 5, un `component` par curseur renseigné (`valueInteger` 0 à 10), commentaire en `note`. Date et heure obligatoires ; plusieurs humeurs par jour possibles.
   - Note de sommeil : `Observation` `survey`, code `sleep-quality`, `valueInteger` 1 à 5, commentaire en `note`, `effectiveDateTime` = date du réveil (AAAA-MM-JJ).
   - Prise : `MedicationAdministration`, `status` `completed` (prise) ou `not-done` (non prise), `medicationCodeableConcept` = nom du médicament, `effectiveDateTime` avec heure, dose gardée telle quelle dans l'extension locale `intake-dose` (et dans `dosage.text` avec `dosage.dose` quand elle commence par un nombre, FHIR R4 n'acceptant pas un `dosage` sans dose chiffrée), `supportingInformation` → `MedicationStatement/<id du traitement>` quand la prise vient d'un traitement, heure prévue dans une extension locale.
   - Rappel d'un traitement : heures dans `MedicationStatement.dosage[0].timing.repeat.timeOfDay` (donnée clinique utile au médecin) et mode de rappel dans l'extension `https://carnet.invalid/fhir/StructureDefinition/reminder` (`valueCode` `on` ou `named`).
5. **Sommeil du téléphone** : les nuits viennent des `SleepSessionRecord` déjà lus par Health Connect pour le profil associé (et des saisies manuelles de sommeil). Une nuit est rattachée à la **date du réveil** (fin de session, heure locale), comme l'affiche déjà l'écran Mesures (« Nuit du … »). Les sessions qui se chevauchent (montre et téléphone) sont comptées une fois (`dedupeIntervals`). Temps de sommeil = durée de session moins les phases d'éveil (éveillé, hors du lit, éveillé au lit) quand les phases existent.
6. **Export par période** : jour, semaine (lundi à dimanche) ou mois, sur une plage de dates choisie, au format PDF (lisible par un médecin) ou CSV (tableur), pour l'humeur, le sommeil et les prises. Les périodes sans donnée sont omises. L'export du Carnet garde les notes du journal dans ses formats complets (FHIR, CSV, ZIP, sauvegarde) mais les exclut du PDF de synthèse, qui resterait illisible avec une note par jour.
7. **Rappels** : uniquement quotidiens (une ou plusieurs heures par jour) pour un traitement « En cours », entre sa date de début et sa date de fin. Notification avec les actions « Pris », « Plus tard » (10 min) et « Pas pris ». Le coffre restant verrouillé, une réponse donnée depuis la notification est mise en attente hors du coffre (identifiant opaque du traitement, heure prévue, réponse, heure de réponse) et intégrée au coffre au déverrouillage suivant.
8. **Confidentialité des rappels** : par défaut, la notification est discrète (« Rappel de prise · 08:00 ») et rien d'autre que l'identifiant opaque et les heures n'est écrit hors du coffre. Le mode « Rappel avec le nom du médicament » (choix par traitement) écrit aussi « Prénom · médicament · dose » hors du coffre pour l'afficher.
9. **Alarmes** : exactes si l'utilisateur l'autorise (`SCHEDULE_EXACT_ALARM`), sinon inexactes (`setAndAllowWhileIdle`) avec un avis dans les réglages. Reprogrammation au redémarrage, au changement d'heure ou de fuseau et à la mise à jour de l'application.

10. **Dates-heures** : toute date-heure écrite par l'application porte ses secondes et son décalage (`2026-12-01T08:00:00+01:00`), y compris celles des mesures saisies, pour rester un `dateTime` FHIR valide.
11. **Cohérence visuelle** : le Journal réutilise les briques, les couleurs et la mise en page des écrans Carnet et Mesures (section « Design » du plan 1/3) ; le rouille reste réservé à ce qui demande une action.

## Hors périmètre (V1)

Rappels « 1 jour sur 2 », hebdomadaires ou par jour de la semaine ; taux d'observance calculé (doses prévues non répondues) ; personnalisation de la liste des curseurs d'humeur ; écriture de l'humeur ou des notes de sommeil vers Health Connect (aucun type correspondant dans `connect-client` 1.1.0) ; lecture Health Connect en arrière-plan.

## Points à confirmer par Sam

- Onglet Journal en 5ᵉ position plutôt que dans Mesures.
- Curseurs d'humeur proposés : Stress, Anxiété, Fatigue, Énergie, Ennui, Irritabilité (0 à 10, facultatifs).
- Notification discrète par défaut.
