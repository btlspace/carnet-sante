# Contribuer à Carnet Santé

Merci de votre intérêt. Carnet Santé est un projet personnel, maintenu par une seule personne sur son temps libre : les réponses peuvent prendre quelques jours.

En participant, vous acceptez le [code de conduite](CODE_OF_CONDUCT.md).

## Les principes du projet

Toute contribution doit les respecter. Une PR qui s'en écarte sera refusée, même bien écrite.

1. **Local d'abord** : pas de compte, pas de serveur du développeur, pas de service tiers. La permission `INTERNET` ne sert qu'au partage d'un profil, désactivé par défaut, qui joint seulement le stockage choisi par l'utilisateur (données chiffrées de bout en bout). Aucune autre fonction n'utilise le réseau.
2. **Pas de traceur** : ni publicité, ni mesure d'audience, ni rapport de plantage, ni Google Play Services, ni Firebase.
3. **Données chiffrées** : toute donnée de santé reste dans le coffre. Une donnée gardée hors du coffre (comme pour les rappels) doit être justifiée et décrite dans [PRIVACY.md](PRIVACY.md) et l'écran Confidentialité.
4. **Dépendances libres et rares** : chaque dépendance doit être sous licence libre, disponible sur Maven Central ou Google Maven, et discutée dans une issue avant la PR.
5. **En français** : interface, documentation, issues et PR.
6. **Jamais de donnée réelle** : ni dans le code, les tests, les captures, les issues ni les PR. Utiliser des profils fictifs (« Alice », « Bruno »).

## Signaler un bug ou proposer une idée

Ouvrez une issue avec le modèle qui correspond : **Signaler un bug** ou **Proposer une fonctionnalité**. Les issues vierges sont désactivées. Pour une faille de sécurité, suivez [SECURITY.md](SECURITY.md), jamais une issue publique.

## Proposer une modification

1. **Ouvrez d'abord une issue** pour toute fonctionnalité ou changement important, et attendez un accord sur l'approche. Un correctif évident (faute, petit bug) peut partir directement en PR.
2. Créez une branche depuis `main` dans votre fork.
3. Compilez et testez (prérequis dans le [README](README.md#compiler-et-tester)) :

   ```sh
   ./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
   ```

   Ajoutez un test qui couvre votre changement.
4. Écrivez des messages de commit au format `type(portée): résumé`, en français, par exemple `fix(rappels): ne plus sonner après la date de fin`. Types : `feat`, `fix`, `docs`, `test`, `refactor`, `build`, `ci`.
5. **Signez chaque commit** avec `git commit -s` (voir « DCO » plus bas).
6. Ouvrez la PR vers `main` et **remplissez toutes les sections du modèle**.

## Ce qui se passe ensuite

- La CI d'une PR venant d'un fork ne démarre qu'après l'accord du mainteneur. Elle n'a accès à aucun secret.
- La CI d'une PR lance les tests et le lint sans publier d'APK. Pour essayer une modification, compilez l'APK debug vous-même : il s'installe à côté de l'application, n'y mettez pas de données réelles.
- Une PR externe est fusionnée quand **la CI est verte, le mainteneur l'a approuvée et toutes les conversations sont résolues**. Les modifications de `.github/`, des fichiers Gradle, de `scripts/` et du manifeste sont relues ligne à ligne, car elles s'exécutent ensuite avec la clé de signature.
- La fusion se fait en *squash* : un seul commit par PR sur `main`.

## DCO (Developer Certificate of Origin)

Chaque commit d'une contribution externe doit se terminer par :

```
Signed-off-by: Prénom Nom <adresse@exemple.org>
```

`git commit -s` l'ajoute pour vous. Par cette ligne, vous certifiez avoir le droit de proposer ce code sous la licence du projet, selon les termes du [Developer Certificate of Origin 1.1](https://developercertificate.org/). Une adresse `noreply` de GitHub convient.

Si vous vous aidez d'un outil d'IA, vous restez responsable du code proposé : relisez-le, testez-le et signez-le comme le vôtre.

## Licence

Carnet Santé est distribué sous licence **GNU GPL version 3 ou ultérieure** ([LICENSE](LICENSE)). Toute contribution est publiée sous cette même licence.
