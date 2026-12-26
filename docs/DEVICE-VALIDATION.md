# Validation sur appareil

Ces scénarios complètent les tests automatisés ; ils ne sont pas déclarés réussis sans exécution sur appareil.

## Matrice
- Android 12/13 avec application Health Connect installée puis absente.
- Android 14+ avec Health Connect système ; permissions historiques disponibles puis refusées.
- Verrouillage système par code et biométrie forte ; rotation, écran éteint, arrière-plan, mort du processus.

## Scénarios d'acceptation
1. Créer Alice puis Lou, ajouter une tension à Alice et un vaccin à Lou ; aucun filtre/export/dossier ne mélange les profils.
2. Créer « Genou droit », ajouter consultation, ordonnance PDF, IRM PDF et résultat ; associer un résultat à deux dossiers sans duplication.
3. Exporter JSON FHIR et ZIP, réimporter deux fois ; vérifier absence de doublons et choix explicite pour valeurs modifiées.
4. Importer un Bundle multipatient et des références croisées ; affectation explicite et rejet des liens interpatients.
5. Tester PDF vide, tronqué, protégé par mot de passe, limite de taille ; conserver un coffre utilisable après erreur.
6. Sauvegarder, restaurer dans une installation neuve ; mauvais mot de passe, archive tronquée, appareil sans biométrie, clé invalidée.
7. Mettre le carnet en arrière-plan avec un PDF ouvert ; écran masqué et nouveau déverrouillage obligatoire. Vérifier fichiers/cache privés, absence de contenu médical dans logcat.
8. Associer HC à Alice, afficher Lou, synchroniser : les données restent à Alice. Refuser certains types, révoquer l'accès, réessayer une écriture interrompue.
9. Modifier/supprimer une mesure publiée ; respecter propriété des enregistrements et confirmation pour suppression HC. Expirer un jeton, reprendre sans doublons.
10. Comparer pas/sommeil aux agrégats HC avec deux applications sources superposées ; vérifier période autorisée et fuseaux.
11. Après restauration, reconfirmer HC ; aucune republication globale spontanée.
12. TalkBack, police 200 %, thème sombre, petit écran, mode avion ; vérifier parcours complet et messages d'erreur.
13. Exporter → « Humeur, sommeil et prises », humeur, par semaine, PDF puis CSV : fichiers enregistrés, contenu conforme à l'écran ; les périodes sans donnée sont omises, et seule une plage sans aucune donnée affiche « Aucune note… ».
14. Exporter → « Humeur, sommeil et prises » avec une date de début postérieure à la date de fin : message d'erreur et bouton « Choisir la destination » désactivé. Exporter le carnet détaillé en PDF : aucune note d'humeur n'y figure.
15. Profil associé à Health Connect avec lecture du sommeil, nuit écrite par une montre avec phases : la carte Nuit dernière affiche durée et phases après synchronisation ; une note s'enregistre et ressort dans l'export Sommeil par semaine.
16. Accueil → toucher un visage de « Comment allez-vous aujourd'hui ? » ; dans le formulaire, toucher une seule fois le curseur Stress (non renseigné) vers 7 sans glisser : la valeur affichée et enregistrée est 7, pas 0. Toucher tout à gauche : 0.
17. Navigation : trois onglets (Accueil, Suivi, Carnet), l'application s'ouvre sur Accueil. Sur l'accueil de Suivi ou de Carnet, le bouton Retour d'Android ramène à Accueil ; sur Accueil, il quitte l'application. Les dossiers de suivi s'ouvrent depuis la carte « Dossiers de suivi » du Carnet (vue Résumé) ; la flèche et le bouton Retour d'Android ramènent au Carnet. Toucher le nom en haut de l'écran : le menu montre le profil affiché, les autres profils, « Ajouter un profil » et « Réglages ». « Voir le profil » et « Réglages » ouvrent chacun leur page en plein écran ; la flèche et le bouton Retour d'Android ramènent à l'onglet affiché. Sur l'Accueil, l'alerte de sauvegarde garde son titre entier, avec « Sauvegarder » et « Plus tard » dessous. Installation neuve sans profil : « Réglages et sauvegardes » permet de restaurer une sauvegarde. Un rappel touché pendant que la page du profil est ouverte affiche l'onglet Accueil.
18. Pendant l'ouverture du coffre (juste après l'empreinte), passer à une autre appli, verrouillage « Immédiatement » : au retour, le déverrouillage est redemandé ; avec « Après 1 minute », le coffre est verrouillé au retour après plus d'une minute.
19. Partage Nextcloud clé en main, deux téléphones et un compte Nextcloud 29 ou plus : sur le premier, « Se connecter à Nextcloud », se connecter dans le navigateur, revenir dans l'application, partager un profil ; le second le rejoint en scannant seulement le QR code. Modifier sur les deux, provoquer un conflit, passer en mode avion puis revenir : tout converge sans perte. Dans Nextcloud, vérifier que le dossier `Carnet santé/{espace}` a un lien public protégé par mot de passe, avec droits de lecture et d'écriture et sans repartage, et que le QR code ne contient ni identifiant ni mot de passe de compte. Supprimer le lien dans Nextcloud : le second téléphone affiche le message sur le lien et garde sa copie. Révoquer le mot de passe d'application : le premier téléphone affiche son message. Recommencer avec un compte qui se connecte par son adresse e-mail (identifiant différent de l'adresse) : le partage se crée dans le dossier de ce compte. Renommer un téléphone : l'autre affiche le nouveau nom après sa synchronisation.
20. Connexion Nextcloud annulée avec « Annuler » : l'attente s'arrête et plus aucune requête n'est envoyée. La laisser 20 minutes sans valider : elle s'arrête avec un message. Verrouiller le carnet pendant l'attente : elle s'arrête aussi.
21. Partage WebDAV : le QR code ne contient que la clé ; le second téléphone saisit son propre accès à un dossier partagé avec son compte, puis rejoint. Un serveur qui refuse `If-None-Match: *` sur `PUT` est signalé et n'écrase rien (Nextcloud et Apache `mod_dav` le respectent). Un identifiant ou un mot de passe faux affiche un message clair sans rien appliquer.
22. Partage par dossier du téléphone, deux téléphones avec Syncthing (puis FolderSync vers un stockage WebDAV ou en ligne) sur un dossier choisi : partager, rejoindre une fois les fichiers arrivés (rejoindre avant affiche le message « Aucun partage » et ne stocke rien), modifier sur les deux. Mode avion sur les deux téléphones, Syncthing sur le Wi-Fi local : la synchro continue, et l'inspecteur réseau n'affiche aucune requête de Carnet Santé. Une copie `.sync-conflict-` et une copie ` (1)` laissées dans le dossier ne changent rien. Une application de stockage en ligne qui garde les fichiers seulement dans le nuage : la synchro attend les fichiers sans erreur, puis aboutit une fois le dossier rendu disponible hors connexion. Un nom temporaire commençant par un point, listé par `ExternalStorageProvider`, n'est jamais lu comme un paquet. Redémarrer le téléphone : l'accès au dossier est conservé.
23. Dossier supprimé ou autorisation retirée (dossier effacé, application du fournisseur désinstallée, autorisations réinitialisées) : le message du dossier révoqué s'affiche, la copie locale reste, et « Choisir le dossier » reprend le même partage et resynchronise.
24. Quitter un partage : le profil reste sur le téléphone et rien n'est effacé du stockage. Rejoindre ensuite le même partage est refusé avec le message qui demande de supprimer d'abord la copie du profil ; après la suppression, rejoindre fonctionne. Un profil partagé associé à Health Connect sur les deux téléphones : une synchronisation complète de Health Connect sur l'un ne désactive aucune mesure importée par l'autre. En mode démo, aucun partage ne démarre et l'inspecteur réseau n'affiche aucune requête. Sans partage, aucune requête réseau n'est émise.

