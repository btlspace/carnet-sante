# Runner GitHub Actions auto-hébergé (PC poste-ci, WSL2)

Depuis décembre 2026, la CI de ce dépôt privé tourne sur un runner
auto-hébergé : `carnet-sante-wsl`, dans la distribution WSL2 `Ubuntu` du PC
poste-ci, à côté des runners de projet-a (`runner-a`, `runner-b`) et de
projet-b (`projet-b-wsl`). Un runner auto-hébergé ne consomme pas de minutes
GitHub Actions.

Ce que fait le workflow `android.yml` :

| Événement | Jobs |
| --- | --- |
| PR brouillon | `build` : tests unitaires, lint, APK de test |
| PR prête (ou sortie du brouillon) | `build` + `device` (émulateur Android 35) |
| Push sur `main` | `build`, puis `Signed release APK` et `Debug APK prerelease` (canaux F-Droid stable et debug) |
| Lancement manuel | `build`, plus `device` si l'option est cochée |

Un nouveau push sur une PR annule l'exécution en cours de cette PR. Les
exécutions de `main` ne sont jamais annulées. Les jobs ciblent
`[self-hosted, Linux, carnet-sante-wsl]`. Si le PC est éteint, ils attendent
dans la file (24 h au plus).

JDK 17 et SDK Android sont installés par les jobs eux-mêmes (`setup-java`,
`setup-android`, dans le cache d'outils du runner et `ANDROID_HOME`).

## Installation

Dans la distribution `Ubuntu` (utilisateur `ci`), sur le modèle de
`~/actions-runner-projet-b`.

1. Jeton d'enregistrement : **btlspace/carnet-sante → Settings → Actions →
   Runners → New self-hosted runner** (valable une heure), ou, si `gh` est
   connecté : `gh api -X POST repos/btlspace/carnet-sante/actions/runners/registration-token --jq .token`.

2. Runner, SDK Android et `.env` :

   ```bash
   mkdir -p ~/actions-runner-carnet && cd ~/actions-runner-carnet
   v=2.338.2   # même version que les autres runners ; il se met à jour seul
   curl -fLo runner.tgz "https://github.com/actions/runner/releases/download/v$v/actions-runner-linux-x64-$v.tar.gz"
   tar xzf runner.tgz && rm runner.tgz
   ./config.sh --unattended --replace \
     --url https://github.com/btlspace/carnet-sante \
     --token COLLER_LE_JETON \
     --name carnet-sante-wsl --labels carnet-sante-wsl --work _work
   mkdir -p ~/android-sdk-ci
   printf 'LANG=C.UTF-8\nANDROID_HOME=%s\nANDROID_SDK_ROOT=%s\n' ~/android-sdk-ci ~/android-sdk-ci > .env
   ```

3. Service et accès KVM pour l'émulateur (`/dev/kvm` appartient au groupe
   `render`) :

   ```bash
   sudo ./svc.sh install ci && sudo ./svc.sh start
   sudo usermod -aG render ci
   sudo systemctl restart 'actions.runner.btlspace-carnet-sante.carnet-sante-wsl.service'
   ```

   L'ajout au groupe `render` donne aussi KVM aux autres runners. Les services
   le prennent à leur prochain redémarrage.

4. Vérifier : **Settings → Actions → Runners** affiche `carnet-sante-wsl` en
   **Idle**, puis pousser un commit sur une PR.

## Sécurité

- **Les secrets de signature transitent par ce PC.** Le job release, sur
  `main` seulement, décode le keystore de distribution dans `RUNNER_TEMP`,
  avec les droits `600`, puis le supprime, même en cas d'échec. Il n'est
  jamais écrit ailleurs ni gardé entre deux exécutions.
- **Tout code poussé sur une branche s'exécute sur ce PC** pendant le build
  d'une PR, y compris les dépendances que Gradle télécharge. C'est acceptable
  parce que seuls Sam, ses agents et Dependabot poussent dans ce dépôt
  privé. Un code malveillant pourrait aussi laisser une trace dans
  `~/.gradle`, et la release suivante en hériterait.
- **Ne jamais brancher ce runner sur un dépôt public** : n'importe quel fork
  pourrait y exécuter du code. Si carnet-sante devient public, repasser sur
  les machines GitHub (gratuites pour un dépôt public) en définissant
  `CI_RUNS_ON`, puis supprimer ce runner.
- Le runner tourne sous `ci`, comme ceux de projet-a et projet-b : cet
  utilisateur a `sudo` et Docker, et voit les fichiers Windows sous `/mnt/c`.
  Un build compromis aurait donc la main sur la distribution et sur les
  autres runners. Pour isoler davantage, créer un utilisateur dédié sans
  `sudo` ni Docker, et installer le service avec `sudo ./svc.sh install <utilisateur>`.
- La distribution partage le réseau du PC, donc l'intranet. Les builds n'en
  ont pas besoin.

## Revenir aux machines GitHub

Définir la variable de dépôt **`CI_RUNS_ON`** (Settings → Secrets and
variables → Actions → Variables) à `"ubuntu-latest"`, guillemets compris : tous
les jobs repartent sur les machines GitHub, sans modifier le workflow.
Supprimer la variable pour revenir au runner local.

## Entretien

- Le runner se met à jour seul.
- Disque : `~/.gradle/caches`, `~/android-sdk-ci` et `~/.android/avd`
  grossissent. En cas de manque de place :
  `rm -rf ~/.gradle/caches/build-cache-* ~/.gradle/caches/transforms-*`.
- Journaux : `journalctl -u 'actions.runner.btlspace-carnet-sante.*' -f`.
- Désinstaller : dans `~/actions-runner-carnet`, `sudo ./svc.sh uninstall`
  puis `./config.sh remove --token <jeton>` (jeton de suppression : Settings →
  Actions → Runners → le runner → Remove).
