# Liens entre éléments — conception

Demande d'Sam (2026-12-01) : pouvoir relier les éléments entre eux, par exemple retrouver sur la fiche d'un médicament toutes les ordonnances qui le contenaient.

Base : Répertoire de la PR #6, où une fiche = un nom écrit dans le carnet.

## Proposé en trois volets

### A. Liens automatiques par le nom (aucune saisie en plus)

Ce que le Répertoire sait déjà relier est montré partout, dans les deux sens :

- **Fiche médicament** : sections « Ordonnances », « Traitements » et « Prises ». Une ordonnance s'y range dès qu'elle nomme le médicament (titre, ou volet B).
- **Fiche soignant** : ses consultations, ordonnances, examens ; **fiche établissement** : ses bilans, examens, et les soignants qui y exercent.
- **Détail d'un élément** (ordonnance, consultation, traitement…) : une section « Liens » avec des boutons vers la fiche du soignant, de l'établissement et de chaque médicament nommé, et pour un traitement l'ordonnance d'origine si elle nomme le même médicament.

### B. Une ordonnance contient plusieurs médicaments

Aujourd'hui une ordonnance n'a qu'un titre. Ajout d'un champ facultatif **« Médicaments prescrits »** : une liste de noms avec suggestions du Répertoire (« Lévothyroxine 75 µg », « Paracétamol 1 g »…). Utile surtout pour une ordonnance importée en PDF, titrée « Ordonnance du 12/11 ». Chaque nom range l'ordonnance sur la fiche du médicament. Depuis l'ordonnance, un bouton « Créer le traitement » pré-remplit un traitement par médicament.

En FHIR, chaque médicament supplémentaire devient un `MedicationRequest` lié à la même ordonnance (`groupIdentifier`), forme standard d'une ordonnance multi-lignes.

### C. Liens libres entre deux éléments (facultatif)

Pour ce que le nom ne suffit pas à relier : une consultation et l'ordonnance qu'elle a produite, une ordonnance et le bilan qu'elle demandait, un examen et son compte rendu PDF.

- Dans le détail d'un élément, « Lier à un autre élément… » ouvre la recherche du carnet (même profil) ; le lien apparaît des deux côtés, avec « Retirer le lien ».
- Stockage : liste `Snapshot.relations` (paires d'identifiants d'éléments), dans le coffre, sauvegardée. La table Room s'ajoute à la migration de la PR #6 (version 2 pas encore publiée). Supprimer un élément retire ses liens.
- Les dossiers de suivi restent le moyen de regrouper beaucoup d'éléments autour d'un sujet ; un lien relie deux éléments précis.

## Hors périmètre

Liens entre profils ; lecture automatique du contenu d'un PDF d'ordonnance (on nomme les médicaments à la main).

## Choix d'Sam (2026-12-01)

A + B. Les liens libres (C) sont remis à plus tard.