## Rappels de médicaments
- [ ] Traitement en cours, rappel discret à H+2 min, écran éteint : notification « Rappel de prise · Prévue à HH:MM », aucun nom visible sur l'écran verrouillé.
- [ ] `adb shell dumpsys deviceidle force-idle` puis attente de l'heure : la notification arrive (heure exacte autorisée) ou à quelques minutes près (refusée, avis dans Réglages).
- [ ] « Pris » sur la notification, coffre verrouillé, puis déverrouillage : une prise apparaît dans « Aujourd'hui » d'Accueil, une seule même après un second « Pris ».
- [ ] « Plus tard » : la notification revient 10 minutes après.
- [ ] Rappels à 08:00 et 08:30 : « Plus tard » sur 08:00, puis prise de 08:30 notée dans « Aujourd'hui » d'Accueil : le rappel de 08:00 revient quand même 10 minutes après ; noter la prise de 08:00 dans Accueil annule son « Plus tard ».
- [ ] Rappels à 08:00 et 08:05 d'un même traitement : « Plus tard » sur 08:00, puis « Plus tard » sur 08:05 : les deux reviennent, chacun 10 minutes après son « Plus tard » ; noter la prise de 08:05 n'annule pas celui de 08:00.
- [ ] Redémarrage du téléphone, puis changement manuel de fuseau horaire : le rappel suivant sonne à l'heure locale prévue.
- [ ] Traitement passé à « Suspendu » ou supprimé : plus de notification.
- [ ] Notifications refusées : nom en haut de l'écran → Réglages → « Rappels de médicaments » l'indique avec un bouton pour corriger.
- [ ] `adb shell run-as fr.carnetsante cat shared_prefs/carnet_reminders.xml` en mode discret : ni nom de médicament ni prénom.
- [ ] Heure exacte refusée, appli ouverte entre l'heure prévue et l'arrivée tardive du rappel : le rappel arrive quand même.
- [ ] Rappel manqué téléphone éteint : affiché une seule fois après le redémarrage s'il a moins de 2 heures de retard, sinon pas affiché.
- [ ] Rappels à 08:00 et 08:30 ; à 07:45, prise de 08:30 notée « Pris » dans « Aujourd'hui » d'Accueil, puis coffre verrouillé : 08:00 sonne, 08:30 ne sonne pas, même après un redémarrage ou un déverrouillage entre les deux.
- [ ] Autorisation « Alarmes et rappels » retirée : les rappels reprennent (approximatifs) au lancement suivant de l'appli.
- [ ] Installation neuve sur Android 13+, notifications jamais accordées : dans le Carnet, créer un traitement « Rappel discret » à 08:00. Sous le choix du rappel, l'avis « Les notifications sont désactivées » propose « Autoriser » ; à l'enregistrement, Android demande l'autorisation. Refusée deux fois : l'enregistrement suivant d'un rappel ouvre les réglages de notification de l'appli.
- [ ] « Plus tard » puis redémarrage du téléphone dans les 10 minutes : le rappel revient à l'heure prévue du report (ou tout de suite si elle est passée pendant le redémarrage).
- [ ] Redémarrage sans déverrouiller le téléphone (démarrage direct) : aucun plantage ; les rappels sont reprogrammés après le premier déverrouillage du téléphone.
- [ ] Rappel touché, puis appli rouverte depuis les applications récentes : la fenêtre de prise ne s'affiche pas une seconde fois.
- [ ] Heure du téléphone avancée d'un jour, un rappel reçu et noté « Pris », puis heure remise à l'heure exacte : les rappels reprennent dès la dose suivante. Heure reculée de moins de 3 heures : aucune dose déjà notée ou déjà notifiée ne revient. Fenêtre silencieuse attendue au pire : aucun rappel pendant 3 heures (`Reminders.AHEAD_HOURS`) après un recul d'un peu moins de 3 heures. Après un recul de plus de 3 heures, une dose déjà notée ou déjà notifiée sous la mauvaise heure peut être rappelée une seconde fois (attendu).

## Audit du 1er décembre
Cases à cocher après exécution sur appareil ; les tests instrumentés `targetedWritesSurviveReopen` (écritures ciblées, coffre rouvert) et `summaryPdfRendersEverySection` (PDF de synthèse) sont lancés par la CI sur émulateur mais ne remplacent pas ces essais.

### Sauvegarde
- [ ] Carte de sauvegarde : elle apparaît dans le Carnet sur un carnet neuf dès le premier profil créé (suggestion discrète).
- [ ] « Plus tard » masque la carte pendant 7 jours ; elle revient ensuite.
- [ ] La carte devient insistante après 30 jours avec au moins une modification depuis la dernière sauvegarde, ou après 20 modifications.
- [ ] La carte disparaît après une sauvegarde enregistrée ; la date de la dernière sauvegarde figure dans Réglages.
- [ ] Le sélecteur de fichier est annulé : la carte reste affichée et la date ne change pas.
- [ ] Sauvegarde puis restauration (installation neuve) d'un carnet contenant plusieurs PDF : tous s'ouvrent, aucune perte.
- [ ] Restauration d'un `.csbk` sur un téléphone aux réglages différents : thème, verrouillage, captures d'écran, unités, relance des prises et rappels de rendez-vous reprennent ceux de la sauvegarde.
- [ ] Restauration d'un `.csbk` fait avec une version précédente de l'application (format `CSBK0001`) : le carnet est restauré à l'identique.
- [ ] Verrouiller l'application (délai « Immédiatement », autre appli au premier plan) pendant la copie d'une sauvegarde ou d'une restauration : aucun plantage, aucun carnet à moitié restauré, copie reprise ou refus clair.

