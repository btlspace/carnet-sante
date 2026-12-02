# Sécurité

Carnet Santé garde des données de santé. Une faille peut exposer des personnes réelles : merci de la signaler en privé.

## Signaler une vulnérabilité

**N'ouvrez pas d'issue publique.** Utilisez le signalement privé de GitHub : onglet **Security** du dépôt, puis **Report a vulnerability**. Seul le mainteneur voit le signalement.

Indiquez :

- la version de l'application (Réglages) et le canal d'installation ;
- le modèle de téléphone et la version d'Android ;
- les étapes pour reproduire et l'effet obtenu ;
- si possible, une preuve de concept qui n'utilise **aucune donnée de santé réelle**.

Le mainteneur est bénévole. Il accuse réception sous 7 jours et vous tient informé de la correction. Merci de ne rien publier avant la correction ou, à défaut, avant 90 jours.

## Périmètre

Sont dans le périmètre, entre autres :

- le coffre chiffré (SQLCipher, documents AES-256-GCM, clé enveloppée par le Keystore) et son verrouillage ;
- les sauvegardes `.csbk` (Argon2id, AES-256-GCM) et leur restauration ;
- les imports (FHIR, PDF, sauvegardes) : fichiers malformés, dépassements, injections ;
- les exports et le cache temporaire ;
- l'échange avec Health Connect et le respect du profil associé ;
- les rappels, notifications et données conservées hors du coffre ;
- les composants exportés du manifeste ;
- la chaîne de build et de signature (workflows, scripts, Gradle).

Hors périmètre : la version debug `fr.carnetsante.debug`, dont la clé de signature est publique **par conception** ; les attaques qui exigent un téléphone déjà déverrouillé et rooté ; les failles d'Android ou de Health Connect eux-mêmes (à signaler à Google).

## Versions corrigées

Seule la dernière version publiée reçoit des correctifs.

## Vérifier un APK

Les APK release sont signés par une seule clé, dont l'empreinte SHA-256 du certificat est :

```
bb07aa6e4f6377242af247b52acffe8f7499b76d54ee464a2211e08382e18f58
```

Vérification : `apksigner verify --print-certs carnet-sante-release.apk`. Un APK signé par une autre clé ne vient pas de ce projet.
