# Synchro Health Connect, noms des applications et premier lancement — conception

Demande d'Sam (1er décembre 2026), points 1, 2 et 4 :

1. « Lors de la sync avec Health Connect j'ai une erreur starttime must be before endtime. »
2. « Le nom des apps dans les imports Health Connect n'est pas parlant, ce n'est pas le nom d'affichage. »
4. « Au premier lancement de l'app, guider l'utilisateur et lui proposer d'accorder les droits en lui expliquant pourquoi ; c'est pénible de cliquer un par un sur les droits Health Connect, proposer une option pour oui à tout. »

## 1. Erreur « startTime must be before endTime »

**Cause.** Le message vient des constructeurs de `connect-client` 1.1.0 (`StepsRecord`, `SleepSessionRecord`, `SleepSessionRecord.Stage`, `ExerciseSessionRecord`, `ExerciseLap`, `ExerciseSegment`) : `require(startTime.isBefore(endTime)) { "startTime must be before endTime." }`. La plateforme Health Connect accepte un enregistrement de durée nulle écrit par une autre application ; la bibliothèque le refuse en le convertissant, dans `readRecords` comme dans `getChanges`. Une seule fiche de ce genre fait échouer toute la synchronisation, et `CarnetViewModel.safeError` affiche le message brut de l'`IllegalArgumentException`. (L'écriture de nos propres saisies est déjà protégée : `HealthMapper.toRecord` est appelé dans un `try`.)

**Correction.**
- La lecture complète d'un type passe par une lecture tolérante : si une plage de temps échoue avec `IllegalArgumentException`, elle est coupée en deux et relue, jusqu'à isoler une fenêtre d'une milliseconde qui est sautée. Les autres enregistrements sont importés.
- Garde-fou : isoler un enregistrement coûte une trentaine de lectures en échec. Un budget de 400 lectures en échec est partagé par toute une synchro (tous les types). Les données les plus récentes sont lues en premier : quand le budget est épuisé, la lecture s'arrête en laissant de côté l'historique le plus ancien, et le message de fin le dit. Ce qui a été lu est importé, aucune fiche n'est désactivée, et le jeton de changements est enregistré quand même, pour que les synchros suivantes ne relisent pas tout l'historique ; la date de début d'historique enregistrée est celle à partir de laquelle la lecture est complète.
- Si `getChanges` échoue avec `IllegalArgumentException`, on bascule sur une lecture tolérante limitée aux sept jours qui précèdent la dernière synchro, qui repart d'un jeton neuf : un nouvel enregistrement illisible ne coûte pas une relecture de tout l'historique.
- Un type en difficulté n'empêche plus les autres : la synchro se termine et le message final dit, par type concerné, « des enregistrements illisibles d'une autre application ont été ignorés » ou « trop d'enregistrements illisibles, l'historique le plus ancien n'a pas été lu ».
- Les autres exceptions (`SecurityException`, annulation, E/S) gardent leur comportement actuel.

## 2. Nom d'affichage des applications sources

- À l'import, `sourceLabel` reçoit le nom d'affichage de l'application d'origine : celui d'Android si l'application est installée et visible, sinon celui d'une petite table d'applications connues (Samsung Health, Google Fit, Fitbit, Withings…), sinon le nom de paquet (inchangé).
- Visibilité des paquets : `<queries>` déclare les deux intentions que toute application compatible Health Connect expose (`androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE`, et `VIEW_PERMISSION_USAGE` avec la catégorie `HEALTH_PERMISSIONS`). Pas de `QUERY_ALL_PACKAGES`.
- Les fiches déjà importées sont renommées à chaque synchro : toute fiche Health Connect dont `sourceLabel` a la forme d'un nom de paquet et pour laquelle un nom est trouvé. Le nom de paquet reste dans l'extension FHIR `health-connect-record` (`origin`).

## 4. Premier lancement et « oui à tout »

**Parcours.** Affiché après le premier déverrouillage, plein écran, tant que le drapeau `onboarding_done` (préférences `carnet_settings`, hors coffre) n'est pas posé. Les installations existantes le voient une fois, sans l'étape profil. « Passer » le termine à tout moment ; « Revoir la présentation » (Réglages, À propos) le relance. Il ne s'affiche pas par-dessus un PDF partagé, un import FHIR ou un rappel touché.

Étapes, dans le style de l'écran de verrouillage (pastille d'icône 72 dp, titre, texte, carte de lignes, bouton principal pleine largeur) :

1. **Bienvenue** — ce que contient le carnet. Bouton « Commencer ».
2. **Profil** (seulement s'il n'y en a aucun) — « Créer mon profil » ouvre le formulaire existant ; « Restaurer une sauvegarde » ouvre le sélecteur. L'étape suivante s'affiche dès qu'un profil existe.
3. **Rappels de médicaments** — pourquoi les notifications et l'heure exacte ; chaque droit a son bouton « Autoriser » et son état. « Plus tard » passe à la suite.
4. **Health Connect** (seulement s'il est disponible et qu'un profil existe) — ce qui est lu, ce qui est écrit, quand. « Tout autoriser » associe le profil affiché, coche tous les types en lecture et en écriture, l'historique étendu s'il est proposé, et ouvre directement l'écran d'autorisation d'Android. « Plus tard » termine.

**Après la réponse à Health Connect**, le carnet synchronise tout seul s'il est ouvert (aujourd'hui il affiche seulement « Autorisations mises à jour »).

**Réglages, section Health Connect.** Une ligne « Tout sélectionner » avec une case par colonne (Lire, Écrire) ; le bouton devient « Enregistrer et autoriser » : il enregistre puis ouvre l'écran d'autorisation, en un geste au lieu de deux.

L'écran d'Android reste nécessaire (une application ne peut pas s'accorder elle-même ces droits) ; il propose son propre « Tout autoriser », ce que le texte de l'étape indique.

## Hors périmètre

Barre du haut unique et recherche (autre fil), mise en page et choix de l'export PDF (autre fil), résumés quotidiens des pas et de la fréquence cardiaque (PR #7).
