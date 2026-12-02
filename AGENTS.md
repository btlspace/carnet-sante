# AGENTS.md — Carnet Santé

Consignes pour les agents (Claude, Codex…) qui travaillent dans ce dépôt. Elles complètent [CONTRIBUTING.md](CONTRIBUTING.md), qui s'applique aussi aux agents : principes du projet, format des commits, aucune donnée réelle.

## Issues : suivre les modèles

Les modèles de `.github/ISSUE_TEMPLATE/` s'imposent aussi aux issues créées par l'API ou `gh`, qui ne passent pas par le formulaire.

- Choisir le modèle : **Signaler un bug** (`bug.yml`), **Proposer une fonctionnalité** (`fonctionnalite.yml`) ou **Tâche technique** (`tache.yml`, pour un travail interne déjà cadré : suite de revue, maintenance, CI).
- **Titre** : le préfixe du modèle (`[Bug] `, `[Idée] `, `[Tâche] `) suivi d'un résumé en français.
- **Corps** : une section `### <libellé>` par champ du modèle, **dans l'ordre et avec le libellé exact** du fichier YAML. C'est le format que produit le formulaire GitHub. Chaque champ obligatoire est rempli ; un champ facultatif vide porte `_No response_`, comme le formulaire. Les cases à cocher obligatoires sont reprises cochées (`- [X] …`) et doivent être vraies.
- **Étiquettes** : celles du modèle (`labels:`), plus les étiquettes de domaine utiles de `.github/labels.yml`. N'en créer aucune autre : ajouter une étiquette se fait dans `.github/labels.yml`.
- Aucune donnée de santé réelle, aucun nom d'hôte interne, aucun secret.

## Pull requests : suivre le modèle

- **Corps** : reprendre toutes les sections de `.github/pull_request_template.md`, dans l'ordre, avec les mêmes titres `## …`. Écrire « Aucun » ou « Sans objet » plutôt que supprimer une section. Les commentaires `<!-- … -->` du modèle peuvent être retirés.
- Les lignes d'attribution que l'outil de l'agent impose en tête ou en fin de description restent à leur place, en plus du modèle.
- **Liste de contrôle** : cocher seulement ce qui a été réellement fait. Une case non cochée est expliquée dans « Vérifications ». La case DCO concerne les contributions externes : la laisser décochée pour une PR interne.
- **Vérifications** : dire ce qui a tourné (commande, CI, émulateur) et ce qui n'a pas été vérifié, notamment sur un vrai téléphone.
- **Titre** : au format des commits, `type(portée): résumé`, en français.
- **Issue liée** : `Closes #n` quand la PR règle une issue.

## Design : la maquette est la source de vérité

La maquette « Maquette Carnet santé » est la référence du design de l'application : https://claude.ai/artifact/TXag93ZaG17q4B87c4oLPt (privée, ouverte au mainteneur et aux personnes à qui il la partage). Elle contient les écrans et la planche « Système de design » (couleurs, pastilles de catégorie, typographie, composants, règles numérotées).

- **La maquette d'abord.** Toute modification de l'interface (écran, composant, couleur, libellé visible, disposition, navigation) commence par une édition de la maquette, validée par le mainteneur. Le code suit ensuite.
- **En cas d'écart**, la maquette fait foi : on corrige le code, ou on met d'abord la maquette à jour si l'écart est voulu.
- **Une PR qui touche l'interface** cite dans sa description l'écran ou la règle de la maquette qu'elle applique.
- **Les spécifications** (`docs/superpowers/specs/`) décrivent le comportement et les raisons ; pour l'apparence, elles renvoient à la maquette. Un aperçu PNG sert à choisir entre des options ; une fois l'option retenue, elle est reportée dans la maquette.
- **Le thème** (`app/src/main/java/fr/carnetsante/ui/Theme.kt`) et la planche « Système de design » restent identiques : changer l'un sans l'autre est un écart.

## Fusion

- **PR internes** (le mainteneur et ses agents) : fusion quand la CI est verte (`build` et `device`) et que la revue n'a aucune remarque. Fusionner seulement quand le mainteneur l'a demandé.
- **PR externes** (forks) : jamais fusionnées par un agent. Le mainteneur les approuve et les fusionne lui-même.
- Méthode : *squash*.

