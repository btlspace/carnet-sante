# Contrat FHIR de Carnet Santé

FHIR R4 4.0.1 JSON. Import d'une ressource ou d'un Bundle, sans exécution de transactions HTTP. Export `Bundle.type=collection`, avec Patient, ressources sélectionnées, dépendances connues du même profil, Binary des PDF et List des dossiers de suivi.

| Usage | Ressource |
|---|---|
| Profil | Patient |
| Mesures, biologie, activité | Observation |
| Humeur, note de sommeil | Observation (`survey`, système `https://carnet.invalid/fhir/CodeSystem/journal`) |
| Antécédents | Condition |
| Allergies | AllergyIntolerance |
| Vaccins | Immunization |
| Traitement déclaré | MedicationStatement |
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
