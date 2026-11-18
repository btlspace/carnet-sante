# APK signés dans GitHub Releases

Les commits et merges sur `main` déclenchent les vérifications, puis un job `Signed release APK`. Ce job construit un APK release optimisé, vérifie sa signature et son alignement, puis publie une préversion `v0.1.0-main.<numéro>` dans [Releases](https://github.com/btlspace/carnet-sante/releases). Un lancement manuel sur `main` est aussi possible.

Télécharger directement **carnet-sante-release.apk** dans les fichiers de la release. Le fichier `SHA256SUMS` permet de vérifier son intégrité. Ces fichiers n'ont pas la rétention de 30 jours des artefacts Actions. Le dépôt étant privé, il faut se connecter à un compte GitHub autorisé, même pour les Releases.

## Configuration initiale de la signature

La clé existante doit être conservée pour permettre les mises à jour. Ne pas en générer une nouvelle à chaque build. L'archive privée de signature contient `carnet-sante.jks` et `release-password.txt` ; elle ne doit jamais être ajoutée au dépôt ni aux fichiers d'une release. Le workflow vérifie aussi que l'empreinte SHA-256 du certificat correspond à la clé initiale : `bb07aa6e4f6377242af247b52acffe8f7499b76d54ee464a2211e08382e18f58`.

Avec GitHub CLI installé et connecté à un compte autorisé à gérer les secrets du dépôt, extraire cette archive dans un dossier privé, puis lancer depuis le dépôt :

```sh
gh auth login
bash scripts/configure-release-secrets.sh /chemin/vers/le/dossier-prive
```

Le script configure les quatre secrets dans l'environnement GitHub `dev`, sans en afficher les valeurs, puis lance le workflow. Cet environnement doit exister dans **Settings → Environments**. Le script utilise le même mot de passe pour le magasin et la clé, comme la clé initiale du projet.

Alternative manuelle : **Settings → Environments → dev → Environment secrets → Add environment secret** :

| Secret | Valeur |
| --- | --- |
| `CARNET_KEYSTORE_BASE64` | Contenu de `CARNET_KEYSTORE_BASE64.txt` fourni dans l'archive privée de configuration, ou `carnet-sante.jks` encodé en Base64 |
| `CARNET_STORE_PASSWORD` | Contenu de `release-password.txt` |
| `CARNET_KEY_ALIAS` | `carnet-sante` |
| `CARNET_KEY_PASSWORD` | Contenu de `release-password.txt` |

Puis **Actions → Android checks and APK → Run workflow → main**. Si les secrets manquent, le job release échoue explicitement ; les contrôles et l'artefact debug restent disponibles.

Le job `release` déclare `environment: dev` pour accéder à ces secrets. Des secrets présents dans un autre environnement ne lui sont pas accessibles. Les secrets définis au niveau du dépôt restent utilisables en l'absence d'une valeur du même nom dans `dev` ; les valeurs de `dev` ont priorité. Les éventuelles règles d'approbation et de branches autorisées de `dev` s'appliquent au job.

L'intégration GitHub utilisée pendant le développement ne dispose pas de l'accès aux secrets (HTTP 403). Leur configuration doit donc être effectuée par un compte autorisé. La première release peut être publiée depuis l'APK signé localement ; cela ne prouve pas encore le fonctionnement de la signature dans Actions.

## Mises à jour et protection de la clé

Le `versionCode` CI vaut le numéro d'exécution du workflow + 1 ; il dépasse celui de l'APK initial (1). Le `versionName` inclut le numéro du build. Une relance de la même exécution remplace les fichiers de la même préversion ; une nouvelle exécution crée une nouvelle préversion.

Seul le job release exécuté sur `main` utilise les secrets. Le keystore est décodé dans un fichier temporaire privé puis supprimé, même en cas d'échec. Il ne figure pas dans les artefacts. Le droit `contents: write` est limité à ce job pour créer les releases. Toute personne pouvant modifier le workflow sur `main` doit être digne de confiance pour utiliser cette clé.

Les APK debug ont une autre signature : Android refuse leur remplacement direct par une release. Exporter les données avant une éventuelle désinstallation, qui efface le coffre local. Les versions release signées avec la même clé peuvent ensuite être mises à jour sans désinstallation.

Ces publications sont des préversions de développement, pas une certification clinique ni une validation complète sur appareil réel.