### Performance et données
- [ ] Saisie d'une humeur avec plusieurs milliers de mesures dans le carnet : réponse immédiate à l'enregistrement.
- [ ] Première synchronisation Health Connect après mise à jour : une fiche de pas et une de fréquence cardiaque par jour, les anciennes fiches par enregistrement sont retirées (uniquement pour les jours relus).
- [ ] Première synchronisation avec un long historique (jusqu'à 3650 tranches d'un jour dans un seul appel d'agrégation) : elle se termine sans erreur ni blocage excessif.
- [ ] Historique refusé dans Health Connect : repli sans plantage (`SecurityException` gérée), la période autorisée seule est lue.
- [ ] Pas : le total affiché correspond à celui de l'application Health Connect lorsque cette application publie aussi des pas (les pas publiés par Carnet Santé sont soustraits).
- [ ] Fréquence cardiaque : la moyenne inclut les enregistrements publiés par cette application ; comparer à Health Connect et noter l'écart.
- [ ] Un type de données sans aucune donnée est relu en entier à chaque synchronisation : noter la durée de la synchronisation sur un carnet ancien.

### Exports
- [ ] Boîte d'export plein écran avec les sections Format, Données et Période : choix des rubriques et de la période respectés dans le fichier produit.
- [ ] Synthèse PDF ouverte dans un lecteur : première page structurée (allergies, traitements en cours, antécédents, derniers résultats hors normes en gras, vaccinations), puis le détail.
- [ ] PDF exporté depuis un dossier de suivi : seules les fiches de ce dossier y figurent.
- [ ] Exporter → « Humeur, sommeil et prises », « humeur-prises » en PDF puis CSV : moyennes d'humeur à côté de l'observance des prises, conformes à l'écran.

## Synchro Health Connect et premier lancement (1er décembre)
- [ ] Synchro Health Connect sur le téléphone où « startTime must be before endTime » apparaissait : la synchro se termine sans erreur, et tout message final est lisible.
- [ ] Une fiche importée affiche le nom de l'application dans « Source » (et non le nom de paquet) ; les anciennes fiches sont renommées après une synchro.
- [ ] Installation neuve : les quatre étapes du parcours s'affichent dans l'ordre. « Passer » ferme le parcours, qui ne revient pas au lancement suivant.
- [ ] « Tout autoriser » ouvre l'écran Health Connect d'Android, puis lance la synchro après la réponse.
- [ ] Refus de tout dans l'écran d'Android : pas de plantage, message clair.
- [ ] « Revoir la présentation » relance le parcours sans l'étape profil.
- [ ] Réglages : « Tout sélectionner » coche chaque colonne ; « Enregistrer et autoriser » ouvre l'écran d'Android.
- [ ] Carnet déjà associé à un profil : « Revoir la présentation » depuis un autre profil puis « Tout autoriser » : l'association Health Connect reste sur le premier profil.
- [ ] Retour arrière pendant le parcours : l'étape précédente revient.
- [ ] Rotation de l'écran sur chaque étape du parcours : mise en page correcte, aucune étape perdue.

## Audit du 2 décembre
- [ ] Répertoire : créer une fiche de médecin avec un téléphone et un médicament avec un stock, verrouiller, déverrouiller : les deux fiches et le stock sont toujours là.
- [ ] Vaccin avec « Prochain rappel » dans 10 jours : la carte « Rappels de vaccins » apparaît dans Carnet → Résumé ; un rappel passé s'affiche « en retard » en rouge.
- [ ] Le lendemain matin à 9 h (ou après changement de date) : notification « Un rappel de vaccin approche », sans nom de vaccin sur l'écran verrouillé.
- [ ] `adb shell run-as fr.carnetsante cat shared_prefs/carnet_vaccines.xml` : seulement des dates, aucun nom.
- [ ] Carnet → Historique, faire défiler, ouvrir la recherche puis revenir : la vue Historique et la position sont conservées. Changer d'onglet puis revenir : l'onglet rouvre sur son accueil.
- [ ] Une alerte de stock déjà programmée avant la mise à jour arrive toujours (une seule fois).

## Captures d'écran et stocks (2 décembre)
- [ ] Par défaut, une capture d'écran est refusée et l'aperçu dans les applications récentes est masqué.
- [ ] Réglages → Sécurité → « Autoriser les captures d'écran » : la capture fonctionne aussitôt, sans relancer l'application, et l'option reste active après verrouillage puis redémarrage. La désactiver bloque de nouveau les captures.
- [ ] Médicament avec un traitement en cours « 1 comprimé », « Matin et soir », sans heures de prise, stock compté à 30 : le lendemain la fiche affiche 28 comprimés, « 2 comprimés par jour » et « Estimé d'après le traitement en cours pour 1 jour ».
- [ ] Une prise notée ce jour-là remplace l'estimation du jour ; l'alerte de stock bas arrive sans noter les prises.

## Commandes
`./gradlew :app:connectedDebugAndroidTest`

`adb install -r app/build/outputs/apk/debug/app-debug.apk`

Distribution familiale : valider les autorisations HC sur chaque appareil. Pour une publication Play ultérieure, compléter les déclarations de types de données et de confidentialité avant distribution.

## Synchronisation en arrière-plan (2026-12-02)

- [ ] Présentation, étape Health Connect, « Tout autoriser » : la ligne « Synchronisation en cours en arrière-plan » s'affiche et « Continuer »/« Passer » restent actifs.
- [ ] Pendant la synchro : naviguer, ajouter une mesure ou une note ; la ligne sous la barre du haut nomme le type lu ; la saisie est toujours là à la fin.
- [ ] Verrouiller pendant la synchro puis déverrouiller : pas d'erreur, la synchro repart.
- [ ] Message de fin de synchro affiché une fois terminée.

## Données Health Connect plus détaillées (2026-12-02)

- [ ] Après une synchro, Suivi → Pas : les jours apparaissent avec leur total (sans pas saisis dans l'app).
- [ ] Réglages → Health Connect : le bloc « Dernière synchronisation » liste chaque type lu, avec ce qui est nouveau et ce que le carnet contient (« SpO₂ : 0 nouvelle mesure · 42 dans le carnet », « … : non autorisé »), et sous les séances « Calories et distance : N séances mesurées » ou « non autorisé ».
- [ ] « Autoriser les types enregistrés » demande aussi calories et distance.
- [ ] Installation existante (types accordés avant cette version) : la synchro dit « Calories et distance des séances : non autorisées… » ; après « Autoriser les types enregistrés » et une nouvelle synchro, les séances récentes ont leurs kcal et km.
- [ ] Les séances plus anciennes que la période autorisée par la permission des calories restent sans kcal (elles ne sont pas relues).
- [ ] Une séance dont la source n'écrit que les calories totales : la valeur en kcal est plausible pour la séance, pas l'énergie de base d'une journée entière.
- [ ] Suivi → Séance d'activité : chaque séance a son nom ou son type, une icône, durée · kcal · km ; la carte de statistiques et « Par activité » sont cohérentes avec la période.
- [ ] Suivi → Sommeil : la liste montre des nuits ; une nuit avec phases s'ouvre sur l'hypnogramme, une nuit sans phases sur la phrase d'explication.
- [ ] Une nuit avec une sieste (ex. 23:00–07:00 puis 14:00–14:40) : coucher 23:00 et lever 07:00 dans la liste, la nuit et les moyennes ; la sieste reste listée parmi les sessions.
- [ ] Suivi → Fréquence cardiaque : une journée s'ouvre sur sa courbe ; en mode avion ou sans autorisation, une phrase et le résumé du jour.

## Accueil, Suivi, Carnet (2 décembre)

- [ ] Après déverrouillage, l'application s'ouvre sur Accueil.
- [ ] Une notification de rappel touchée ouvre Accueil avec sa question de prise.
- [ ] « Pris » sur Accueil met à jour la ligne de la prise et le stock du médicament.
- [ ] Un visage de « Comment allez-vous aujourd'hui ? » enregistre l'humeur aussitôt (bandeau « …, noté à HH:MM ») ; « Ajouter des détails » ouvre cette note dans son formulaire.
- [ ] « Document » ouvre le choix du PDF.
- [ ] Une tuile d'« En un coup d'œil » ouvre sa série dans Suivi ; retour revient à l'accueil de Suivi, puis à Accueil, puis quitte l'application.
- [ ] Chaque alerte d'« À surveiller » ouvre sa cible.
- [ ] « Plus tard » masque la ligne de sauvegarde.
- [ ] Suivi › Sommeil › « Durées et moyennes » affiche la courbe.
- [ ] La recherche fonctionne depuis les trois onglets.
- [ ] Thème sombre et grande taille de police : les quatre boutons d'ajout restent lisibles.

## Barre, bouton « Ajouter » et thème (2 décembre, soir)

- [ ] Accueil, Suivi et Carnet : la même barre (profil, recherche, export, cadenas) ; l'export de l'Accueil ouvre celui du carnet. Suivi et Carnet : aucune icône sous la barre, un seul bouton « Ajouter » en bas à droite.
- [ ] Suivi : « Ajouter » ouvre « Ajouter au suivi » ; la dernière carte reste visible au-dessus du bouton en fin de liste.
- [ ] Une série ouverte dans Suivi (ex. Tension) : la barre montre retour et titre, sans l'export de l'onglet.
- [ ] Accueil : les quatre boutons d'ajout ont la même hauteur, libellés d'un mot (Prise, Mesure, Document, Autre), y compris en grande police.
- [ ] Réglages → Affichage : Clair, Sombre et Système changent le thème tout de suite, écran de verrouillage compris, et le choix reste après redémarrage de l'application.
- [ ] Thème Sombre avec le téléphone en clair (et l'inverse) : les icônes de la barre d'état restent lisibles.

## Saisie des ordonnances (3 décembre)

Cases à cocher après exécution sur appareil ; les tests instrumentés de la CI ne remplacent pas ces essais.

- [ ] Coffre réel d'une version précédente (ordonnances, comptes rendus et dossiers existants) ouvert après la mise à jour : aucune perte. Une ancienne ordonnance s'ouvre avec son ancienne posologie dans « Dose » et son ancien titre dans « Intitulé » ; ses dossiers sont toujours là.
- [ ] Ordonnance à trois médicaments (« Ajouter un médicament ») avec dose, durée, fréquence et renouvellement, sans intitulé : le titre généré est « Ordonnance · » suivi des médicaments ; le détail montre chaque ligne.
- [ ] Dans le détail de cette ordonnance, « Créer le traitement » sur une ligne : le formulaire du traitement est prérempli ; une fois enregistré, la ligne n'offre plus l'action.
- [ ] Éditeur de résultats d'un bilan avec le clavier HeliBoard (et le clavier Google) : la touche « Suivant » passe du nom à la valeur, puis à l'unité, puis aux normes et au résultat suivant, sans fermer le clavier ni perdre la saisie.
- [ ] Enregistrer une ordonnance, un bilan et un examen sans PDF : rien n'est refusé. Facultatif : « Joindre un PDF » dans le formulaire puis dans le détail ; ✕ sur un document demande confirmation et le retire ; le PDF s'ouvre après verrouillage et déverrouillage.
- [ ] Section « Dossiers » du formulaire et du détail : les dossiers en puces avec ✕ ; « Ajouter à un dossier » ouvre la feuille avec recherche ; « Nouveau dossier… » crée le dossier et y range l'élément d'un geste. Un élément créé depuis un dossier y est déjà rangé.
- [ ] Depuis une consultation, « Ajouter un lien ou un document » puis « Ordonnance » : date et professionnel repris ; après l'enregistrement, « Liens et documents · 1 » des deux côtés avec « Même jour ». « Lier à un élément du carnet » propose d'abord les éléments du même jour ; « Retirer le lien » par appui long.
- [ ] Carnet → Historique : la consultation et l'ordonnance liées le même jour forment un seul bloc (un badge sur le rail, la consultation en tête, l'ordonnance en rangée dessous) ; chaque rangée ouvre son élément. Deux éléments du même jour non liés restent deux cartes. Le filtre « Ordonnances » montre l'ordonnance seule. Un lien vers un autre jour ne regroupe pas.
- [ ] Exporter le carnet en FHIR (JSON) puis l'importer dans une installation neuve : ordonnances à plusieurs lignes, résultats, PDF joints et liens entre éléments reviennent à l'identique, sans doublon ; un second import n'ajoute rien.

## Retour visuel et humeur en un toucher (2 décembre, soir)

- [ ] Accueil : toucher un visage le met en avant (couleur pleine, anneau), affiche « Bien, noté à 14:32 » et ajoute la ligne d'humeur ; le bandeau disparaît après une trentaine de secondes.
- [ ] « Ajouter des détails » ouvre la note qui vient d'être enregistrée (pas une nouvelle) ; Enregistrer la met à jour.
- [ ] Chaque enregistrement (mesure, prise, document, fiche, dossier) finit par une confirmation brève avec une coche ; une suppression dit « … supprimé ».
- [ ] Pendant un export, une restauration ou l'ouverture d'un PDF, la ligne sous la barre dit ce qui se passe (« Préparation de l'export… ») au-delà d'une fraction de seconde.
- [ ] Écran de verrouillage : « Ouverture du carnet… » sous le bouton pendant l'ouverture.
- [ ] TalkBack annonce la confirmation et le bandeau d'humeur.
- [ ] Visages d'humeur en thème sombre : couleurs lisibles, visage choisi bien distinct.

## Fiches soignants : lien, appel, vCard (3 décembre)

- [ ] Compléter une fiche de soignant avec « doctolib.fr/… » (sans https) : le lien est enregistré avec « https:// », le quatrième bouton rond s'appelle « Doctolib » et ouvre la page dans le navigateur ou l'application Doctolib. Un lien Maiia donne « Maiia », un autre site « Site ». « javascript:… » ou « mailto:… » est refusé avec un message.
- [ ] Boutons ronds : seuls ceux qui sont renseignés apparaissent, à leur place dans une grille de quatre. « Appeler » ouvre le composeur avec le numéro (aucun appel lancé sans confirmation). Toucher la ligne Téléphone, E-mail, Adresse ou Prise de rendez-vous fait la même chose.
- [ ] Bouton Partager de la barre : la feuille de partage propose « Dr ….vcf » ; l'envoyer à soi-même par e-mail puis l'ouvrir : nom, spécialité, établissement, téléphone, e-mail, adresse et lien sont là, les notes non.
- [ ] « Ajouter aux contacts du téléphone » ouvre Contacts Samsung sur un nouveau contact prérempli (y compris le site) ; rien n'est enregistré sans valider dans Contacts.
- [ ] Même chose sur une fiche d'établissement (laboratoire, pharmacie).
- [ ] TalkBack lit chaque bouton rond par son libellé, une seule fois.

## Fiche soignant : « Dans le carnet » par catégorie (4 décembre)

- [ ] Sur la fiche d'un soignant nommé dans plusieurs consultations et ordonnances : un encart par catégorie (« Consultations · 8 »), avec le plus récent et sa date ; la catégorie la plus récente en tête.
- [ ] Toucher un encart ouvre « Avec Dr … » avec la puce de cette catégorie cochée ; la décocher montre tout ; la recherche (sans accents) filtre titre, motif et notes ; les éléments sont regroupés par année.
- [ ] « Tout l'historique avec … » ouvre le même écran sans puce cochée. Un élément s'ouvre d'un toucher ; Retour revient à l'historique puis à la fiche.
- [ ] Soignant commun à deux profils : le prénom apparaît sur chaque ligne.

## Mode démo (4 décembre)

Maquette « Présentation : essayer la démo », « Accueil en mode démo », « Quitter la démo » (règle 29).

- [ ] Installation neuve : la première page de la présentation propose « Essayer avec des données fictives » sous « Commencer ».
- [ ] La démo s'ouvre sur l'Accueil de Camille Martin : alerte de stock du Lévothyrox, 2 résultats hors normes, rappel DTP, prise de 8:00 à confirmer, deux rendez-vous à venir. Léo et Filou dans le menu du profil.
- [ ] Le bandeau sombre « Mode démo » reste sous la barre sur Accueil, Suivi, Carnet et les pages ouvertes ; il est lisible en thème sombre.
- [ ] L'icône d'export (Accueil, Carnet, Suivi, dossier) et « Sauvegarder » n'ouvrent rien et affichent le message de la démo.
- [ ] « Restaurer une sauvegarde », « Importer un fichier FHIR », l'import d'un PDF et le partage d'un PDF vers l'application affichent le message de la démo.
- [ ] Health Connect : aucun échange pendant la démo (pas de bandeau de synchronisation), et ses réglages répondent par le message de la démo.
- [ ] Aucune notification de rappel pour les médicaments de la démo, y compris à 20:00 (Vitamine D3).
- [ ] Verrouiller puis déverrouiller : la démo se rouvre, avec ce qu'on y a ajouté.
- [ ] « Quitter » → « Commencer mon carnet » : la présentation recommence, le carnet est vide, aucune donnée de la démo n'apparaît (recherche « Camille »), aucune alerte de sauvegarde n'a été comptée.
- [ ] Avec un vrai carnet existant : Réglages › « Revoir la présentation » › démo › Quitter : le vrai carnet revient intact, rappels compris.

## Corrections du test utilisateur (décembre 2026)

Maquette « Système », règles 30 à 34.

- [ ] Formulaire modifié puis Retour ou croix : « Abandonner la saisie ? » ; sans modification, il se ferme tout de suite.
- [ ] Un nom long (ordonnance de plusieurs traitements) est coupé au milieu dans les listes et les titres ; TalkBack lit le nom entier.
- [ ] Fiche d'un médicament prescrit plus de trois fois : trois ordonnances, puis « Voir les N ordonnances » qui déplie la liste sur place.
- [ ] Rangée de filtres du Carnet : fondu du côté où il reste des filtres, léger aller-retour à la première apparition seulement.
- [ ] « Ajouter » s'efface quand on descend dans une liste, revient quand on remonte et aux deux bouts.
- [ ] Suivi › Prises : « N sur M prévues » ; une prise notée sans rappel est comptée à part (« et 1 hors programme »).
- [ ] Nouveau traitement avec rappel créé à 15:00 pour 8:00 et 20:00 : la prise de 8:00 du jour n'est pas « à confirmer ».
- [ ] Réglages › Unités : téléphone en France, glycémie en g/L par défaut ; passer en mmol/L change la saisie, les cartes, les courbes et les fiches, sans changer les valeurs enregistrées.
- [ ] Thème sombre de l'application avec le téléphone en clair et la barre à 3 boutons : la barre de navigation est sombre.
- [ ] Paysage, Suivi › une mesure sans donnée : la page défile jusqu'à « Ajouter une mesure ».

## Cible Android 16 (`targetSdk` 36) et dépendances (6 décembre)
- [ ] Après la mise à jour, le coffre réel s'ouvre (empreinte puis code) et les données sont toutes là : SQLCipher 4.22 et sqlite 2.7 relisent le fichier existant.
- [ ] Retour prédictif : sur un formulaire plein écran, glisser depuis le bord affiche l'aperçu de retour ; avec le clavier ouvert, le premier retour ferme seulement le clavier ; un second retour quitte le formulaire avec la demande de confirmation s'il y a des changements.
- [ ] Sur l'accueil de Suivi ou de Carnet, le retour ramène à Accueil ; sur Accueil, il quitte l'application avec l'animation de retour à l'écran d'accueil.
- [ ] Barres système : aucun contenu caché sous la barre d'état ni sous la barre de navigation, en thème clair et sombre.
- [ ] Health Connect : la synchronisation et l'écran des permissions fonctionnent ; un rappel de prise et une alerte de vaccin arrivent à l'heure ; les widgets se mettent à jour.

## Saisie d'une prise simplifiée (7 décembre, règle 35)
- [ ] Accueil, avec un Doliprane noté hier : la ligne « Noter une prise » nomme Doliprane dans « Aujourd'hui » ; un toucher ouvre « Nouvelle prise » avec Doliprane déjà choisi, la dernière quantité et « Maintenant ». « Enregistrer » suffit : la prise apparaît dans « Aujourd'hui ».
- [ ] Médicament dont la fiche a la forme « Comprimés » : la quantité est un nombre suivi de « comprimé » ; « + » donne « 2 comprimés » ; taper 0,5 garde la virgule ; la prise enregistrée se lit « 0,5 comprimé » et le stock baisse d'un demi.
- [ ] Médicament sans forme sur sa fiche : le champ « Dose » en texte libre reste (500 mg, 2 bouffées).
- [ ] « Autre » : le champ du nom apparaît avec les fiches en suggestion ; « Plus tôt » ouvre la date et l'heure.
- [ ] Nouvelle prise : aucun choix « Prise / Non prise » ; en modifiant une prise, le statut est proposé.
- [ ] Profil sans traitement « si besoin » ni prise notée depuis 30 jours : pas de ligne « Noter une prise », le bouton « Prise » d'« Ajouter » reste.

## Suivi de grossesse (7 décembre, règle 38)
- [ ] « Ajouter » (Accueil et Carnet), profil d'une personne non notée « homme » : la carte « Grossesse » est proposée ; elle est absente pour un animal, un homme, ou quand une grossesse est déjà en cours.
- [ ] Saisie : « Je connais » propose trois dates ; en changer convertit la date saisie ; le bloc sous la date donne le début, le terme prévu et l'avancement du jour. Une date trop ancienne ou future est refusée avec une phrase claire.
- [ ] Accueil : la section « Grossesse » est au-dessus d'« À venir » (semaines d'aménorrhée, mois, terme, barre des trimestres, prochaine étape) ; un toucher ouvre la page de suivi.
- [ ] Page de suivi : le trimestre en cours est déplié, les autres repliés ; chaque étape a sa pastille et sa période. Lecture d'écran : chaque étape est annoncée avec son état.
- [ ] Étape, « Prendre rendez-vous » : le formulaire s'ouvre en « À prendre » au nom de l'étape ; une fois enregistré, l'étape se lit « À prendre avant le… », le rendez-vous est dans « À venir » avec la ligne « Suivi de grossesse ». Une fois la date indiquée, l'étape donne la date.
- [ ] Étape : « C'est fait », « Relier un élément du carnet », « Sans objet pour moi », puis annuler chacun.
- [ ] Poids et tension saisis depuis le début de la grossesse apparaissent sous le calendrier.
- [ ] « Fin de grossesse » : date du jour par défaut, « Naissance » facultatif ; la section disparaît d'Accueil, la grossesse reste dans les antécédents avec son calendrier.
- [ ] Résumé de santé (PDF) : sous « Antécédents médicaux », la ligne « Grossesse en cours · terme prévu le… » précède le tableau.
- [ ] Export FHIR puis import dans un autre coffre : la grossesse, son terme et ses étapes notées sont retrouvés.

## Export, résumé de santé, antécédents familiaux et NIR (7 décembre)

Maquette « Exporter », « Résumé de santé, options », « Résumé de santé (PDF) », « Antécédent familial » ; règles 36 et 37.

- [ ] L'icône d'export d'Accueil, de Suivi et de Carnet et Réglages › « Exporter » ouvrent la même page « Exporter » ; chaque ligne ouvre ses options, Retour revient à la liste.
- [ ] Résumé de santé › « Aperçu » : une page A4 lisible dans le lecteur, les cinq rubriques dans l'ordre, une rubrique vide écrite (« Aucune allergie connue du carnet. »), une allergie grave en couleur d'alerte.
- [ ] Résumé de santé › « Choisir la destination » : le PDF enregistré s'ouvre dans une autre application, texte sélectionnable, accents et « œ » corrects, pied de page « Carnet santé · nom · 1/1 ».
- [ ] Décocher une rubrique puis « Numéro de sécurité sociale » : ni l'une ni l'autre n'est dans le PDF.
- [ ] Carnet détaillé avec beaucoup d'éléments : l'en-tête des tableaux est répété en haut de chaque page, aucune ligne n'est coupée, aucun titre de rubrique seul en bas de page.
- [ ] Humeur, sommeil et prises en PDF : même en-tête et mêmes tableaux que le résumé ; commentaires sous leur tableau.
- [ ] Alerte « Sauvegarde » d'Accueil et Réglages › « Sauvegarder maintenant » : la page de la sauvegarde chiffrée s'ouvre directement.
- [ ] En démo, l'icône d'export n'ouvre rien et dit que l'export est réservé au vrai carnet.
- [ ] Carnet › « Antécédents familiaux » › Ajouter : maladie, membre de la famille, âge au diagnostic, sans date ni soignant ; la liste est groupée par membre de la famille.
- [ ] Modifier le profil › numéro de sécurité sociale : une clé fausse est refusée avec un message, 13 chiffres aussi ; la page Profil l'affiche masqué, l'œil le montre en entier ; absent du formulaire d'un animal.
- [ ] Export FHIR (JSON) d'un profil avec NIR et antécédents familiaux : `FamilyMemberHistory` présent, aucune trace du NIR dans le fichier ; réimport dans une installation neuve : les antécédents familiaux reviennent.
- [ ] Mise à jour sur le coffre réel : il s'ouvre, puis une sauvegarde faite avec cette version se restaure (une version plus ancienne de l'application ne sait pas la lire).

## Carnet du sommeil (7 décembre)
- [ ] Suivi › Sommeil › « Noter une nuit » : « Ma nuit » propose Coucher, Extinction des lumières, Endormissement, Réveil et Lever ; aucune heure n'est obligatoire, et la note s'enregistre avec une seule heure sans qualité.
- [ ] Coucher 23:30, endormissement 00:10, réveil 07:00 : la ligne sous « Le matin » donne le temps au lit et le sommeil estimé ; des heures dans le désordre affichent l'erreur sans perdre la saisie.
- [ ] « Ajouter un réveil » demande l'heure puis le rendormissement ; « Je ne sais pas » garde le réveil sans fin ; la croix le retire.
- [ ] « Ajouter une somnolence ou une sieste » : la période s'ajoute en somnolence, la puce « Sieste » la bascule en sieste.
- [ ] Une nuit mesurée par le téléphone : « Reprendre ces heures » remplit Endormissement et Réveil.
- [ ] Écran Sommeil : la carte « Carnet du sommeil » trace les 7 dernières nuits (au lit, sommeil, somnolence, sommeil mesuré), lisible en thème sombre et en grande police ; TalkBack lit la description de l'agenda.
- [ ] Page d'une nuit notée : la section « Carnet du sommeil » liste les heures, une par ligne.
- [ ] Export (icône de partage de l'écran Sommeil) : 2 semaines, 4 semaines, 3 mois et dates personnalisées ; le PDF s'ouvre dans un lecteur, l'agenda tient sur la page, les nuits sans note restent visibles avec le sommeil mesuré.
- [ ] Page « Exporter » › « Carnet du sommeil » : ouvre le même choix de période ; « Annuler » revient à la page.

## Suivi bébé : noter repas et couches (15 décembre, règles 40 et 41)
- [ ] Mode démo, profil Zoé (4 mois) : l'Accueil s'appelle « Carnet de Zoé » ; « Aujourd'hui » montre Dernier repas et Dernière couche (sans humeur ni nuit) ; « Ajouter » propose Tétée (avec « sein gauche » ou « sein droit » dessous), Biberon, Couche, Autre.
- [ ] Tétée : un toucher lance le chrono sur le sein proposé ; la carte verte apparaît en tête de l'Accueil, le temps avance chaque seconde ; « Passer à droite », Pause puis Reprendre font ce qu'ils disent.
- [ ] Notification « Tétée en cours » : aucun prénom, téléphone verrouillé compris ; ses boutons « Passer à … » et « Pause » marchent coffre verrouillé ; « Terminer » arrête le chrono tout de suite (notification « Tétée terminée · … à enregistrer »), puis après déverrouillage ouvre le formulaire rempli avec l'heure de fin du toucher, pas celle du déverrouillage.
- [ ] Chrono plein écran (toucher l'en-tête de la carte) : total en grand, deux tuiles, Pause et Terminer en bas, « Annuler cette tétée » demande confirmation et n'enregistre rien.
- [ ] Après « Enregistrer » d'une tétée terminée : la carte et la notification disparaissent, le sein proposé change.
- [ ] Biberon : tuiles Type et Contenu (cadre vert, coche), volumes récents en un toucher, « Volume préparé » replié, nom du lait repris du dernier biberon de lait infantile.
- [ ] Couche : tuiles Contenu ; « Plus tôt » ouvre l'heure (une heure à venir compte pour hier) ; une couleur décolorée affiche la phrase du carnet ; après enregistrement, « Selles décolorées notées » en tête d'« À surveiller » ; « C'est vu » la retire ; « Rendez-vous à prendre » ouvre un rendez-vous à prendre.
- [ ] Suivi : cartes Repas et Couches à la place d'Humeur et Sommeil ; chaque page liste les jours (en-tête « 8 repas · 330 mL »), l'heure en tête de ligne, un toucher ouvre l'élément, « Modifier » rouvre le bon formulaire.
- [ ] Profil d'un enfant de moins de 3 ans : interrupteur « Repas et couches » ; l'éteindre retire tout de l'Accueil et de Suivi, sans rien supprimer.
- [ ] Grande police (1,5 et plus) : tuiles sur deux lignes sans texte coupé ; thème sombre lisible.

## Suivi bébé : statistiques des repas et des couches (15 décembre, règle 40)
- [ ] Mode démo, Zoé, Suivi › Repas : Semaine par défaut ; flèches vers les semaines passées, la flèche suivante grisée sur la semaine en cours ; Jour et Mois changent le titre de la période.
- [ ] « En moyenne par jour » (Semaine, Mois) ou « Dans la journée » (Jour) : Repas, Bu au biberon (par lait), Temps au sein (part de chaque sein), Entre deux repas (au plus, avec le jour ou les heures).
- [ ] « Heure par heure » : une ligne par jour jusqu'à aujourd'hui, barres pour les tétées, ronds pour les biberons, bande claire sur le plus long intervalle (coupée à minuit), totaux à droite ; TalkBack lit une phrase par jour.
- [ ] « Volume bu au biberon » : une barre par jour, valeurs au-dessus en Semaine, numéros de jour en Mois ; absent en Jour.
- [ ] Suivi › Couches : Couches, Avec pipi, Avec selles ; heure par heure (ronds pipi seul, disques avec selles) ; « Couleur des selles » en barre et légende ; « 1 couche aux selles décolorées » ouvre la couche.
- [ ] La liste sous les statistiques ne montre que les jours de la période ; une période vide dit « Aucun repas noté sur cette période. ».
- [ ] Modifier une couche ou un repas qui a un soignant : le soignant reste.
- [ ] Grande police et thème sombre : rangées de la grille lisibles, chiffres à droite non coupés.

## Formulaires en tuiles illustrées (15 décembre, règle 41)
- [ ] Allergie : Nature (Allergie, Intolérance), Type d'allergène (quatre tuiles larges, un second toucher efface le choix) et Gravité en tuiles ; « Élevée » choisie prend le cadre rouille et la phrase « Élevée : une réaction grave est possible. ».
- [ ] Traitement : Fréquence en six tuiles ; « Autre » ouvre « Autre fréquence » ; un traitement enregistré avec une fréquence libre rouvre sur « Autre » ; Statut En cours, Terminé, Arrêté (« Suspendu » seulement pour un traitement déjà suspendu).
- [ ] Prise : médicaments habituels en tuiles larges et « Autre » ; « Quand » en deux tuiles, « Plus tôt » affiche la date et l'heure.
- [ ] Rendez-vous : Pris / À prendre et Lieu en tuiles ; consultation passée : Lieu en tuiles aussi.
- [ ] Fiche : Soignant / Établissement ; Grossesse : Je connais et Nombre de bébés ; Ma nuit : cinq visages violets lisibles sans texte coupé ; Ajouter un papier (personne et animal) ; Nouveau profil : Personne / Animal.
- [ ] Thème sombre, grande police (1,5) et TalkBack : chaque tuile est lue comme un bouton radio avec son libellé et son état.

## Suivi bébé : photos des couches (16 décembre, règle 40)
- [ ] Couche, section « Photos et note » : « Photo » propose « Prendre une photo » (appareil de l'app, l'autorisation demandée la première fois) et « Choisir une image » ; la vignette apparaît, la croix la retire ; plus de tuile « Photo » à 3 photos.
- [ ] Après enregistrement : aucune photo dans la galerie ni dans « Récents » ; la fiche de la couche liste les photos (PDF « Couche du … ») et les ouvre dans le lecteur sécurisé.
- [ ] Modifier la couche : les photos déjà gardées s'affichent en vignettes grises, un toucher en ouvre une, la croix la retire à l'enregistrement (rien n'est retiré si on ferme sans enregistrer).
- [ ] Liste Couches : un bouton image en fin de ligne ouvre la première photo.
- [ ] Appareil photo refusé : le message invite à l'autoriser ou à choisir une image ; « Choisir une image » marche sans l'autorisation.

## Widgets sur une ligne et tout-en-un redessiné (17 décembre, règle 27)
À vérifier sur l'APK release (minifié), pas sur le debug.
- [ ] Humeur, Accès rapide et Bébé, ajoutés depuis le sélecteur : chacun occupe une seule ligne de l'écran d'accueil ; un widget déjà posé sur deux lignes garde sa taille, mais se redimensionne maintenant à une ligne (appui long, poignées).
- [ ] Humeur : un visage touché affiche sur la même ligne « Bien · 14:32 », « Détails » (ouvre le carnet sur la note) et « Changer » (remet les visages) ; sous 340 dp de large, sans « Détails » : le visage et le texte ouvrent la note.
- [ ] Accès rapide et Bébé : libellés sous les pastilles ; réduits sous 68 dp de haut, les pastilles restent seules.
- [ ] Tout-en-un 4 × 2 : bandeau vert sapin avec l'heure en grand et « Pris » blanc pour une prise à noter ; bandeau clair sans « Pris » pour une prise à venir ; vert « Tout est noté » ensuite ; bandeau gris sans rappel. Les cinq visages et les quatre accès légendés tiennent sans être coupés.
- [ ] Les aperçus du sélecteur montrent les nouveaux dessins, en thème clair et sombre.

## « Annuler » après une suppression (23 décembre, règle 56)
- [ ] Fiche d'un élément, « ⋮ » › « Supprimer » : aucune question ; la fiche se ferme, l'élément disparaît de la liste et la barre sombre dit « Consultation supprimée », « Avec son PDF et ses 3 liens », avec « Annuler » et une ligne qui se vide en dix secondes.
- [ ] « Annuler » : l'élément revient avec ses PDF, ses liens et ses dossiers. Sans rien toucher, la barre part au bout de dix secondes et l'élément reste supprimé après verrouillage et réouverture.
- [ ] La barre part aussi (et la suppression est gardée) en changeant d'onglet ou de profil, en mettant l'app en arrière-plan, en verrouillant le carnet, ou en supprimant un deuxième élément.
- [ ] Élément ouvert depuis une page plein écran (fiche d'un médicament, dossier) : la barre s'affiche au-dessus de cette page.
- [ ] Mesure publiée dans Health Connect : la question reste, pour choisir de la retirer aussi de Health Connect ; « Annuler » est ensuite proposé de la même façon.
- [ ] Profil partagé : l'autre téléphone ne reçoit la suppression qu'après la fin de la barre ; après « Annuler », il ne reçoit rien.
- [ ] Profil, partage, carnet entier, dossier : la page de confirmation reste.

## Écarts maquette de la revue du 23 décembre (PR 61)

- [ ] Carnet avec un profil protégé et sa clé de secours rangée : retirer le code du téléphone puis le remettre, rouvrir l'app. L'écran « Le carnet ne peut plus s'ouvrir sur ce téléphone » propose « Restaurer une sauvegarde » et « Utiliser ma clé de secours ». Ce second bouton demande le déverrouillage, ouvre « Votre carnet » sur le scanner de la clé, puis « Retrouver mon carnet » ramène le profil protégé.
- [ ] Listes du Carnet (sauf Traitements), Sommeil et une mesure sans page dédiée : pas de « + » dans la barre, « Ajouter » flotte en bas à droite et s'efface pendant le défilement vers le bas.
- [ ] Une consultation avec un PDF et deux liens : un seul bloc « Liens et documents · 3 », une seule action ; une ordonnance montre son médecin dans le bandeau.
- [ ] Heures écrites « 8:00 » : Accueil, Traitements, widget des prises et notification d'un rappel de 8:00.

## Écart 7 de la revue du 23 décembre

- [ ] Page Profil d'une personne : plus de bloc « Applications de santé » ; Health Connect s'ouvre depuis Réglages › Health Connect.
- [ ] Réglages › Copie complète en fichier : plus de ligne « Exporter » ; l'icône d'export de la barre du haut (Accueil, Carnet) ouvre toujours la page Exporter.

## Lecture des documents (décembre 2026)
Sur un Galaxy S24+ (ou un téléphone arm64 récent), avec l'APK release, et des documents fictifs seulement (bilan et ordonnance imprimés pour l'essai, au nom de Camille Exemple).
- [ ] Ajouter › « Scanner un document » › photographier un bilan imprimé : chaque page est lue en moins de 5 secondes ; le formulaire du bilan s'ouvre rempli, chaque champ lu porte « Lu » ou « À vérifier ».
- [ ] Même chose avec une ordonnance imprimée : le formulaire de l'ordonnance s'ouvre rempli, avec ses lignes et leurs marques.
- [ ] Choisir un PDF numérisé de 2 pages : les deux pages sont lues, chacune en moins de 5 secondes ; l'extrait indique la bonne page.
- [ ] Partager un PDF depuis une autre app (gestionnaire de fichiers, messagerie) vers Carnet Santé : la lecture démarre après le déverrouillage, comme depuis « Scanner un document ».
- [ ] Toucher un champ marqué : la feuille de l'extrait montre la partie du document lue ; sur un champ « À vérifier », « C'est juste » retire le doute. Corriger la valeur fait disparaître la marque ; remettre la valeur lue la fait revenir, et le doute levé reste levé.
- [ ] Enregistrer avec un champ encore « À vérifier » : la question « Enregistrer sans vérifier ? » le rappelle ; « Vérifier » ramène au formulaire.
- [ ] Pendant la lecture d'un PDF de plusieurs pages, « Arrêter et classer à la main » : la main revient en moins d'une seconde, sur « Classer le document » avec le document joint.
- [ ] Verrouiller le téléphone (bouton marche), puis faire tourner l'écran, pendant la lecture puis la fiche ouverte : aucun plantage, rien n'est enregistré ; après le déverrouillage, la fiche retrouve son document et ses marques, ou repart de zéro sans rien laisser.
- [ ] Un document manuscrit : « Je n'ai pas pu lire ce document », puis « Classer le document » avec le document joint.
- [ ] Mode avion : la lecture marche de la même façon.
- [ ] Photo de 50 Mpx (appareil principal en pleine définition, ou « Choisir des photos ») : la page est ramenée à 2000 pixels et lue, sans plantage ni manque de mémoire.
- [ ] PDF protégé par un mot de passe : le message d'import dit qu'Android demande un mot de passe ; rien n'est lu ni gardé.
- [ ] PDF de 40 pages : « Ce document est trop long pour être lu » (40 pages, lecture limitée à 10), puis « Classer le document » avec le document joint ; aucune page n'est lue.
- [ ] Bilan lu, « Changer » sur la carte d'en-tête : « Classer le document » s'ouvre avec le même document, la date et le laboratoire lus.
- [ ] Bilan dont des lignes n'ont pas été rangées : la carte « Lignes non rangées » ouvre la feuille ; « Ajouter comme analyse » ajoute la ligne au tableau et place le curseur sur son nom.
- [ ] Photo floue ou manuscrite : « Reprendre la photo » rouvre l'appareil photo du même profil, l'ancienne photo effacée ; ce bouton n'apparaît ni pour un PDF, ni après « Arrêter », ni pour un document trop long.
- [ ] Après ces essais : aucun fichier de page ni de texte lu dans `cache/` et `files/` de l'app (`adb shell run-as fr.carnetsante ls -R`), aucun texte lu ni nom de fichier dans `adb logcat`.

## Lecture avancée des ordonnances (plan 3, décembre 2026)
Sur le Galaxy S24+, avec l'APK release, une ordonnance fictive imprimée seulement (au nom de Camille Exemple), dont une ligne dit par exemple « Paracétamol 1 g : 1 comprimé toutes les 6 heures si douleurs, sans dépasser 4 par jour, pendant 5 jours ».
- [ ] Réglages › « Lecture avancée des ordonnances » : la ligne dit « Désactivée · un modèle d'IA à télécharger » ; la page d'accord dit « 1,3 Go à télécharger, une seule fois », la place libre et « Depuis huggingface.co ». Aucune requête vers huggingface.co avant « Télécharger et activer » (journal du routeur ou d'un pare-feu, par exemple NetGuard).
- [ ] « Télécharger et activer » en Wi-Fi : la progression (« … Mo sur 1,3 Go · environ … min ») avance ; changer d'écran ne l'arrête pas ; à la fin, le message « Lecture avancée activée » et la page « Activée ».
- [ ] Couper le Wi-Fi pendant le téléchargement avec « En Wi-Fi uniquement » : « En attente du Wi-Fi », sans passer en données mobiles ; le remettre : le téléchargement reprend au même octet (la progression ne repart pas de zéro).
- [ ] Fermer l'app pendant le téléchargement (balayer dans les applications récentes) puis la rouvrir : le téléchargement reprend où il en était. « Mettre en pause » puis « Reprendre » aussi.
- [ ] Scanner l'ordonnance : « Analyse de l'ordonnance », « Médicament 1 sur 1 », moins de 30 secondes au total ; la fiche s'ouvre avec la ligne complétée, marquée « À vérifier » ; son extrait dit « Complété par la lecture avancée. Comparez avec le document. ».
- [ ] « Passer l'analyse » pendant l'analyse : la fiche s'ouvre aussitôt avec ce que la lecture simple avait lu.
- [ ] Verrouiller le téléphone pendant l'analyse : aucun plantage ; après le déverrouillage, la fiche de la lecture simple est là, avec son document.
- [ ] Mémoire : pendant et après trois analyses de suite, l'app ne se ferme pas et les autres apps récentes ne sont pas toutes rechargées.
- [ ] Mode avion, modèle installé : l'analyse marche de la même façon.
- [ ] « Analyser les ordonnances » coupé : une ordonnance scannée s'ouvre sans analyse. Réactivé : l'analyse revient.
- [ ] « Supprimer le modèle » : la confirmation, puis la ligne de Réglages redit « Désactivée · un modèle d'IA à télécharger » ; la place libérée (environ 1,3 Go) se voit dans les réglages Android du stockage de l'app.
- [ ] Modèle absent, ordonnance dont une posologie n'est pas comprise : la carte violette « Une posologie n'a pas été comprise » sous « Ajouter un médicament » ; « En savoir plus » ouvre la page d'accord au-dessus de la fiche ; « Non merci » la retire pour toujours.
- [ ] Après ces essais : `adb logcat` ne montre ni texte d'ordonnance ni réponse du modèle ; le modèle est dans `no_backup/lecture-avancee/` (`adb shell run-as fr.carnetsante ls -R`), pas dans le coffre.

## Envoi d'un profil partagé quand l'app est rangée (24 décembre)

Deux téléphones partagent un profil ; l'app de réception est ouverte sur ce profil.

- [ ] Sur le téléphone qui ajoute, ajouter un élément puis revenir aussitôt à l'écran d'accueil d'Android (carnet non verrouillé) : l'élément arrive sur l'autre téléphone en une minute au plus, sans rouvrir l'app qui l'a ajouté.
- [ ] Même essai avec le verrouillage immédiat en arrière-plan, puis en éteignant l'écran juste après l'ajout.
- [ ] Ajouter un élément en mode avion, réactiver le réseau avant de ranger l'app : l'élément part au rangement.
