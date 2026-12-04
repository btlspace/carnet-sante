# Widgets et raccourcis — conception

Demande d'Sam (4 déc. 2026) : des widgets pour un accès rapide. Apparence : maquette « Maquette Carnet santé », planche **Widgets et raccourcis**, règle 27.

## Principe (règle 27)

Un widget n'ouvre jamais le coffre.

- Il **montre** seulement ce qui vit déjà hors du coffre pour les rappels (`ReminderStore`) et ce que le carnet y publie pour lui (`QuickStore`).
- Ce qu'il **note** (« Pris », une humeur) attend hors du coffre, comme les réponses aux notifications, et rejoint le carnet au déverrouillage (`CarnetViewModel.mergeAnswers`).
- Le reste **ouvre l'app** (`ACTION_QUICK` + cible), qui demande le déverrouillage puis ouvre le formulaire (`UiState.quickAction`).

## Widgets

| Widget | Taille | Contenu | Action |
|---|---|---|---|
| Prises du jour | 4 × 2, redimensionnable | Prises du jour des traitements avec rappel : heure, « Prise de 08:00 » (nom seulement avec « Rappel avec le nom »), état | « Pris » : `PendingIntake` « completed » |
| Humeur | 4 × 1 | Cinq visages ; après un toucher, « Bien, noté à 14:32 » pendant une heure | Visage : `PendingMood` ; « Ajouter des détails » ouvre l'humeur du jour ; « Changer » retire l'humeur encore en attente |
| Accès rapide | 4 × 1 | Mesure, Prise, Document, Rechercher | Ouvre l'app sur le formulaire |

Raccourcis de l'icône (dynamiques, pour que l'app de debug ait les siens) : Noter mon humeur, Ajouter une mesure, Ajouter un document, Rechercher.

## État d'une prise

Calculé par `QuickAccess.doses` : une réponse en attente (la plus récente) donne Pris / Pas pris ; sinon une prise notée dans le carnet (`QuickStore.doneDoses`, publié par `observe()` pour la journée) ; sinon une réponse de l'app encore gardée par l'alarme ; sinon « À prendre » une fois l'heure venue, « À venir » avant.

## Rafraîchissement

`Widgets.refresh` : à chaque alarme ou réponse (`ReminderReceiver`), au redémarrage ou changement d'heure (`ReminderBootReceiver`), après une fusion et quand les prises notées du jour changent, et toutes les 30 minutes (`updatePeriodMillis`).

## Hors du périmètre

Pas de widget « prochain rendez-vous » : il faudrait sortir du coffre le nom du soignant et la date.

## Mode démo

Le coffre de démo ne publie rien pour les widgets et ne fusionne pas les réponses en attente : elles rejoignent le vrai carnet.
