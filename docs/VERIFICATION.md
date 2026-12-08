# Vérifications de la version 0.1.0

## Exécuté dans l'environnement de développement

- 29 tests JVM du cœur métier : profils, liens, filtres, saisie, chiffrement, archives, import/export et régressions de revue.
- 3 tests JVM de conversion Health Connect : unités, fuseaux, identifiants stables et tension artérielle.
- Validation du Bundle de saisies générées contre les définitions de base FHIR R4 via HAPI.
- Analyse Android Lint : aucune erreur ; avertissements de mises à jour de dépendances/API cible et suggestions KTX.
- Compilation de l'application debug et de l'APK de tests instrumentés.
- Compilation release optimisée, APK signé en RSA-4096 et vérifié avec `apksigner` (signature APK v2).
- Revue indépendante du code ; correction des quatre problèmes confirmés de séparation patient, changement de type publié et préservation des ressources/pièces jointes FHIR.

## Tests instrumentés exécutés

- Persistance SQLCipher, absence du nom en clair dans le fichier de base et suppression isolée d'un profil.
- Nettoyage du PDF temporaire lorsque sa consultation est annulée.
- Saisie Compose d'un poids, produisant une donnée clinique exploitable.

Les **trois tests ont réussi sur émulateur Android 35** dans le [job device de GitHub Actions](https://github.com/btlspace/carnet-sante/actions/runs/44138834866/job/134235702227). Le workflow permet de les relancer avec `workflow_dispatch`, `device_tests=true`.

Les tests JVM, Lint et la compilation ont également réussi dans [le workflow corrigé](https://github.com/btlspace/carnet-sante/actions/runs/44139280140). Le premier job build avait échoué sur l'ancien paquet SDK `tools` ; la configuration a été corrigée avec des paquets SDK explicites.

## Validation restant nécessaire sur téléphone

Les échanges avec Health Connect réel, la biométrie/code système, le changement de téléphone, les permissions retirées, les PDF réels et l'accessibilité nécessitent les essais décrits dans [DEVICE-VALIDATION.md](DEVICE-VALIDATION.md). Le poste de développement ne dispose pas de `/dev/kvm` ni de téléphone connecté.

Cette version est une base fonctionnelle à valider sur les appareils de la famille, pas une certification de conformité médicale ni une qualification complète de tous les profils FHIR.

## APK release généré

- Application : `fr.carnetsante`, version `0.1.0`, code `1`, minimum Android 12 / API 31.
- Certificat SHA-256 : `bb07aa6e4f6377242af247b52acffe8f7499b76d54ee464a2211e08382e18f58`.
- Cette clé a été perdue et remplacée le 2026-12-07 par la clé d'empreinte `0b66e063b8ec2b431e2a772e1242e3d570da0672ccc9d7811602af8b292744b6` : un APK signé par l'ancienne clé ne se met pas à jour vers les nouvelles versions.
- APK SHA-256 : `45eef1367b53bc8031da8173bb8aa74aed86f474d4032082efb5be77e3a7f32b`.
- Clé de signature et phrase secrète conservées hors du dépôt ; aucune donnée personnelle dans les fichiers de test.
