# Synchronisation Health Connect en arrière-plan

**Problème (Sam, 2026-12-02) :** après « Tout autoriser », la première synchronisation lit tout l'historique et l'app reste bloquée plusieurs minutes : `sync()` passait par `runTask`, qui met `busy = true` et grise tous les boutons, y compris « Passer » de la présentation.

## Choix

1. **Non bloquante.** `CarnetViewModel.sync()` ne passe plus par `runTask` : un `syncJob` à part, un état `UiState.syncing` (+ `syncStep`, le type en cours de lecture). `busy` reste faux, l'app reste utilisable. Chaque écriture passe par `VaultRepository.update`, sérialisé et appliqué à l'état le plus récent : les saisies faites pendant la synchro sont conservées.
2. **Arrêt propre.** Verrouillage : le job est annulé. Restauration et changement des réglages Health Connect : la synchro est annulée et attendue avant de continuer. Nouvelle réponse d'autorisation : la synchro en cours repart avec les nouvelles autorisations. Une deuxième demande pendant une synchro est ignorée.
3. **Indication discrète.** Une ligne sous la barre du haut : « Synchronisation Health Connect · Sommeil ». Dans la présentation : « Synchronisation en cours en arrière-plan. Vous pouvez continuer. » Dans les réglages, « Synchroniser maintenant » affiche « Synchronisation en cours… » et se désactive.
4. **Plus rapide.** La fusion des enregistrements lus était quadratique (recherche + reconstruction de la liste pour chaque enregistrement : des minutes pour des dizaines de milliers d'enregistrements). `SyncPolicy.upsertAll` fusionne un lot en un passage (index par clé source). Mêmes résultats ; 20 000 enregistrements en moins de 2 s dans le test.

## Hors périmètre

Lecture hors de l'app (WorkManager) : impossible, le coffre est chiffré et fermé quand l'app est verrouillée, et la lecture en arrière-plan demande une autorisation Health Connect de plus.
