# Audit de Carnet Santé — 1er décembre 2026

Audit en lecture seule du code de la branche de la PR #5 (Journal), soit environ 7 800 lignes de Kotlin dans `app` et `core`, plus 206 tests JVM et 7 tests sur appareil. Le répertoire soignants/médicaments (PR #6) n'est pas couvert ici. Aucune compilation Android n'a été lancée (impossible dans le cloud) : les constats viennent de la lecture du code et de la documentation du dépôt.

## En bref

La base est solide. Le chiffrement est sérieux (SQLCipher, clé maîtresse protégée par le Keystore et la biométrie, sauvegarde Argon2id + AES-GCM), la confidentialité est bien pensée (pas de sauvegarde cloud Android, `FLAG_SECURE`, notifications discrètes, exports effacés du cache) et l'accessibilité est au-dessus de la moyenne. Les vrais risques sont ailleurs :

1. **Perte de données** : si le téléphone est perdu ou réinitialisé, seule une sauvegarde `.csbk` permet de tout récupérer, et rien n'incite à en faire.
2. **Rien n'a encore été vérifié sur un vrai téléphone** pour le Journal et les rappels.
3. **Les performances vont se dégrader** avec Health Connect : chaque modification réécrit toute la base.

## Priorités

Impact : ★★★ élevé, ★★ moyen, ★ faible. Effort : S = moins d'une demi-journée, M = 1 à 2 jours, L = plus.

| # | Action | Domaine | Impact | Effort |
|---|--------|---------|--------|--------|
| 1 | Rappel de sauvegarde et date de la dernière sauvegarde | Données | ★★★ | S |
| 2 | Valider la PR #5 sur un vrai téléphone (`docs/DEVICE-VALIDATION.md`) | Tests | ★★★ | S |
| 3 | Écrire en base seulement ce qui change, pas tout le coffre | Performance | ★★★ | M |
| 4 | Clarifier les onglets Mesures / Journal / Suivis | UX | ★★★ | M |
| 5 | Synthèse PDF « pour le médecin » mise en page | Fonctionnalité | ★★★ | M |
| 6 | Limiter les données Health Connect stockées (fréquence cardiaque, pas) | Performance | ★★ | S |
| 7 | Exports : déchiffrer seulement les pièces jointes sélectionnées | Performance | ★★ | S |
| 8 | Sauvegarde en flux plutôt qu'en mémoire (gros carnets) | Fiabilité | ★★ | M |
| 9 | Mises à jour de dépendances automatiques (Dependabot) + targetSdk 36 | Maintenance | ★★ | S |
| 10 | Lisibilité du code : lignes très longues, formatage automatique | Maintenance | ★ | S |
| 11 | Rappels de vaccins (calendrier vaccinal) | Fonctionnalité | ★★ | M |
| 12 | Lien humeur ↔ médicaments à l'export (ton idée) | Fonctionnalité | ★★ | M |

## Détail

### 1. Rappel de sauvegarde (★★★, S)
La clé maîtresse vit dans le Keystore du téléphone et ne peut pas en sortir. C'est voulu et c'est bien pour la sécurité, mais cela veut dire qu'un téléphone perdu, cassé ou réinitialisé fait perdre tout le carnet, sauf s'il existe une sauvegarde `.csbk` récente. Aujourd'hui l'app ne garde pas la date de la dernière sauvegarde et ne rappelle jamais d'en faire une (`CarnetViewModel.export`, `SettingsScreen.kt`).
**À faire** : enregistrer la date de la dernière sauvegarde. Afficher une carte « Dernière sauvegarde il y a 47 jours » dans Carnet après 30 jours ou après N nouvelles saisies. Demander une sauvegarde à la création du premier profil.

### 2. Validation sur téléphone (★★★, S)
Les 18 scénarios et la liste des rappels de `docs/DEVICE-VALIDATION.md` ne sont pas cochés. Les rappels (alarmes exactes, mode Doze, redémarrage, changement de fuseau) et la biométrie ne se testent pas sur un ordinateur. Les 7 tests sur appareil existent, mais le CI ne les lance que sur demande manuelle.
**À faire** : installer l'APK de la PR #5 et dérouler la liste avant la fusion. Lancer `device_tests` dans le CI au moins une fois par PR.

