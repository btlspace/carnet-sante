# Captures des widgets, PR 42 (5ee545f)

Émulateur API 35, Launcher3, écran 1440 × 3120 à 560 dpi (≈ 412 × 915 dp, comme un Galaxy S24+).
APK release minifiée (R8), signée avec app/debug.keystore.

1. Page 1, clair : Accès rapide, Bébé, Humeur, chacun sur une rangée (≈ 303 × 128 dp).
2. Carnet santé 4 × 2 (≈ 303 × 269 dp) : pas de rangée d'accès rapide, grands vides en haut et en bas.
3. Après une mise à jour de l'APK : les trois widgets affichent « Prises du jour » (classes GlanceAppWidget fusionnées par R8).
4. et 5. Même écran en sombre, avec en plus deux règles R8 testées en local (non poussées) :
   -keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
   -keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }

## Commit 89d5037 (R8 + SizeMode.Responsive)

Même émulateur, release minifiée signée avec app/debug.keystore, dans le dossier `89d5037/`.

1. Page 1, clair : libellés visibles sous les pastilles d'Accès rapide et de Bébé, sur une rangée.
2. Carnet santé 4 × 2 : bandeau avec « Pris » sur la prise de 20:00, 5 visages, 4 accès légendés.
3. Page 1, sombre : Humeur notée, « Bien · 20:01 » et « Changer ».
4. Carnet santé 4 × 2, sombre, après « Pris » : « Tout est noté ».
