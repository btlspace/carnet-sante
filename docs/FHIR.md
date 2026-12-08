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

## QR code SMART Health Card

Format du guide HL7 « SMART Health Cards and Links », sans réseau.

- **Export** (« Résumé en QR code ») : Bundle `collection` signé en JWS compact ES256 (`zip: DEF`, `kid` = empreinte RFC 7638 de la clé), charge utile `iss` = `https://carnet.invalid`, `nbf`, `vc.type` = `https://smarthealth.cards#health-card`, `vc.credentialSubject` (`fhirVersion` 4.0.1, `fhirBundle`). QR code en `shc:/` puis deux chiffres par caractère (code − 45), correction d'erreur L, un seul QR code de 2 500 caractères JWS au plus. La clé EC P-256 est créée dans l'Android Keystore du téléphone et n'en sort jamais.
- **Contenu** : Patient (`resource:0` : nom, date de naissance, sexe), puis les allergies et traitements en cours, les antécédents, les antécédents familiaux (`FamilyMemberHistory`) et les vaccins actifs. Minification du guide : sans `id`, `meta`, `text`, avec `fullUrl` et références en `resource:N`. Sont aussi retirés les extensions locales, `identifier`, les notes et les liens vers d'autres ressources (consultation, soignant, ordonnance). **Écarts assumés** : `Coding.display` est conservé, et `CodeableConcept.text` aussi quand aucun `coding` n'a à la fois un `code` et un `display`, car la plupart des saisies personnelles sont du texte libre et l'import nomme une fiche par ces libellés, sans table de codes hors ligne.
- **Émetteur** : le guide demande une URL https qui publie la clé sous `/.well-known/jwks.json`. Un téléphone sans réseau ne peut pas la servir, donc les lecteurs affichent la carte comme venant d'un émetteur inconnu. Elle n'a pas valeur de document officiel.
- **Import** (« Scanner un QR code ») : `shc:/` en un seul QR code (le découpage en plusieurs QR codes, abandonné par le guide, est refusé), ou une ressource FHIR JSON en clair. La charge utile décompressée est limitée à 2 Mio. La signature n'est pas vérifiée. Le Bundle passe ensuite par l'aperçu et les contrôles de l'import FHIR ci-dessus. Les liens `shlink:/` (SMART Health Links) demandent un téléchargement et sont refusés, comme les certificats COVID de l'UE (`HC1:`), qui ne sont pas du FHIR.
- **`carnet.invalid`** : `.invalid` est un domaine réservé qui n'existera jamais (RFC 2606). Il sert d'espace de noms aux extensions et systèmes propres à l'application, sans risque de collision avec un vrai site.
