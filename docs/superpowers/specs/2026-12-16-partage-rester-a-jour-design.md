# Profil partagé : rester à jour — conception

Date : 16 décembre 2026. Demande du mainteneur : sur un profil partagé, tirer l'écran vers le bas pour récupérer le contenu, et l'app doit surveiller régulièrement les mises à jour distantes quand elle est ouverte. Maquette validée par le mainteneur (« Je valide », 16 décembre 2026) : page « Partage d'un profil », rangée « Profil partagé : rester à jour », écrans AccueilPartage, AccueilPartageTirer, AccueilPartageNouveau, AccueilPartageHorsLigne et PartageActif, **règle 50** de la planche « Système de design ». L'apparence est celle de la maquette ; ce document décrit le comportement et ses raisons. Suite de [la conception du partage](2026-12-15-synchro-profil-design.md).

## Avant

Le partage se synchronisait au déverrouillage, toutes les 5 minutes et 10 secondes après une saisie, sans rien montrer hors de « Partage du profil ». Revenir dans l'app ou changer de profil ne déclenchait rien, et la synchro continuait pendant le délai de verrouillage, app en arrière-plan.

## Quand l'app vérifie

`ShareSync` (app) ordonne les synchros, toujours dans la session déverrouillée :

| Moment | Profil vérifié |
| --- | --- |
| Ouverture du coffre | tous les profils partagés |
| Retour dans l'app (`onResume`) | le profil affiché, puis ceux dont le tour est passé |
| Changement de profil | le nouveau profil affiché |
| Toutes les minutes | le profil affiché |
| Toutes les 5 minutes | les autres profils partagés |
| 10 secondes après la dernière saisie | le profil modifié (même si l'app vient de passer en arrière-plan : c'est l'envoi de la saisie de l'utilisateur) |
| Tirer vers le bas, « Réessayer », « Synchroniser maintenant » | le profil affiché, tout de suite |

- **Jamais en arrière-plan** : `onStop` met l'ordonnancement en pause, `onResume` le relance. Pas de WorkManager (la clé du coffre exige l'utilisateur).
- **Recul après échec** : après 1, 2 puis 3 échecs de suite, le profil est revu 1, 2 puis 5 minutes plus tard, jamais plus tôt que sa période normale. Un succès remet le compteur à zéro.
- Une vérification qui ne trouve rien coûte une liste de dossier sur le stockage (gratuite pour un dossier du téléphone).
- Les synchros ne se chevauchent jamais. `ShareSync.running` dit quel profil est en cours.

## Ce que l'utilisateur voit

- **Pastille de fraîcheur** sous la date d'Accueil et sous le titre de Suivi et de Carnet, seulement pour un profil partagé (jamais en démo) ; elle ouvre « Partage du profil ». Textes (`ShareLabels.freshness`, testés) : « À jour · vérifié il y a 1 min », « Synchronisation… », « Hors ligne · à jour il y a 3 h », « À vérifier · à jour il y a 2 h » (autre échec : la page du partage dit lequel), « Pas encore synchronisé ».
- **Tirer vers le bas** (indicateur rond du système, `PullToRefreshBox`) sur Accueil, Suivi, Carnet et la liste d'une rubrique d'un profil partagé. L'indicateur reste jusqu'à la fin de la synchro. Le geste n'existe pas sur un profil non partagé.
- **Nouveautés** : quand une synchro apporte des lignes changées par un autre téléphone, un bandeau teinté sous la bande d'Accueil dit « 2 nouveautés reçues » et « Téléphone de Lou : une prise, une température ». Il s'efface au toucher ou après 30 secondes ; « Voir » ouvre l'Historique du Carnet. L'élément reçu porte l'étiquette « Nouveau · Téléphone de Lou » dans « Aujourd'hui » (prises), l'Historique et la liste de sa rubrique.
- **Hors ligne** : quand le stockage est injoignable (serveur introuvable, pas de connexion, pas de réponse), le bandeau gris « Stockage injoignable · Vos saisies restent ici et partiront au retour de la connexion. » avec « Réessayer ». Ton neutre, jamais rouille.
- **Partage du profil** : l'état dit « À jour · vérifié il y a 1 min », et sous « Synchroniser maintenant » : « Vérifié toute seule chaque minute tant que l'app est ouverte, et dès que vous y revenez. Rien en arrière-plan. »

## Comment on sait ce qui est nouveau

`ShareNews.between` (core) compare les horodatages des champs avant et après la fusion d'une synchro : un champ dont l'horodatage a changé et qui vient d'un autre téléphone (l'identifiant du téléphone est dans l'horloge hybride) rend sa ligne nouvelle, attribuée au téléphone de son dernier changement. Les liens et les suppressions ne sont pas des nouveautés. `ShareRunner` appelle `received` après chaque fusion enregistrée qui en apporte. Rien n'est stocké : les nouveautés vivent dans l'état de l'écran.

`ShareStatus.offline` distingue un échec réseau des autres (`ShareRunner.offline`), pour la pastille et le bandeau.

## Choix de conception à confirmer

- La minute, et pas de réglage de fréquence.
- « Vu » pour l'étiquette « Nouveau » : elle tombe quand on quitte le profil ou quand l'app passe en arrière-plan. Elle n'est pas gardée d'une session à l'autre.
- Le bandeau des nouveautés et celui du hors ligne sont seulement sur Accueil (comme sur la maquette) ; la pastille est sur les trois onglets.
- La saisie en attente part encore 10 secondes après, même si l'app vient de passer en arrière-plan.
- Une mesure est nommée « une mesure » dans le bandeau (la maquette dit « une température »).