## Sécurité de la chaîne de build

- Ne jamais utiliser `pull_request_target`, ni donner un secret au job `build` ou `device`.
- Le job `Signed release APK` s'exécute avec la clé de signature à chaque push sur `main`. Toute modification de `.github/`, des fichiers Gradle, de `scripts/` ou du manifeste est signalée dans « Risques et points d'attention ».
- Tout nouveau job utilise `runs-on: ${{ fromJSON(vars.CI_RUNS_ON || '["self-hosted", "Linux", "carnet-sante-wsl"]') }}`, comme `android.yml` : les runners hébergés par GitHub sont refusés pour facturation tant que le dépôt est privé. Les outils absents du runner (yq…) ne sont pas supposés présents. Exception : `hygiene.yml` est une copie du kit `btlspace/repo-standards`, à ne pas modifier ici ; il prend son runner dans `HYGIENE_RUNS_ON`, à défaut `CI_RUNS_ON`, à défaut `["self-hosted", "Linux"]`.
- Le runner auto-hébergé ne doit **jamais** servir un dépôt public : avant tout passage en public, mettre la variable `CI_RUNS_ON` à `"ubuntu-latest"` et retirer le runner ([docs/CI-RUNNER.md](docs/CI-RUNNER.md#sécurité)).
- Renommer `.github/workflows/android.yml` remet `run_number` à zéro et casse la croissance du `versionCode` : ne pas le faire.

## Vérifier un changement

`scripts/check` lance les tests JVM et Android Lint (`./gradlew :core:test :app:testDebugUnitTest :app:lintDebug`) ; ses arguments sont passés à Gradle, par exemple `scripts/check :app:assembleDebug`. Les prérequis et les tests sur appareil sont dans le [README](README.md#compiler-et-tester). Si l'environnement de l'agent ne peut pas joindre Google Maven, pousser la branche et lire les vérifications GitHub Actions de la PR.

<!-- standard:debut v1 · bloc géré par btlspace/repo-standards · ne pas modifier ici, corriger le kit -->
## Règles communes à tous les dépôts (standard v1)

Ces règles valent pour tous les dépôts d'Sam. Le reste de ce fichier les complète ; les dérogations de ce dépôt sont déclarées dans `.github/standard.json`. Texte complet : `STANDARD.md` de `btlspace/repo-standards`.

- **Issue d'abord** pour une évolution ou un bug non trivial, avec le formulaire adapté. Un correctif mineur s'en passe : sa PR porte le label `sans-issue`.
- **Jamais de commit direct sur `main`.** Une branche par sujet, `type/issue-N-sujet` ou `type/sujet` ; les branches nommées par un outil (`claude/…`, `codex/…`) sont admises.
- **Titre de PR** : `type(scope): description` en français, types `feat`, `fix`, `docs`, `test`, `refactor`, `perf`, `build`, `ci`, `chore`, `revert`. Il devient le commit sur `main`.
- **Corps de PR** : suivre `.github/pull_request_template.md`. Une PR qui livre une issue écrit `Closes #N`, une PR partielle « Partie de #N ». Une PR = un objectif.
- **Avant d'ouvrir la PR** : `scripts/check` passe en local et sa sortie a été lue. Ne jamais annoncer un contrôle vert sans l'avoir exécuté ; signaler ce qui n'a pas été lancé.
- **Tests** : un changement de comportement arrive avec son test, un correctif commence par le test qui reproduit le défaut. Ni donnée réelle, ni réseau, ni base de développement.
- **Documentation** : ce fichier et la documentation touchée par un changement se mettent à jour dans la même PR (commande, dossier clé, variable d'environnement, règle). S'il manque une section ou qu'une ligne est devenue fausse, la corriger.
- **Revue** : l'auteur d'un changement ne relit pas son propre travail. La revue est confiée à un agent distinct ou à Sam, et refaite après chaque correction poussée.
- **Fusion** en squash, sauf dérogation déclarée ; branche et worktree supprimés aussitôt.
- **Secrets et données réelles** : jamais dans Git, une issue, une PR, un log ou une capture. Artefacts jetables dans `.local/<tâche>/`.
- **Fin de tâche** : travail poussé (PR en brouillon si besoin), `git status` propre, et dire à Sam ce qui reste volontairement en place.
<!-- standard:fin -->
