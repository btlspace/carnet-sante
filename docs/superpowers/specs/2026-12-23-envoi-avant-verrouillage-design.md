# Envoi avant verrouillage (B26)

Revue complète du 23 décembre 2026, B26 (gravité moyenne).

## Avant

Une saisie dans un profil partagé, ou en sauvegarde continue, part 10 secondes après l'écriture (`ShareSync`, délai de regroupement).
Le verrouillage annule le calendrier entier (`dropShares`) : avec « Verrouiller immédiatement », ou en quittant l'app juste après un
toucher d'humeur ou de prise, rien ne part avant la prochaine ouverture. La copie annoncée « à jour » n'a pas les dernières saisies ;
un téléphone perdu entre-temps les perd.

## Après

- **L'app passe en arrière-plan** (`stopped`) : ce qui a été écrit et pas encore envoyé part tout de suite (`ShareSync.flush`), au lieu
  de 10 secondes plus tard. Android peut fermer l'app avant.
- **Le carnet se verrouille** (`lock`) : le calendrier s'arrête comme avant, mais avant de fermer le coffre, l'app envoie les profils
  qui ont des opérations en attente (`ShareRunner.unsent`), y compris la suppression que le verrouillage vient de valider (règle 56).
  L'écran est verrouillé tout de suite : l'envoi se fait derrière.
- **Délai borné** : 8 secondes au plus. Passé ce délai, la synchronisation s'arrête avant sa requête suivante (`ShareRunner.stop`),
  2 secondes au plus sont laissées à la requête en cours, puis le coffre se ferme. Ce qui reste part à la prochaine ouverture, comme
  aujourd'hui.
- **Requête encore en vol** : la requête en cours peut finir après la fermeture (délais du réseau de 30 s). Au déverrouillage suivant,
  le calendrier du nouveau coffre ne démarre qu'une fois cet envoi fini, pour que deux envois ne se croisent pas sur le même dossier.
- **Ce que l'envoi a reçu** : si la synchronisation du verrouillage rapporte des changements des autres téléphones, ils comptent pour
  le rappel de sauvegarde et les rappels de prise sont reprogrammés, comme pour un changement local.
- Un partage fermé par un retrait (règle 55) n'est pas attendu : rien n'y part plus.
- La démo ne partage jamais : rien ne change pour elle.

## Choix

- 8 secondes : assez pour un envoi sur un réseau normal (une poussée et une lecture), assez court pour ne pas garder le coffre ouvert
  longtemps après le verrouillage. La clé maîtresse est effacée dès le verrouillage, comme avant ; seule la base reste ouverte.
- L'envoi au verrouillage est une synchronisation complète (envoi, puis lecture des autres téléphones) : c'est la seule voie qui sait
  déjà tout envoyer (pièces jointes, nom, horloge). Le délai borne son coût.
- Aucun changement d'écran : la pastille de fraîcheur ne compte pas encore les saisies en attente (F20, à dessiner d'abord).

## Code

- `core/ShareRunner.kt` : `stop()`, `unsent()`, vérification de l'arrêt avant chaque requête.
- `app/share/ShareSync.kt` : `flush()`, profils écrits et pas encore envoyés.
- `app/CarnetViewModel.kt` : `stopped()` appelle `flush()` ; `lock()` appelle `sendBeforeClose()` avant `prior.close()`.
- Tests : `ShareRunnerTest` (unsent, stop avant et pendant une synchronisation), `ShareSyncTest` (flush).
