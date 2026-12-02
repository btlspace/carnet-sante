# Runner GitHub Actions auto-hébergé (PC sous WSL2)

Depuis décembre 2026, la CI de ce dépôt privé tourne sur un runner
auto-hébergé : une distribution WSL2 dédiée, `carnet-ci`, sur le PC Windows
d'Sam. Un runner auto-hébergé ne consomme pas de minutes GitHub Actions.

Ce que fait le workflow `android.yml` :

| Événement | Jobs |
| --- | --- |
| PR brouillon | `build` : tests unitaires, lint, APK de test |
| PR prête (ou sortie du brouillon) | `build` + `device` (émulateur Android 35) |
| Push sur `main` | `build`, puis `Signed release APK` et `Debug APK prerelease` (canaux F-Droid stable et debug) |
| Lancement manuel | `build`, plus `device` si l'option est cochée |

Un nouveau push sur une PR annule l'exécution en cours de cette PR. Les
exécutions de `main` ne sont jamais annulées.

Labels attendus : `self-hosted`, `linux`, `x64`, `android`, plus `kvm` pour
le job `device`. Si le PC est éteint, les jobs attendent dans la file (24 h au
plus) et reprennent dès que le runner revient.

## Installation

Toutes les commandes se copient-collent telles quelles. Compter 30 minutes,
surtout du téléchargement.

### 1. Windows : WSL2 avec virtualisation imbriquée

Dans PowerShell **administrateur** :

```powershell
wsl --update
wsl --version   # WSL 2.4 ou plus récent
```

Créer ou compléter `%UserProfile%\.wslconfig` (réglage commun à toutes les
distributions WSL) :

```powershell
@"
[wsl2]
memory=12GB
processors=6
nestedVirtualization=true
vmIdleTimeout=-1
"@ | Add-Content "$env:USERPROFILE\.wslconfig"
notepad "$env:USERPROFILE\.wslconfig"   # vérifier qu'il n'y a qu'une section [wsl2]
wsl --shutdown
```

`memory=12GB` couvre Gradle (environ 4 Go) et l'émulateur (environ 4 Go). Si le PC
a 16 Go ou moins, mettre `memory=8GB` : les builds passent, l'émulateur sera
plus lent.

Installer une distribution dédiée, séparée de celles de développement :

```powershell
wsl --install -d Ubuntu-24.04 --name carnet-ci
```

Choisir un utilisateur et un mot de passe quand c'est demandé (par exemple
`ci`). Il sert à l'administration ; le runner aura son propre utilisateur.

### 2. Dans `carnet-ci` : systemd et paquets

Ouvrir la distribution (`wsl -d carnet-ci`), puis :

```bash
sudo tee /etc/wsl.conf >/dev/null <<'EOF'
[boot]
systemd=true
[interop]
appendWindowsPath=false
EOF
exit
```

`appendWindowsPath=false` évite que des outils Windows (Java, adb, Gradle du
PC) se glissent dans le `PATH` des builds.

Dans PowerShell : `wsl --terminate carnet-ci`, puis rouvrir avec
`wsl -d carnet-ci` et continuer :

```bash
sudo apt-get update && sudo apt-get -y upgrade
sudo apt-get install -y openjdk-17-jdk-headless git curl unzip jq gh cpu-checker \
  libpulse0 libnss3 libxcomposite1 libxcursor1 libxi6 libxtst6 libasound2t64 \
  libgl1 libxdamage1 libxkbfile1 libxrandr2 libdrm2 libgbm1

# KVM pour l'émulateur
ls -l /dev/kvm && kvm-ok          # doit dire « KVM acceleration can be used »
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0660"' | sudo tee /etc/udev/rules.d/99-kvm.rules
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm

# Utilisateur du runner : sans sudo, membre du groupe kvm
sudo useradd -m -s /bin/bash ghrunner
sudo usermod -aG kvm ghrunner
```

Si `/dev/kvm` n'existe pas : vérifier `nestedVirtualization=true`, que la
virtualisation est activée dans le BIOS, puis `wsl --shutdown`. Sans KVM, ne
pas ajouter le label `kvm` à l'étape 4 : seul le job `device` sera bloqué.

### 3. SDK Android

```bash
sudo -iu ghrunner bash <<'EOF'
set -euo pipefail
export ANDROID_HOME="$HOME/android-sdk"
mkdir -p "$ANDROID_HOME/cmdline-tools"
curl -fLo /tmp/clt.zip https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
unzip -q /tmp/clt.zip -d "$ANDROID_HOME/cmdline-tools"
mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
rm /tmp/clt.zip
sdk="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
yes | "$sdk" --licenses >/dev/null
"$sdk" "platform-tools" "build-tools;35.0.0" "emulator" "system-images;android-35;default;x86_64"
EOF
```

La plateforme de compilation (`compileSdk`) est téléchargée par Gradle au
premier build.

### 4. Enregistrer le runner

