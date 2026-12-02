# Enrichir l'affichage des données Health Connect — design

Retour d'Sam (test sur téléphone, 2026-12-02) : les pas et la SpO₂ ne remontent pas ; les activités n'ont ni nom ni type ;
aucun détail du sommeil hormis la durée (pas de courbe par nuit) ; pareil pour le cœur. Il veut aussi « quelques petites stats »
sur les activités. (Les captures d'écran et les stocks de traitements sont traités dans un autre fil.)

## 1. Pas et SpO₂

**Cause probable des pas absents.** `readDaily` soustrait les pas écrits par l'app en relisant l'agrégat filtré sur le paquet de
l'app (`DataOrigin(context.packageName)`). Quand l'app n'a jamais rien écrit dans Health Connect, ce filtre ne correspond à aucune
application connue et Health Connect peut l'ignorer : l'agrégat « de l'app » vaut alors le total, `withoutOwn` met chaque jour à 0
et le retire, et `cleared` efface tous les jours. La fréquence cardiaque, lue par le même code sans cette soustraction, s'affiche.
Pas de téléphone pour le confirmer : la correction ne dépend pas de la cause exacte.

**Correction.** La soustraction n'a lieu que si le coffre contient des pas publiés par l'app pour ce profil
(`DailySummary.hasOwnSteps`). Sinon les totaux sont gardés tels quels.

**SpO₂.** Le code de lecture et d'affichage est correct sur le papier ; la cause n'est pas visible sans téléphone. On ajoute un
**diagnostic** : à chaque synchronisation, le nombre d'éléments lus par type (`SyncConfig.lastCounts`, -1 = non autorisé) ; la
section Health Connect des réglages l'affiche (« SpO₂ : 0 mesure lue », « Pas : non autorisé »). Sam pourra dire ce qu'il voit.

## 2. Activités (séances)

- Nom : le titre de la séance donné par l'app source, sinon le type en français (« Course à pied », « Vélo », « Natation »…).
  Les séances déjà lues (titre générique « Séance d'activité ») prennent le libellé de leur type à l'affichage.
- Type : `exerciseType` déjà stocké dans l'extension ; table des types Health Connect → libellé français + petite icône Material.
- Calories et distance : nouvelles autorisations de lecture `ActiveCaloriesBurned`, `TotalCaloriesBurned`, `Distance`
  (demandées avec la lecture des séances). Après la lecture des séances, pour chaque séance sans mesures (au plus 120 par
  synchro, les plus récentes d'abord), un `aggregate` sur l'intervalle de la séance, filtré sur l'app source, donne les calories
  actives (sinon totales) et la distance, gardées dans l'extension (`activeCalories`, `totalCalories`, `distance`, `metrics: true`).
- Écran Séances : par période, nombre de séances, durée totale, calories totales, moyenne par semaine ; répartition par type
  (icône, libellé, nombre, durée) ; chaque ligne d'historique montre icône, nom, date et source, durée · kcal · km.

## 3. Sommeil

- L'historique du sommeil (écran Mesures) liste des **nuits** (pas des sessions) ; une nuit s'ouvre sur un écran de détail :
  hypnogramme (Éveil, Paradoxal, Léger, Profond au fil de la nuit), coucher et lever, temps endormi / au lit, barre des phases.
- Stats sur la période : durée moyenne endormie, heure moyenne de coucher et de lever, part moyenne de sommeil profond et paradoxal.

## 4. Cœur

- Les résumés journaliers gardent déjà moyenne, min. et max. : la ligne d'un jour affiche « moy. 72 · 54–131 bpm ».
- Un jour s'ouvre sur sa courbe : lue **à la demande** dans Health Connect (agrégat par tranches de 10 minutes : moyenne, min.,
  max.), non stockée dans le coffre. Si Health Connect n'est pas disponible, pas associé à ce profil ou ne donne rien, une phrase
  le dit ; le résumé du jour reste affiché.

## Hors périmètre

Pas par heure, fréquence cardiaque au repos, VO₂ max, cartes de parcours.
