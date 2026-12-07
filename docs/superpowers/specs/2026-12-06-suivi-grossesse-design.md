# Suivi de grossesse — conception

Date : 6 décembre 2026. Demande du mainteneur : « Possibilité d'ajouter une grossesse en cours avec suivi de grossesse. » Périmètre « Suivi complet » choisi par le mainteneur le 6 décembre 2026.

Pour l'apparence, la référence est la maquette (planches « Accueil, grossesse en cours », « Suivi de grossesse », « Étape du suivi », « Saisie d'une grossesse », règle 38 de la planche Système de design).

## Intention

Une personne enceinte note sa grossesse dans son carnet et y retrouve, sans rien calculer, où elle en est (semaines d'aménorrhée, mois, terme prévu) et ce que le suivi français prévoit ensuite. Chaque étape se relie à ce que le carnet sait déjà faire : rendez-vous à prendre ou pris, comptes rendus, bilans, mesures.

## Objectifs

- Déclarer une grossesse en cours en une date.
- Voir le terme et l'avancement sur l'Accueil et sur une page dédiée.
- Voir le calendrier des étapes du suivi, calculé à partir des dates, et noter ce qui est fait.
- Transformer une étape en rendez-vous, ou la relier à un élément du carnet.
- Suivre le poids et la tension depuis le début de la grossesse.
- Clore la grossesse sobrement ; elle devient un antécédent qui garde son historique.
- Mentionner la grossesse en cours dans le résumé de santé.

## Hors périmètre

- Journal quotidien : mouvements du bébé, contractions, symptômes.
- Mesures fœtales, courbes de croissance, hauteur utérine.
- Rappels et notifications propres aux étapes (un rendez-vous créé depuis une étape suit les règles des rendez-vous).
- Vaccins recommandés pendant la grossesse, dépistages conditionnels (diabète gestationnel, etc.) : le professionnel les prescrit, ils se notent comme tout élément du carnet et se relient à la grossesse.
- Carnet de l'enfant après la naissance (un profil se crée déjà à part).

## À éviter absolument

- Tout conseil médical, toute interprétation, toute alerte « en retard » sur une étape : une étape dont la période est passée sans être notée se lit « non renseignée », en encre neutre, jamais en rouille et jamais dans « À surveiller ».
- Tout vocabulaire qui suppose l'issue (« bébé arrive dans… », compte à rebours festif). Le ton reste celui du carnet.
- Une fin de grossesse qui oblige à dire pourquoi.

## Contraintes

- Aucune migration : une grossesse est une `Entry` de catégorie `CONDITION`, ressource FHIR `Condition`, `conditionKind = pregnancy` (valeur déjà présente dans le vocabulaire).
- Tout le calcul est dans `core` (JVM pur, testé), l'interface n'affiche que des résultats.
- Un seul suivi en cours par profil. Proposé seulement sur un profil de personne dont le sexe n'est pas « masculin » ; jamais sur un animal.
- Les étapes sont une table de `core`, datée et sourcée (service-public.gouv.fr, fiche F954, vérifiée le 16 mars 2026), pour pouvoir la réviser.

## Approches envisagées

1. **Antécédent enrichi (retenue).** La grossesse est un antécédent « Grossesse » actif, avec une extension qui porte les dates et l'état des étapes. Les rendez-vous et éléments sont de vraies entrées reliées par les liens existants (`related`). Sans migration, exportable, cohérent avec « Antécédents › Actuels / Passés ».
2. **Nouvelle catégorie `PREGNANCY`.** Plus visible dans le code, mais touche toutes les listes exhaustives de catégories (thème, export, filtres, historique) pour un objet qui n'existe qu'en un exemplaire. Écartée.
3. **Dossier « Grossesse » avec dates.** Les dossiers regroupent déjà des éléments, mais ne sont ni datés ni exportés en FHIR, et le dossier resterait à remplir à la main. Écartée ; rien n'empêche de classer aussi les éléments dans un dossier.

## Dates et calculs (`core/Pregnancy.kt`)

L'utilisatrice saisit **une** date, selon ce qu'elle connaît :

| Elle connaît | Début de grossesse (DG) |
|---|---|
| la date des dernières règles (DDR) | DDR + 14 jours |
| la date de début de grossesse | cette date |
| le terme prévu | terme − 9 mois |

- La date gardée est le **début de grossesse** ; la base de saisie est gardée pour réafficher le formulaire tel quel.
- Terme prévu = DG + 9 mois (convention française, 41 SA).
- Semaines d'aménorrhée à la date *j* : jours écoulés depuis DG − 14 jours, en semaines et jours (« 22 SA + 3 j »).
- Mois de grossesse : nombre de mois entamés depuis DG (1 à 9, puis « terme dépassé » après le terme).
- Trimestres : mois 1 à 3, 4 à 6, 7 à 9.
- Bornes de saisie : DG au plus tôt 10 mois avant aujourd'hui, au plus tard aujourd'hui ; un terme saisi est entre aujourd'hui − 1 mois et aujourd'hui + 9 mois. Hors bornes, message sous le champ.

## Étapes du suivi

Chaque étape a un code stable, un libellé, une période (calculée) et une ligne d'explication.

| Code | Étape | Période |
|---|---|---|
| `consult-1` | 1re consultation prénatale | avant la fin du 3e mois |
| `declaration` | Déclaration de grossesse | avant la fin du 3e mois |
| `bilan-1` | Bilan sanguin du début de grossesse | avant la fin du 3e mois |
| `echo-1` | Échographie du 1er trimestre | 11 SA à 13 SA + 6 j |
| `epp` | Entretien prénatal précoce | dès que possible, avant la fin du 4e mois |
| `consult-2` | 2e consultation prénatale | 4e mois |
| `dentaire` | Examen bucco-dentaire | à partir du 4e mois |
| `consult-3` | 3e consultation prénatale | 5e mois |
| `echo-2` | Échographie du 2e trimestre | 20 SA à 25 SA |
| `consult-4` | 4e consultation prénatale | 6e mois |
| `bilan-6` | Bilan sanguin du 6e mois | 6e mois |
| `consult-5` | 5e consultation prénatale | 7e mois |
| `echo-3` | Échographie du 3e trimestre | 30 SA à 35 SA |
| `preparation` | Préparation à la naissance | à partir du 7e mois |
| `consult-6` | 6e consultation prénatale | 8e mois |
| `anesthesie` | Consultation d'anesthésie | 8e mois |
| `consult-7` | 7e consultation prénatale | 9e mois |
| `postnatal-entretien` | Entretien postnatal précoce | 4 à 8 semaines après la naissance |
| `postnatal-examen` | Examen postnatal | dans les 8 semaines après la naissance |

Les deux dernières se calculent à partir de la date de naissance si la grossesse est close avec « Naissance », sinon à partir du terme prévu (repère). Elles disparaissent si la grossesse est close sans « Naissance ».

**État d'une étape**, dans cet ordre de priorité :

1. *Sans objet* : écartée par l'utilisatrice.
2. *Faite* : cochée (date facultative), ou reliée à un élément daté d'aujourd'hui ou d'avant.
3. *Rendez-vous pris* : reliée à un rendez-vous daté dans le futur.
4. *Rendez-vous à prendre* : reliée à un rendez-vous « à prendre ».
5. *En cours* : aujourd'hui est dans la période.
6. *À venir* : la période n'a pas commencé.
7. *Non renseignée* : la période est passée.

La « prochaine étape » de l'Accueil est la première étape non faite, dans l'ordre : rendez-vous pris le plus proche, sinon étape en cours, sinon étape à venir. La page n'a pas de section « Prochaines étapes » : le trimestre en cours est déplié (règle 18, rien n'est répété).