Sur GitHub : **btlspace/carnet-sante → Settings → Actions → Runners → New
self-hosted runner → Linux, x64**. Copier le jeton affiché après `--token`
(valable une heure). Puis, en remplaçant `COLLER_LE_JETON` :

```bash
sudo -iu ghrunner bash <<'EOF'
set -euo pipefail
mkdir -p ~/actions-runner && cd ~/actions-runner
v="$(curl -fsSL https://api.github.com/repos/actions/runner/releases/latest | jq -r .tag_name | sed 's/^v//')"
curl -fLo runner.tgz "https://github.com/actions/runner/releases/download/v$v/actions-runner-linux-x64-$v.tar.gz"
tar xzf runner.tgz && rm runner.tgz
./config.sh --unattended --replace \
  --url https://github.com/btlspace/carnet-sante \
  --token COLLER_LE_JETON \
  --name poste-ci-wsl --labels android,kvm --work _work
cat >> .env <<ENV
ANDROID_HOME=$HOME/android-sdk
ANDROID_SDK_ROOT=$HOME/android-sdk
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
ENV
EOF

cd /home/ghrunner/actions-runner
sudo ./svc.sh install ghrunner
sudo ./svc.sh start
sudo ./svc.sh status   # active (running)
```

La page **Settings → Actions → Runners** doit afficher `poste-ci-wsl` en
**Idle**.

### 5. Windows : garder `carnet-ci` allumée

WSL arrête une distribution sans session ouverte, même avec systemd. Une tâche
planifiée la garde en marche dès l'ouverture de session, sans fenêtre. Dans
PowerShell **administrateur** :

```powershell
$a = New-ScheduledTaskAction -Execute "conhost.exe" -Argument "--headless wsl.exe -d carnet-ci --exec sleep infinity"
$t = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$s = New-ScheduledTaskSettingsSet -ExecutionTimeLimit 0 -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable
Register-ScheduledTask -TaskName "Runner CI carnet-ci" -Action $a -Trigger $t -Settings $s
Start-ScheduledTask -TaskName "Runner CI carnet-ci"
```

Si le PC se met en veille, les jobs attendent son réveil. Pour une CI
disponible en permanence, désactiver la mise en veille sur secteur
(**Paramètres → Système → Alimentation**).

### 6. Vérifier

Pousser un commit sur une PR, ou **Actions → Android checks and APK → Run
workflow** sur une branche autre que `main` (sur `main`, cela publie une
release). Le job `build` doit démarrer sur `poste-ci-wsl`. Pour l'émulateur,
cocher « Run instrumented Android tests ».

## Sécurité

- **Les secrets de signature transitent par ce PC.** Le job release, sur
  `main` seulement, décode le keystore de distribution dans `RUNNER_TEMP`,
  avec les droits `600`, puis le supprime, même en cas d'échec. Il n'est
  jamais écrit ailleurs ni gardé entre deux exécutions.
- **Tout code poussé sur une branche s'exécute sur ce PC** pendant le build
  d'une PR, y compris les dépendances que Gradle télécharge. C'est acceptable
  parce que seuls Sam, ses agents et Dependabot poussent dans ce dépôt
  privé. Un code malveillant pourrait aussi laisser une trace dans
  `~/.gradle` de `ghrunner`, et la release suivante en hériterait.
- **Ne jamais brancher ce runner sur un dépôt public** : n'importe quel fork
  pourrait y exécuter du code. Si carnet-sante devient public, repasser sur
  les machines GitHub (gratuites pour un dépôt public) en définissant
  `CI_RUNS_ON`, puis supprimer ce runner.
- Le runner est une distribution à part, avec un utilisateur sans `sudo` et
  sans accès au `PATH` Windows. Les fichiers Windows restent lisibles sous
  `/mnt/c`. Pour les masquer, ajouter `[automount]` puis `enabled=false` dans
  `/etc/wsl.conf`.
- La distribution partage le réseau du PC, donc l'intranet. Les builds n'en
  ont pas besoin.

## Revenir aux machines GitHub

Définir la variable de dépôt **`CI_RUNS_ON`** (Settings → Secrets and
variables → Actions → Variables) à `"ubuntu-latest"`, guillemets compris : tous
les jobs repartent sur les machines GitHub, sans modifier le workflow.
Supprimer la variable pour revenir au runner local.

## Entretien

- Le runner se met à jour seul. Pour le reste :
  `sudo apt-get update && sudo apt-get -y upgrade` de temps en temps.
- Disque : `~/.gradle/caches` et `~/.android/avd` de `ghrunner` grossissent.
  En cas de manque de place :
  `sudo -iu ghrunner rm -rf ~/.gradle/caches/build-cache-* ~/.gradle/caches/transforms-*`.
- Journaux : `sudo journalctl -u 'actions.runner.*' -f`.
- Désinstaller : `sudo ./svc.sh uninstall`, puis `./config.sh remove --token
  <jeton>` (Settings → Actions → Runners → le runner → Remove), puis
  `wsl --unregister carnet-ci` et supprimer la tâche planifiée.
