# Mode démo

Demande d'Sam (4 décembre 2026) : préparer un mode démo pour essayer l'application avec des données fictives, et le proposer dès la présentation du premier lancement. Apparence : maquette « Maquette Carnet santé », rangée « Découvrir : mode démo » (planches « Présentation : essayer la démo », « Accueil en mode démo », « Quitter la démo »), règle 29. Maquette version 66 validée par Sam le 4 décembre.

## Comportement

- **Entrée.** Première page de la présentation : « Essayer avec des données fictives », sous « Commencer ». On y revient par Réglages › « Revoir la présentation ».
- **Données.** `DemoData.snapshot(aujourd'hui, fuseau)` (module `core`) : la famille de la maquette, Camille Martin (39 ans), Léo (8 ans) et le chat Filou. Hypothyroïdie suivie (traitement avec rappel, prises des 14 derniers jours, bilans, échographie, ordonnance, dossier « Thyroïde »), allergies, vaccins dont un rappel dans 12 jours, mesures, pas et sommeil, humeur et notes de sommeil, deux rendez-vous à venir dont un avec une liste « À préparer », soignants et établissements, vétérinaire. Tout est daté autour du jour d'ouverture. Numéros en 01 99 00 (plage réservée à la fiction), adresses e-mail en example.org.
- **Isolation.** La démo vit dans son propre coffre chiffré (`carnet-demo`, à côté du dossier du coffre réel, clé dérivée de la clé maîtresse pour cet usage seul). Le coffre réel est fermé, jamais lu ni modifié pendant la démo. `VaultRepository.demo` marque le coffre démo.
- **Ce qui est coupé.** Health Connect (synchronisation, réglages, fréquence cardiaque), export et sauvegarde (toutes les boîtes d'export répondent par un message), restauration et imports (FHIR, PDF, PDF joint à une fiche, partage vers l'application), notifications de rappel et alertes de stock ou de vaccin, compteur de modifications de la sauvegarde. Les réponses données depuis une notification du vrai carnet attendent dans leur file et le rejoignent après la démo.
- **Préparation interrompue.** Le carnet d'exemple n'est marqué « rempli » (`demo_seeded`) qu'une fois écrit : si l'application est verrouillée ou tuée avant, le déverrouillage suivant le remplit à nouveau. Une démo que le visiteur a vidée reste vide.
- **Signal.** Un bandeau « Mode démo · Données fictives, séparées de votre carnet » reste sous la barre, aux couleurs inverses du thème, avec « Quitter ».
- **Sortie.** « Quitter » ouvre « Quitter la démo ? » ; « Commencer mon carnet » efface le coffre démo, rouvre le vrai coffre et relance la présentation. Verrouiller pendant la démo la rouvre au déverrouillage (l'état est dans les préférences, hors du coffre, comme la présentation).
- **Pannes.** Si la démo ne s'ouvre pas, le mode démo est coupé et le carnet se verrouille : le déverrouillage suivant ouvre le vrai carnet.

## Captures publiques

Les données de la démo sont celles de la maquette : elles servent aussi aux captures d'écran si le dépôt devient public.
