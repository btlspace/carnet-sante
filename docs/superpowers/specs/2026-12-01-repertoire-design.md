# Répertoire : soignants, établissements et médicaments — conception

Demande d'Sam (2026-12-01) : un référentiel des médecins, établissements et médicaments. On saisit un nom une fois, on le retrouve aux saisies suivantes, et on peut étoffer la fiche plus tard (coordonnées, cachets restants). **Compléter la fiche n'est jamais obligatoire : le nom suffit.**

Base de code : branche de la PR #5 (Journal, navigation Carnet · Mesures · Journal · Suivis, profil via le nom en haut).

Aujourd'hui : le soignant est un texte libre par saisie (`Entry.practitioner`), il n'existe ni établissement ni fiche médicament, et aucun stock n'est suivi.

## Ce que voit Sam

### 1. À la saisie : un champ qui se souvient

Le champ « Prescrit par », « Laboratoire », « Centre ou praticien »… devient un champ avec suggestions :

- en tapant « mar », il propose « Dr Martin · Généraliste » et « Laboratoire Marceau » (soignants et établissements, les plus utilisés d'abord) ;
- choisir une suggestion relie la saisie à la fiche ;
- taper un nom nouveau et enregistrer suffit : la fiche existe **avec ce seul nom**, sans question ni formulaire en plus. Le type (soignant ou établissement) est deviné du nom (« Dr », « Laboratoire », « Clinique »…) et de la rubrique ; il se change dans la fiche.

Même principe pour le **nom du médicament** d'un traitement, d'une ordonnance ou d'une prise ponctuelle : suggestions depuis les fiches médicament, création silencieuse sinon.

Les noms proches sont reconnus (majuscules, accents, « Dr » / « Docteur ») pour éviter les doublons ; s'il en existe quand même, la fiche propose « Fusionner avec… ».

### 2. Le Répertoire

Accès : une carte **« Répertoire »** dans le Carnet, sous les Rubriques, avec trois lignes :

```
RÉPERTOIRE
 [stéthoscope]  Soignants          4 fiches        >
 [bâtiment]     Établissements     2 fiches        >
 [pilule]       Médicaments        3 fiches · 1 stock bas   >
```

Aucun onglet de plus dans la barre (Sam trouve déjà la différence entre onglets peu claire).

Chaque liste : recherche, tri par nom, bouton « Ajouter ». Une fiche avec seulement un nom s'affiche normalement, avec un lien discret « Compléter la fiche ».

### 3. Les fiches (tous les champs sont facultatifs sauf le nom)

**Soignant** : nom, spécialité (même liste que les consultations), téléphone, e-mail, adresse, établissement d'exercice (lien vers une fiche établissement), notes.
Actions : Appeler, Écrire, Itinéraire (ouvrent le téléphone, la messagerie, l'application de cartes). Section « Dans le carnet » : consultations, ordonnances, examens, traitements reliés, du plus récent au plus ancien.

**Établissement** : nom, type (hôpital, clinique, cabinet, laboratoire, imagerie, pharmacie, autre), téléphone, adresse, horaires ou notes. Sections « Soignants » (ceux qui y exercent) et « Dans le carnet ».

**Médicament** : nom (tel que sur la boîte, par exemple « Doliprane 1000 mg »), forme (comprimé, gélule, sachet, ml, bouffée, autre), notes. Bloc **Stock** :

```
STOCK
 18 comprimés restants · environ 9 jours        (2 par jour)
 [ + Nouvelle boîte ]   [ Corriger le compte ]
```

Sections « Traitements » et « Dernières prises ».

### 4. Les cachets restants

- Le stock n'est pas une valeur modifiée à chaque prise mais **un calcul** : dernier comptage (« Corriger le compte » : 30 comprimés le 1er décembre) + boîtes ajoutées depuis − prises marquées « Prise » depuis. Supprimer ou corriger une prise corrige donc le stock tout seul, y compris les réponses données depuis une notification et intégrées au déverrouillage.
- Une prise décompte sa dose quand elle est chiffrée : « 1 comprimé » → 1, « 2 » → 2, « 1/2 comprimé » → 0,5. Une dose non chiffrée (« 1 à 2 comprimés ») ne décompte rien, et la fiche le signale.
- Tant qu'aucun comptage n'a été saisi, il n'y a pas de stock : la fiche propose simplement « Indiquer le nombre restant ».
- **Autonomie** : avec les heures de prise des traitements en cours, l'application estime le nombre de jours restants.
- **Alerte avant rupture** : quand il reste 7 jours ou moins (réglable dans la fiche), un badge « Stock bas » apparaît sur la carte Médicaments du Journal et dans le Répertoire, et une notification est programmée pour ce jour-là. Comme les rappels, elle est **discrète par défaut** (« Pensez à renouveler un médicament », sans nom), seule une date est écrite hors du coffre.

### 5. Les noms déjà saisis

Il n'y a rien à convertir : une fiche est simplement un nom écrit dans le carnet. Les soignants déjà saisis et les médicaments des traitements et prises apparaissent donc dans le Répertoire dès la mise à jour, données importées comprises.

## Décisions techniques

1. **Stockage dans le coffre**, comme le reste : nouvelle liste `Snapshot.directory` de `DirectoryItem` (id, type `PRACTITIONER` / `ORGANIZATION` / `MEDICATION`, nom, anciens noms, champs facultatifs, profil pour les médicaments, comptages de stock), qui ne contient **que ce qui a été ajouté** à une fiche. Champ avec valeur par défaut : les anciennes sauvegardes `.csbk` se relisent sans conversion. Base Room en version 2 : la migration ajoute la table `directory`, vide.
2. **Portée** : soignants et établissements sont **partagés par toute la famille** (un même généraliste pour tous les profils). Les médicaments sont **propres à un profil** (le stock est la boîte de quelqu'un).
3. **Lien saisie → fiche par le nom** : une saisie appartient à la fiche dont le nom (ou un ancien nom) correspond, sans tenir compte des majuscules, des accents ni de « Dr ». Aucune saisie n'est réécrite : renommer une fiche garde l'ancien nom comme alias, fusionner deux fiches en garde les deux noms, supprimer une fiche efface ses détails mais le nom reste listé tant qu'une saisie le porte.
4. **FHIR** : l'export ajoute des ressources `Practitioner` et `Organization` pour les fiches complétées et les saisies les référencent (`reference` + `display`), donc un médecin qui lit l'export voit les coordonnées (une consultation ne référence qu'un soignant, FHIR ne permettant pas d'y mettre un établissement). Le stock reste une donnée de l'application, gardée dans les sauvegardes, ni exportée en FHIR ni publiée vers Health Connect.
5. **Suppression d'un profil** : ses fiches médicament partent avec lui ; les soignants et établissements restent.
6. **Cohérence visuelle** : mêmes briques que le Carnet et le Journal (`CarnetCard`, `ListRow`, `SectionLabel`, `SuggestField`, formulaires plein écran, `IconBadge`). Teintes : soignants et établissements en ambre (comme les consultations), médicaments en violet (comme les traitements). Le rouille reste réservé à ce qui demande une action : ici, le badge « Stock bas ».

## Hors périmètre (V1)

Annuaire national (RPPS, base publique des médicaments) : demanderait une connexion réseau, ce que l'application évite. Date de péremption des boîtes. Partage d'une fiche par SMS ou vCard. Ordonnance qui alimente le stock automatiquement.

## Points à confirmer par Sam

1. Accès au Répertoire par une carte dans le Carnet (proposé), plutôt qu'une icône en haut à côté du nom.
2. Soignants et établissements partagés entre les profils, médicaments propres à chaque profil.
3. Alerte de stock à 7 jours, avec une notification discrète.
