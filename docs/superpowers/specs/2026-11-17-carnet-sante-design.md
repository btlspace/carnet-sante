# Carnet Santé — conception approuvée

Application Android native Kotlin/Compose, Android 12+, en français, hors ligne pour un adulte gérant sa famille. Coffre commun protégé par biométrie forte/code système, profils séparés. Pas de serveur ni connexion Mon espace santé.

Carnet complet : mesures, biologie, traitements et prescriptions, allergies, vaccins, antécédents, consultations/examens, PDF. Recherche, catégories, chronologie, courbes et dossiers de suivi multi-liens sans duplication. Provenance visible, pas d'inférence médicale.

Room/SQLCipher, PDF AES-256-GCM, clé enveloppée par Android Keystore authentifié. Verrouillage en arrière-plan, nettoyage des temporaires, absence de logs médicaux, captures et sauvegardes Android désactivées. Exports explicites uniquement.

FHIR R4 JSON (ressources ou Bundle), aperçu et affectation patient avant intégration, conflits explicites, imports idempotents, ressources inconnues conservées et signalées, références externes non téléchargées. Export PDF de synthèse, FHIR/JSON, CSV, ZIP avec originaux. Sauvegarde complète chiffrée par phrase secrète Argon2id, restauration validée avant remplacement.

Health Connect bidirectionnel après déverrouillage, lié à un seul profil. Poids, taille, tension, fréquence cardiaque, glycémie, SpO2, température, pas, sommeil et activité. Écriture uniquement des saisies manuelles activées; pas de republication des imports. Permissions par type, identifiants stables, changes tokens, agrégations officielles, récupération après expiration et révocation. Association reconfirmée après restauration.

Livraison APK installable, tests JVM et Android, documentation de compilation/signature. OCR/LLM locaux ultérieurs : contrat de propositions avec origine/page et validation humaine, aucun modèle V1.