### 3. Écriture en base (★★★, M)
`VaultDatabase.write` vide toutes les tables puis réinsère toutes les fiches, et `Snapshot.validate()` reparcourt tout le carnet. Cela se produit à **chaque** modification : noter une humeur, cocher une prise, chaque synchronisation Health Connect. Avec quelques milliers de mesures, chaque saisie prendra plusieurs secondes et usera le stockage.
**À faire** : faire des `upsert`/`delete` ciblés dans `VaultRepository.update` (comparer l'ancien et le nouvel état, ou ajouter des méthodes dédiées). Le format JSON par ligne permet de le faire sans migration de schéma.

### 4. Onglets peu clairs (★★★, M)
Tu as trouvé floue la différence entre Mesures, Journal et Suivis, et le code va dans le même sens. « Activité et sommeil » est dans Mesures alors que les notes de sommeil sont dans Journal. Les prises de médicaments sont dans Journal alors que les traitements sont dans Carnet. « Suivis » désigne des dossiers.
**Pistes** : renommer Suivis en « Dossiers », ou le passer en carte dans Carnet. Regrouper « Mesures + sommeil » sous un onglet « Corps » et garder « Journal » pour le ressenti et les prises. Faire un test rapide : demander à quelqu'un de retrouver « ma tension de la semaine dernière » et « mon sommeil d'hier ».

### 5. Synthèse PDF pour le médecin (★★★, M)
`Documents.summaryPdf` produit une liste de lignes de texte brut, dans l'ordre de saisie, sans titres ni tableaux. Pour une consultation, le plus utile est une page avec : allergies, traitements en cours, antécédents, derniers résultats de biologie hors normes, vaccins, puis le détail.
**À faire** : une première page structurée avec des sections fixes, les valeurs hors normes en gras.

### 6. Volume Health Connect (★★, S)
Chaque enregistrement de fréquence cardiaque est gardé avec **tous** ses échantillons (`HealthMapper.kt:77`) et chaque tranche de pas devient une fiche. Une montre connectée peut produire des dizaines de milliers de fiches par an, ce qui aggrave le point 3.
**À faire** : garder un résumé par jour (moyenne, min, max, total de pas) et ne pas stocker les échantillons bruts, ou les limiter aux 30 derniers jours.

### 7. Exports (★★, S)
`repo.allDocuments()` déchiffre **tous** les PDF de **tous** les profils pour un export JSON ou ZIP, même si l'export ne concerne qu'un profil ou une période.
**À faire** : ne lire que les `attachmentIds` des fiches sélectionnées.

### 8. Sauvegarde en mémoire (★★, M)
La sauvegarde et la restauration tiennent tout en mémoire : l'archive peut aller jusqu'à 128 Mo et les documents jusqu'à 256 Mo, avec plusieurs copies en même temps. Sur un téléphone modeste avec beaucoup de PDF, l'app peut planter (mémoire saturée), sans perte de données mais sans sauvegarde non plus.
**À faire** : écrire le ZIP chiffré en flux vers un fichier, par blocs (format « STREAM » d'AES-GCM, ou un bloc chiffré par document).

### 9. Dépendances (★★, S)
Il n'y a pas de Dependabot. Compose BOM 2025.04, Room 2.7.1 et biometric 1.1.0 datent du printemps 2025. targetSdk 35 : Google Play exige 36 pour les mises à jour depuis août 2026 (sans effet tant que l'app est distribuée par GitHub).
**À faire** : ajouter `.github/dependabot.yml` (gradle + github-actions, mensuel).

### 10. Lisibilité du code (★, S)
518 lignes font plus de 160 caractères, avec beaucoup d'instructions enchaînées sur une ligne. Ce n'est pas un bug, mais c'est plus difficile à relire et à faire relire.
**À faire** : ajouter ktlint ou le formateur Kotlin dans le CI, et un `.editorconfig`.

### 11 et 12. Fonctionnalités
- **Rappels de vaccins** : la catégorie Vaccinations existe, mais aucun rappel n'est calculé. Une date de rappel optionnelle par vaccin, qui réutiliserait le système de notifications existant, suffirait.
- **Humeur ↔ médicaments** (ton idée, notée en mémoire) : dans l'export Journal, mettre côte à côte la moyenne d'humeur et l'observance par traitement et par semaine.
- **Fiche urgence** (à discuter) : groupe sanguin, allergies, traitements et contact, exportable en PDF ou en image pour le portefeuille, sans toucher au coffre verrouillé.

## Ce qui va bien (à garder)

- **Chiffrement** : AES-256-GCM avec contexte (AAD), clés dérivées séparément pour la base et les documents, clé Keystore exigeant une biométrie forte ou le code, Argon2id (64 Mio, 3 passes) pour la sauvegarde, phrase secrète d'au moins 12 caractères, archives vérifiées (taille, empreinte SHA-256, noms de fichiers, protection contre les « zip bombs »).
- **Confidentialité** : `allowBackup=false` et exclusions complètes, écran masqué dans les applis récentes, mode discret des rappels qui ne stocke ni le nom ni le médicament hors du coffre, CSV protégé contre l'injection de formules, exports temporaires effacés au bout de 10 minutes et au démarrage.
- **Verrouillage** : délai configurable, vérifié au retour même si le minuteur a été gelé par Android, et déverrouillage qui ne se termine jamais en arrière-plan.
- **Accessibilité** : descriptions TalkBack sur les curseurs et les visages d'humeur (rôle « bouton radio »), icônes décoratives ignorées, cibles de 48 dp.
- **Tests** : 206 tests JVM, dont une validation FHIR R4 avec HAPI. Les règles métier sont bien isolées dans `core`.

## Méthode

Lecture du manifeste, du stockage (`storage/`), du chiffrement (`core/Crypto.kt`, `core/Archive.kt`), du verrouillage (`MainActivity`, `LockPolicy`), des rappels (`reminders/`), du ViewModel, de l'interface (`ui/`), du CI et de la documentation (`docs/PROGRESS.md`, `docs/DEVICE-VALIDATION.md`). Rien n'a été modifié dans le dépôt.
