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
- **La copie publique** de la maquette est dans [docs/design](docs/design/README.md) (une image par page et les sources des écrans). Une PR qui modifie la maquette met aussi cette copie à jour.
- **Le thème** (`app/src/main/java/fr/carnetsante/ui/Theme.kt`) et la planche « Système de design » restent identiques : changer l'un sans l'autre est un écart.

## Fusion

- **PR internes** (le mainteneur et ses agents) : fusion quand la CI est verte (`build` et `device`) et que la revue n'a aucune remarque. Fusionner seulement quand le mainteneur l'a demandé.
- **PR externes** (forks) : jamais fusionnées par un agent. Le mainteneur les approuve et les fusionne lui-même.
- Méthode : *squash*.

## Sécurité de la chaîne de build

- Ne jamais utiliser `pull_request_target`, ni donner un secret au job `build` ou `device`.
- Le job `Signed release APK` s'exécute avec la clé de signature à chaque push sur `main`. Toute modification de `.github/`, des fichiers Gradle, de `scripts/` ou du manifeste est signalée dans « Risques et points d'attention ».
- Tout job utilise `runs-on: ubuntu-latest`. **Jamais de runner auto-hébergé** : le dépôt est public et une PR de fork y exécuterait son code.
- Une PR ne produit ni ne publie d'APK (ni artefact, ni release) : les APK sortent seulement des commits sur `main`.
- Renommer `.github/workflows/android.yml` remet `run_number` à zéro et casse la croissance du `versionCode` : ne pas le faire. Le numéro de build est `run_number + BUILD_OFFSET` (décalage dû à la recréation du dépôt) : ne jamais baisser `BUILD_OFFSET`.

## Formulaires : ne rien perdre de la saisie

- L'état d'un formulaire et le choix du formulaire ouvert s'écrivent `var x by rememberDraft { mutableStateOf(…) }` (`ui/Drafts.kt`), pas `remember` : la saisie survit ainsi à la rotation, au changement de thème et au verrouillage du coffre. Garder `remember` pour ce qui ne doit pas revenir après un verrouillage (phrase secrète, numéro affiché, opération en cours).
- Un formulaire se ferme seulement si l'enregistrement est accepté : `if (vm.saveEntry(…)) fermer`. Un test (`QuickFormsCloseOnSaveTest`) le vérifie.
- Une page d'export reste ouverte jusqu'à ce que le fichier soit remis au sélecteur (`rememberExportRun`) ; un échec y reste, avec « Réessayer » (règle 48).

## Vérifier un changement

Les commandes de build et de test sont dans le [README](README.md#compiler-et-tester). Si l'environnement de l'agent ne peut pas joindre Google Maven, pousser la branche et lire les vérifications GitHub Actions de la PR.
