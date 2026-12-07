# Contrat FHIR de Carnet Santé

FHIR R4 4.0.1 JSON. Import d'une ressource ou d'un Bundle, sans exécution de transactions HTTP. Export `Bundle.type=collection`, avec Patient, ressources sélectionnées, dépendances connues du même profil, Binary des PDF et List des dossiers de suivi.

| Usage | Ressource |
|---|---|
| Profil | Patient |
| Mesures, biologie, activité | Observation |
| Humeur, note de sommeil | Observation (`survey`, système `https://carnet.invalid/fhir/CodeSystem/journal`) |
| Antécédents | Condition (une grossesse suivie porte l'extension `https://carnet.invalid/fhir/StructureDefinition/pregnancy` : début, date connue, nombre de bébés, étapes notées, issue) |
| Antécédents familiaux | FamilyMemberHistory |
| Allergies | AllergyIntolerance |
| Vaccins | Immunization |
| Traitement déclaré | MedicationStatement |
| Prise de médicament | MedicationAdministration (`completed` prise, `not-done` non prise) |
| Prescription déclarée | MedicationRequest (`intent=proposal` pour une saisie personnelle) |
| Consultation | Encounter |
| Examen | Procedure / DiagnosticReport |
| Document et pièce jointe | DocumentReference / Binary |
| Dossier de suivi | List |
| Origine de l'information | Provenance |

Les autres ressources sont conservées sans projection clinique. Leurs champs inconnus restent présents. Les codes LOINC et unités UCUM des mesures connues sont renseignés ; aucune conversion de laboratoire ni équivalence clinique arbitraire n'est effectuée.

L'import contrôle la syntaxe, les champs obligatoires principaux des ressources prises en charge, les références patient et les doublons. Il ne remplace pas un validateur de profil national. Les patients contenus sont refusés avec demande de ressources Patient séparées. Les versions explicitement autres que R4 sont refusées ; un fichier sans version n'est pas une preuve de conformité R4.

Un aperçu associe chaque patient à un profil distinct. Les références qui relient plusieurs patients, y compris les URL de pièces jointes et securityContext des Binary, provoquent un rejet. Les ressources partagées de contexte (Medication, Practitioner, Organization, Device, etc.) peuvent être conservées dans les profils concernés. Aucun accès aux URL externes n'est effectué.

Les imports répétés utilisent l'identité de ressource au sein du profil. Un contenu divergent demande un remplacement explicite. Les identifiants internes de l'application restent distincts des identifiants de source ; les références exportées sont réécrites vers les identifiants du Bundle.

Les métadonnées et contenus externes des DocumentReference sont conservés. Les PDF locaux sont chiffrés séparément dans le coffre, puis réintégrés dans des Binary lors de l'export JSON.

Les séries irrégulières de fréquence cardiaque et les phases de sommeil Health Connect conservent leurs détails source dans une extension nommée `https://carnet.invalid/fhir/StructureDefinition/health-connect-record`. Cette extension applicative est conservée mais n'est pas présentée comme un profil standard national.

Notes du journal (système local `https://carnet.invalid/fhir/CodeSystem/journal`, catégorie `survey`) :

- Humeur : `code` `mood`, `effectiveDateTime` date et heure avec décalage, `valueInteger` de 1 (très triste) à 5 (joyeux). Chaque curseur renseigné est un `component` du même système, codé `stress`, `anxiety`, `fatigue`, `energy`, `boredom` ou `irritability`, avec un `valueInteger` de 0 à 10 ; un curseur non renseigné n'a pas de `component`.
- Note de sommeil : `code` `sleep-quality`, `effectiveDateTime` réduit à la date du réveil (`AAAA-MM-JJ`, sans heure), `valueInteger` de 1 (très mauvaise) à 5 (excellente).

Les heures de prise d'un traitement sont écrites dans `dosage[0].timing.repeat.timeOfDay` (`HH:MM:SS`, triées, sans doublon, 8 au maximum) ; le texte de fréquence reste dans `dosage[0].timing.code.text`.

Extensions locales des traitements, des prises et des examens (applicatives, non présentées comme un profil standard) :

| Extension | Porte sur | Valeur |
|---|---|---|
| `https://carnet.invalid/fhir/StructureDefinition/reminder` | MedicationStatement | `valueCode` : `on` (rappel discret) ou `named` (rappel avec le nom du médicament) ; absente sans rappel |
| `https://carnet.invalid/fhir/StructureDefinition/scheduled-time` | MedicationAdministration | `valueDateTime` : heure prévue de la prise répondant à un rappel |
| `https://carnet.invalid/fhir/StructureDefinition/intake-dose` | MedicationAdministration | `valueString` : dose telle que saisie |
| `https://carnet.invalid/fhir/StructureDefinition/computed-interpretation` | Observation d'un résultat (contenue dans le DiagnosticReport) | `valueBoolean` `true` : l'`interpretation` a été calculée à partir de la norme, et non choisie ; elle est recalculée quand la valeur ou la norme change. Sans cette marque, une interprétation égale à celle que donne la norme est lue de la même façon |
| `https://carnet.invalid/fhir/StructureDefinition/report-note` | DiagnosticReport d'un examen | `valueString` : notes saisies, à côté de `conclusion` qui garde la conclusion de l'examen (un DiagnosticReport R4 n'a pas de `note`) ; pour une analyse, le commentaire reste dans `conclusion` |

Une prise liée à un traitement le désigne par `supportingInformation` (`MedicationStatement/<id>`), suivi uniquement dans le même profil. FHIR R4 exige une dose ou un débit dans tout `dosage` (invariant `mad-1`) : `dosage` (`text` et `dose`) n'est écrit que lorsque la dose saisie est un seul nombre, éventuellement suivi d'une unité sans chiffre (« 1 comprimé », « 500 mg », « 2,5 ml », « 2 ») ; « 1/2 comprimé », « 1 à 2 comprimés » ou « 2x500 mg » n'ont pas de `dosage`. La dose saisie reste toujours dans l'extension `intake-dose`, et une ressource venue d'ailleurs sans cette extension est relue depuis `dosage.text`. Une prise importée retrouve son traitement par l'identifiant de l'entrée ou, à défaut, par l'identifiant source du traitement importé.

Antécédents familiaux : `FamilyMemberHistory` (`status=completed`), `relationship` codé dans `http://terminology.hl7.org/CodeSystem/v3-RoleCode` (`MTH`, `FTH`, `SIS`, `BRO`, `DAU`, `SON`, `MGRMTH`, `MGRFTH`, `PGRMTH`, `PGRFTH`, `AUNT`, `UNCLE`, `FAMMEMB`), une `condition` portant la maladie (`code.text`), l'âge au diagnostic (`onsetAge` en années UCUM `a`, sinon `onsetString`) et `contributedToDeath` ; `deceasedBoolean` vaut vrai quand le décès est lié à cette maladie. `date` est le jour de la saisie : ce n'est pas un fait médical.

Le numéro de sécurité sociale (NIR) d'un profil reste dans le coffre : il n'est écrit dans aucun export FHIR, CSV, ZIP ni QR code (aucun `Patient.identifier`). Il n'est imprimé que dans le PDF « Résumé de santé », sauf si la case est décochée, et il est contenu dans la sauvegarde chiffrée comme le reste du coffre.
