<!--
Remplir chaque section. Écrire « Aucun » ou « Sans objet » plutôt que supprimer une section.
Aucune donnée de santé réelle, ni dans le texte, ni dans les captures.
-->

## Résumé

<!-- Ce que change cette PR, en deux ou trois phrases, du point de vue de la personne qui utilise l'application. -->

## Issue liée

<!-- « Closes #123 », ou « Aucune » avec la raison (correctif évident, suite de revue…). -->

## Changements

<!-- Liste des changements principaux. -->

-

## Vérifications

<!-- Commandes lancées et résultat, tests ajoutés, essai sur appareil ou émulateur. Dire aussi ce qui n'a pas été vérifié. -->

-

## Captures

<!-- Pour un changement visible : écran ou règle de la maquette appliqué, captures avant / après avec un profil d'essai. Sinon « Sans objet ». -->

## Risques et points d'attention

<!-- Données du coffre ou format de sauvegarde, migration de base, données gardées hors du coffre, permissions du manifeste, Health Connect, signature ou CI. Sinon « Aucun ». -->

## Liste de contrôle

- [ ] Les tests passent (`./gradlew :core:test :app:testDebugUnitTest :app:lintDebug`) et un test couvre le changement.
- [ ] La documentation est à jour (`README.md`, `docs/`), et `PRIVACY.md` ainsi que l'écran Confidentialité si le traitement des données change.
- [ ] Aucune nouvelle permission, dépendance ni accès réseau, ou alors discuté dans l'issue liée.
- [ ] Aucune donnée de santé réelle dans le code, les tests, les captures ou cette description.
- [ ] Contribution externe : chaque commit porte un `Signed-off-by` ([DCO](https://developercertificate.org/)).
