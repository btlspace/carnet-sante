# APK signés dans GitHub Releases

Les commits et merges sur `main` déclenchent les vérifications, puis un job `Signed release APK`. Ce job construit un APK release optimisé, vérifie sa signature et son alignement, puis publie une release `v0.1.0-main.<numéro>`, marquée « Latest », dans [Releases](https://github.com/btlspace/carnet-sante/releases). Seule la plus récente est gardée : les précédentes sont supprimées avec leur tag. Un lancement manuel sur `main` est aussi possible.

Télécharger directement **carnet-sante-release.apk** dans les fichiers de la release. Le fichier `SHA256SUMS` permet de vérifier son intégrité. Ces fichiers n'ont pas la rétention de 14 jours des artefacts Actions. Le dépôt étant privé, il faut se connecter à un compte GitHub autorisé, même pour les Releases.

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

Le `versionCode` CI vaut le numéro d'exécution du workflow + 1 ; il dépasse celui de l'APK initial (1). Le `versionName` inclut le numéro du build. Une relance de la même exécution remplace les fichiers de la même release ; une nouvelle exécution crée une nouvelle release et supprime la précédente.

Seul le job release exécuté sur `main` utilise les secrets. Le keystore est décodé dans un fichier temporaire privé puis supprimé, même en cas d'échec. Il ne figure pas dans les artefacts. Le droit `contents: write` est limité à ce job pour créer les releases. Toute personne pouvant modifier le workflow sur `main` doit être digne de confiance pour utiliser cette clé.

## APK debug et dépôt F-Droid

Le build debug porte un paquet distinct, `fr.carnetsante.debug` (libellé « Carnet Santé (debug) ») : il s'installe **à côté** de la release, avec son propre coffre, au lieu de la remplacer. Android ne peut pas remplacer l'un par l'autre.

Tous les APK debug, en local comme en CI, sont signés par la clé debug publique versionnée `app/debug.keystore` (mot de passe `android`, empreinte SHA-256 `8f7404f5f7b42edde43f0b6896d041676faf78c6fbf06146c93061301722496d`). Elle ne protège rien : elle sert seulement à ce qu'un APK debug se mette à jour par-dessus le précédent. En CI, leur `versionCode` vaut le numéro d'exécution du workflow ; un build local vaut 1.

**L'app debug est réservée aux essais.** Sa clé étant publique et l'APK débogable, n'importe quel APK signé avec cette clé peut se faire installer comme mise à jour et lire son coffre. Ne pas y saisir de données réelles, et ne pas lui accorder Health Connect sur un téléphone personnel. Les deux builds ignorent les enregistrements Health Connect l'une de l'autre, mais les totaux journaliers de pas agrégés par Health Connect incluent ceux que la build sœur aurait publiés.

Après chaque push sur `main` (ou lancement manuel du workflow sur `main`), le job `Debug APK prerelease` vérifie le paquet et la signature, puis republie la préversion tournante `debug-latest` avec `carnet-sante-debug-<version>.apk` et `SHA256SUMS`. Une exécution plus ancienne que le build publié ne le remplace jamais. Le dépôt F-Droid privé (`btlspace/fdroid-repo`) récupère cette préversion pour son canal **debug**, et les releases signées `v0.1.0-main.<n>` pour son canal **stable** (il garde ses propres copies des versions précédentes).

Un ancien APK debug installé avant ce changement porte le paquet `fr.carnetsante` et une signature de runner aléatoire : il ne recevra ni le nouveau debug ni la release. Exporter ses données, le désinstaller, puis installer la release ou le debug.

Les versions release signées avec la même clé peuvent ensuite être mises à jour sans désinstallation.

## Mises à jour avec Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) peut suivre directement les Releases du dépôt, sans passer par le dépôt F-Droid :

1. Sur GitHub, créer un jeton *fine-grained* (**Settings → Developer settings → Personal access tokens → Fine-grained tokens**) limité au dépôt `btlspace/carnet-sante`, avec la seule permission **Contents: Read-only**.
2. Dans Obtainium, **Réglages → GitHub**, coller ce jeton (nécessaire, le dépôt étant privé).
3. **Ajouter une app** avec l'URL `https://github.com/btlspace/carnet-sante`, réglages par défaut (préversions exclues).

Obtainium prend la release « Latest », donc l'APK signé `fr.carnetsante` ; la préversion `debug-latest` est ignorée. Le seul APK de la release est `carnet-sante-release.apk`, aucun filtre n'est nécessaire. Le `versionName` (`0.1.0-main.<n>`) correspond au tag, ce qui permet à Obtainium de reconnaître la version installée. Même clé de signature que le canal F-Droid stable : on peut passer de l'un à l'autre sans désinstaller.

Ces publications sont des versions de développement, pas une certification clinique ni une validation complète sur appareil réel.