**Actions sur une étape** (feuille du bas) :

- « Prendre rendez-vous » : ouvre la saisie d'un rendez-vous « à prendre », objet et échéance (fin de la période) préremplis ; à l'enregistrement, le rendez-vous est relié à la grossesse et à l'étape. Il apparaît dans « À venir » comme tout rendez-vous.
- « C'est fait » : coche l'étape, à la date du jour, modifiable.
- « Relier un élément du carnet » : le sélecteur de lien existant (règle 21) ; l'élément est relié à la grossesse et à l'étape.
- « Sans objet » : l'étape passe en bas de son trimestre, grisée ; « Rétablir » l'annule.

## Données

`Entry` : catégorie `CONDITION`, titre « Grossesse », `date` = début de grossesse, ressource `Condition` avec `clinicalStatus = active` et le code de l'antécédent « Grossesse ».

Extension `https://carnet.invalid/fhir/StructureDefinition/pregnancy` (même base que les autres extensions du carnet) :

- `start` (`valueDate`) : début de grossesse.
- `basis` (`valueCode`) : `lmp`, `conception` ou `due`.
- `babies` (`valueInteger`) : 1 par défaut.
- `step`, répétée : sous-extensions `code` (`valueCode`), `state` (`valueCode` : `done` ou `skipped`, absent sinon), `date` (`valueDate`, facultative), `entry` (`valueReference`, « Encounter/id », résolue comme les références des rendez-vous).
- À la clôture : `clinicalStatus = resolved`, `abatementDateTime` = date de fin, sous-extension `outcome` (`valueCode` `birth`, absente sinon). Une note libre va dans les notes de l'entrée.

