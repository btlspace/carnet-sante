# Vérifications de la version 0.1.0

## Exécuté dans l'environnement de développement

- 29 tests JVM du cœur métier : profils, liens, filtres, saisie, chiffrement, archives, import/export et régressions de revue.
- 3 tests JVM de conversion Health Connect : unités, fuseaux, identifiants stables et tension artérielle.
- Validation du Bundle de saisies générées contre les définitions de base FHIR R4 via HAPI.
- Analyse Android Lint : aucune erreur ; avertissements de mises à jour de dépendances/API cible et suggestions KTX.
- Compilation de l'application debug et de l'APK de tests instrumentés.
- Revue indépendante du code ; correction des quatre problèmes confirmés de séparation patient, changement de type publié et préservation des ressources/pièces jointes FHIR.

## Tests instrumentés fournis

- Persistance SQLCipher, absence du nom en clair dans le fichier de base et suppression isolée d'un profil.
- Nettoyage du PDF temporaire lorsque sa consultation est annulée.
- Saisie Compose d'un poids, produisant une donnée clinique exploitable.

Leur compilation ne vaut pas exécution. Le workflow GitHub Actions permet de les exécuter sur un émulateur Android 35 (`workflow_dispatch`, `device_tests=true`). Les résultats d'exécution sont publiés dans les artefacts du workflow.

## Validation restant nécessaire sur téléphone

Les échanges avec Health Connect réel, la biométrie/code système, le changement de téléphone, les permissions retirées, les PDF réels et l'accessibilité nécessitent les essais décrits dans [DEVICE-VALIDATION.md](DEVICE-VALIDATION.md). Le poste de développement ne dispose pas de `/dev/kvm` ni de téléphone connecté.

Cette version est une base fonctionnelle à valider sur les appareils de la famille, pas une certification de conformité médicale ni une qualification complète de tous les profils FHIR.
