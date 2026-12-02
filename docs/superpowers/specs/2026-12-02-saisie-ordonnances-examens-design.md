# Saisie des ordonnances, examens et bilans : conception

Demande d'Sam, 2026-12-02. Aperçu : `/mnt/project-files/saisie-ordonnances/apercu-saisie.png`.

## Intention

Sam recopie dans le carnet des papiers médicaux : ordonnances, comptes rendus, bilans, examens. La saisie doit suivre le papier tel qu'il est :

- une ordonnance fixe des règles différentes pour chaque médicament (dose, prise, durée, renouvellement) ;
- une consultation produit d'autres papiers (ordonnance, compte rendu, examen) qu'on veut retrouver ensemble ;
- recopier un bilan ou les mesures d'un examen doit être rapide ; aujourd'hui « les champs sont désordonnés et ne sont pas à la même taille » ;
- on doit pouvoir garder le PDF, sans jamais y être obligé ;
- ranger un élément dans un dossier ne doit pas passer par une liste de cases à cocher.

Téléphone d'Sam : Galaxy S24+ (environ 412 dp de large), clavier HeliBoard.

## Objectifs

1. Une ordonnance contient une liste de lignes ; chaque ligne a son médicament, sa dose, sa fréquence, sa durée, son renouvellement et une consigne facultative.
2. Un éditeur de résultats en tableau aligné (choix A d'Sam), pour les bilans et les mesures d'examen.
3. Un PDF facultatif sur tout élément du Carnet : à la saisie, et après coup depuis le détail ; plusieurs PDF possibles, retirables.
4. Un sélecteur de dossiers (puces + feuille avec recherche et création) dans le formulaire et dans le détail.
5. Des liens libres entre deux éléments du même profil ; depuis une consultation, créer directement une ordonnance, un examen, un bilan ou un document déjà daté et relié.
6. Dans l'historique, les éléments reliés et datés du même jour forment un seul bloc.

## Non-objectifs

- Lecture automatique du contenu des PDF (étude OCR en cours dans un autre fil ; elle préremplira plus tard ces mêmes champs).
- Liens entre profils.
- Rappels créés depuis l'ordonnance : la ligne d'ordonnance préremplit un traitement (« Créer le traitement », déjà présent), c'est le traitement qui porte heures de prise et rappels.
- Refonte des écrans hors Carnet (Accueil/Suivi : PR #31).

## Anti-objectifs

- Un PDF obligatoire quelque part, même implicitement (bouton Enregistrer désactivé sans PDF, message d'erreur).
- Perdre ou déformer une ordonnance, un bilan ou un lien déjà saisi lors de la mise à jour.
- Un éditeur de résultats dont les cases changent de place ou de taille selon la ligne.

## Contraintes

- Base chiffrée Room (version 2) : aucune migration de schéma dans ce travail (voir « Liens » ci-dessous). Toute nouvelle donnée vit dans le JSON des lignes existantes, avec une valeur par défaut, et l'écriture ciblée (`VaultDatabase.write(old, next)`) doit la couvrir (leçon de la PR #22).
- Le SDK Android est bloqué dans le cloud : vérification par la CI GitHub (tests core, tests unitaires, lint, tests sur émulateur, APK).
- Export FHIR R4 valide (validateur HAPI dans les tests).
- PR #30 (profils animaux) touche `Forms.kt` et `Model.kt` : celle qui fusionne en second s'adapte.

## Approches

Éditeur de résultats :
- **A. Tableau aligné, tout visible (choisi par Sam).** Nom sur une ligne, puis Valeur · Unité · Norme min · Norme max, quatre cases de même taille ; « Suivant » enchaîne les cases et les analyses.
- B. Liste résumée et fiche plein écran par résultat : très lisible mais un aller-retour par analyse.
- (C. Garder les lignes dépliables en corrigeant les tailles : écarté, c'est la cause de la plainte.)

Liens entre éléments :
- **Liste `related` dans l'élément (retenu, choix du concepteur).** Aucune table ni migration ; un lien est stocké d'un seul côté et lu dans les deux sens.
- Table Room `relations` (migration 2→3) : plus classique, mais une migration de plus sur la base chiffrée pour un gain nul.

Découpage : trois PR, chacune utile seule.

## Conception

### PR 1 : ordonnances à plusieurs lignes et éditeur de résultats

**Modèle des lignes d'ordonnance** (`core`).
- `PrescriptionLine(medication, dose, frequency, duration, renewals, instructions)`, toutes en texte sauf `renewals` (entier, 0 par défaut).
- Stockage : la ressource de l'élément reste un `MedicationRequest`. La ligne 1 occupe la ressource elle-même (`medicationCodeableConcept`, `dosageInstruction[0]` avec `text` = dose, `timing.code.text` = fréquence, `patientInstruction` = consigne, `dispenseRequest.numberOfRepeatsAllowed`, `dispenseRequest.expectedSupplyDuration` ou texte de durée dans `dosageInstruction[0].timing.repeat` / à défaut une extension locale `prescription-duration`). Les lignes suivantes sont des `MedicationRequest` dans `contained`, de même forme. Le constructeur choisit la forme FHIR exacte de la durée tant qu'elle passe le validateur et se relit à l'identique.
- Export : chaque ligne devient un `MedicationRequest` du même `groupIdentifier` (comme aujourd'hui pour les noms en extension).
- Reprise des ordonnances existantes, sans réécriture en base : à la lecture, une ordonnance sans `contained` donne la ligne 1 = titre + posologie + renouvellement actuels, puis une ligne par nom de `PRESCRIBED_EXTENSION` (champs vides). Elle passe à la nouvelle forme à sa prochaine modification. L'ancienne posologie va entière dans « Dose » (Fréquence vide) ; l'ancien titre remplit « Intitulé », pour que l'ordonnance garde son nom dans les listes et la recherche.
- `Clinical.medications`, `Directory` (fiches médicament, stock) et « Créer le traitement » lisent les lignes. « Créer le traitement » préremplit dose, fréquence et date de fin (date de l'ordonnance + durée, si la durée se lit : « 3 mois », « 10 jours », « 2 semaines »).
- Titre de l'élément : champ facultatif « Intitulé » ; vide, il devient « Ordonnance · » suivi des noms des médicaments, tronqué. Le formulaire n'impose plus le titre.

**Formulaire d'ordonnance.** Date, prescripteur, puis « Médicaments · N » : une carte par ligne. La ligne en cours d'édition est dépliée (Médicament avec suggestions du répertoire ; Dose et Fréquence côte à côte ; Durée et Renouvellement côte à côte ; Consigne) ; les autres se replient en une phrase (« 1 cp si douleur · max 3/jour · 5 jours · non renouvelable »). Supprimer une ligne : menu de la carte. « Ajouter un médicament » ouvre une nouvelle ligne et replie la précédente. Une ordonnance exige au moins une ligne avec un médicament. Détail d'une ordonnance : une rangée par ligne.

**Éditeur de résultats (bilans et mesures d'examen).**
- En-tête de colonnes une seule fois : Valeur · Unité · Norme min · Norme max. Chaque résultat : rangée 1 = nom (texte), étiquette d'interprétation (Élevé, Bas, Normal) calculée, menu ⋮ ; rangée 2 = quatre cases de même largeur et même hauteur, sans étiquette flottante.
- Clavier : décimal pour la valeur et les normes ; action « Suivant » partout ; ordre Valeur → Unité → Min → Max → Valeur de l'analyse suivante ; sur la dernière case de la dernière analyse, « Suivant » ajoute une analyse et place le curseur sur son nom.
- Le comparateur (« < 0,5 », « ≥ 1000 ») se choisit dans le menu ⋮ (« Valeur inférieure à… ») et s'affiche en préfixe de la case ; s'il est tapé ou collé dans la case (« <0,5 »), il est reconnu aussi. Le clavier décimal d'Android n'offre pas toujours « < » : le menu garantit que c'est faisable partout. Point ou virgule acceptés.
- Menu ⋮ : renommer (champ nom avec suggestions des analyses connues, qui remplit l'unité si vide), type « Nombre / Positif-négatif / Texte », interprétation imposée, supprimer. En type positif/négatif ou texte, la rangée 2 devient une seule case pleine largeur (valeur) et l'interprétation reste au menu.
- « Bilan type » (bilans) et « Ajouter une analyse / une mesure » restent. Pour un examen, le nom propose les noms de mesures déjà saisis dans les examens du profil.
- Rien ne change dans le stockage des résultats (`ResultInput`, Observations contenues).

### PR 2 : PDF facultatif et dossiers

**PDF.**
- Tout formulaire du Carnet (pas les mesures rapides ni le Journal) a une section « Document » : « Joindre un PDF (facultatif) » ouvre le sélecteur Android ; le fichier choisi s'affiche (nom, taille) avec ✕ ; plusieurs PDF possibles. Enregistrer n'en dépend jamais.
- Les PDF choisis sont gardés en mémoire du ViewModel jusqu'à l'enregistrement (comme `pendingPdf` aujourd'hui, octets effacés après), puis chiffrés et ajoutés à `attachmentIds` de l'élément dans la même transaction. Même contrôle qu'à l'import (`checkPdf`, 25 Mo), même dédoublonnage par empreinte.
- Détail : la section « Documents » est toujours présente pour ces catégories, avec « Joindre un PDF » et ✕ par document (confirmation ; le document chiffré est supprimé s'il n'est plus utilisé, comme `deleteEntry`).
- L'import « Importer un PDF » reste tel quel (il crée un élément document).
- Export : un bilan ou un examen met ses PDF dans `presentedForm` (déjà fait). Pour les autres ressources (nouveau travail), chaque PDF devient un `DocumentReference` dont `context.related` pointe vers la ressource. Import : un tel `DocumentReference` dont la cible est importée dans le même fichier redevient un PDF de cet élément (pas d'élément document en double) ; sinon il reste un élément document comme aujourd'hui.

**Dossiers.**
- Composant unique `DossierPicker` dans le formulaire (section « Dossiers ») et dans le détail (à la place des cases) : les dossiers de l'élément en puces avec ✕, puis « + Ajouter à un dossier » qui ouvre une feuille : recherche, liste des autres dossiers du profil, « + Nouveau dossier… » (titre seul, créé et choisi d'un geste).
- Ouvert depuis un dossier (écran du dossier), un nouvel élément y est déjà rangé.
- Dans le formulaire, les liens sont écrits avec l'élément, dans la même transaction.

### PR 3 : liens entre éléments et historique regroupé

**Modèle.** `Entry.related: List<String> = emptyList()` : identifiants d'autres éléments du même profil. Un lien est stocké sur un seul des deux éléments ; `Snapshot.relatedTo(id)` lit les deux sens. Validation : ids existants, même profil, pas de lien vers soi, pas de doublon dans un sens ou l'autre. Supprimer un élément retire son id des `related` des autres (ces éléments sont réécrits par l'écriture ciblée). Sauvegarde et restauration : portés par le JSON des éléments, rien à ajouter.

**FHIR.** À l'export, quand un côté est une consultation (`Encounter`), l'autre reçoit la référence standard vers elle (`encounter` d'un MedicationRequest, DiagnosticReport ou Observation ; `context.encounter` d'un DocumentReference). Les autres liens partent dans une extension locale `related-record` (référence). À l'import, ces références redeviennent des liens.

**Détail d'un élément.** Section « Éléments liés · N » : une rangée par élément lié (icône, titre, date ou « Même jour », ce qui le distingue), qui l'ouvre ; retirer un lien par appui long ou menu. Deux actions : « + Ajouter une ordonnance, un examen… » (feuille des catégories ; le formulaire s'ouvre avec la date et le professionnel de l'élément, et le lien est créé à l'enregistrement) et « Lier à un élément existant » (recherche du carnet limitée au profil, éléments du même jour puis les plus proches en date en tête).

**Historique.** Un bloc réunit les éléments d'un même jour reliés entre eux (composante connexe des liens, limitée au jour). Le bloc a un seul badge sur le rail, celui de l'élément de tête : la consultation s'il y en a une, sinon l'élément à l'heure la plus tôt, puis par ordre des catégories (`Category`), puis par id. L'ordre ne dépend pas de l'ordre de saisie (aucune date de création n'est stockée) et ne bouge pas après une modification. Les éléments suivants sont des rangées de la même carte, sans marge entre elles, séparées par un trait fin, avec une petite icône de catégorie. Chaque rangée s'ouvre seule. Les éléments non reliés, même datés du même jour, restent des cartes séparées. Le filtre par catégorie montre l'élément filtré seul, sans bloc.

**Compatibilité.** Les nouveaux champs (`related`, lignes `contained`) sont écrits avec une valeur par défaut. Une version plus ancienne de l'application ne relit pas une sauvegarde faite par la nouvelle (message d'erreur, aucune perte) ; Android interdit d'installer une version plus ancienne par-dessus, donc la base elle-même n'est jamais relue par une ancienne version. Pas de format de repli : c'est déjà la règle pour les évolutions précédentes.

## Tests attendus

- Core : aller-retour des lignes d'ordonnance (création, relecture, export FHIR validé, ancienne forme relue), durée → date de fin, comparateur déduit du texte, `related` (validation, suppression, deux sens), regroupement de l'historique.
- Émulateur : saisie d'une ordonnance à trois lignes ; enchaînement « Suivant » dans l'éditeur de résultats ; enregistrement sans PDF et avec PDF ; ajout à un dossier et création de dossier depuis la feuille ; création d'une ordonnance liée depuis une consultation.
- Ouverture d'un coffre existant (ordonnances anciennes forme, liens dossiers) sans perte : test sur émulateur à partir d'un instantané de version actuelle.

## Choix faits par le concepteur, pas par Sam

Stockage des liens dans l'élément plutôt qu'une table ; un PDF possible sur toutes les catégories du Carnet (pas seulement relevés, ordonnances, bilans) ; titre d'ordonnance facultatif et généré ; durée en texte libre interprétée quand c'est possible ; heures de prise laissées au traitement ; comparateur tapé dans la valeur ; regroupement limité aux éléments reliés et du même jour ; l'ordre des trois PR.

## Laissé au constructeur

Forme FHIR exacte de la durée ; noms des composants ; détails visuels conformes au thème actuel ; gestion du focus Compose pour « Suivant ».