Dans `ClinicalInput.details`, ces valeurs voyagent sous les clés `pregnancyStart`, `pregnancyBasis`, `pregnancyBabies`, `pregnancySteps` (une étape par ligne : `code|state|date|ref`), `pregnancyOutcome`.

Un élément relié à une étape est aussi relié à la grossesse par `related` : la section « Éléments liés » et la suppression d'un élément (qui retire ses liens) fonctionnent sans code nouveau. Une référence d'étape qui ne se résout plus est ignorée.

Validation (`Snapshot.validate`) : au plus une grossesse active par profil ; aucune sur un profil animal.

Un antécédent « Grossesse » saisi par le formulaire ordinaire des antécédents (grossesse passée) reste un antécédent simple, sans suivi.

## Écrans

- **Ajouter.** « Grossesse » dans la feuille « Ajouter au carnet », absente pour un animal, un profil masculin ou une grossesse déjà en cours.
- **Saisie d'une grossesse.** Formulaire plein écran (règle 10) : « Je connais » en trois segments, la date, le récapitulatif calculé (début, terme, avancement aujourd'hui), nombre de bébés, suivie par (soignant, facultatif), notes.
- **Accueil.** Section « Grossesse » au-dessus de « À venir » : avancement, terme, barre des trois trimestres, prochaine étape. Toucher ouvre la page.
- **Suivi de grossesse.** Page de détail (règle 19) : bandeau ambre (couleur des antécédents), calendrier par trimestre (le trimestre en cours déplié), poids et tension depuis le début (mesures existantes, lien vers Suivi), éléments liés, informations, source des repères, « Fin de grossesse ».
- **Fin de grossesse.** Feuille : date (aujourd'hui par défaut), case « Naissance » facultative, note facultative. La page reste consultable depuis Antécédents › Passés, sans « Prochaines étapes » une fois les étapes postnatales passées.
- **Antécédents.** La grossesse en cours apparaît dans « Actuels » et ouvre la page de suivi.

## Résumé de santé

Dans la section des antécédents du résumé : « Grossesse en cours · terme prévu le 14 avr. 2027 (22 SA + 3 j au 6 déc. 2026) ». Une grossesse close y figure comme tout antécédent passé. La mise en page du PDF appartient au chantier de l'export ; ce chantier fournit la ligne (`Pregnancy.summaryLine`).

## Tests

- `core` : conversions de dates aux trois bases, SA, mois, trimestres, bornes ; période de chaque étape ; chaque état d'étape ; aller-retour extension FHIR ; validation (deux grossesses actives, animal) ; clôture ; ligne du résumé.
- Application : test d'interface de la page (étape cochée, étape transformée en rendez-vous), dans le job `device`.

## Laissé à l'implémentation

Noms internes, découpage des composables, textes d'aide exacts des étapes (une ligne chacun, descriptifs, sans conseil).
