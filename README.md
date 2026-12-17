# Captures des widgets, PR 42 (5ee545f)

Émulateur API 35, Launcher3, écran 1440 × 3120 à 560 dpi (≈ 412 × 915 dp, comme un Galaxy S24+).
APK release minifiée (R8), signée avec app/debug.keystore.

1. Page 1, clair : Accès rapide, Bébé, Humeur, chacun sur une rangée (≈ 303 × 128 dp).
2. Carnet santé 4 × 2 (≈ 303 × 269 dp) : pas de rangée d'accès rapide, grands vides en haut et en bas.
3. Après une mise à jour de l'APK : les trois widgets affichent « Prises du jour » (classes GlanceAppWidget fusionnées par R8).
4. et 5. Même écran en sombre, avec en plus deux règles R8 testées en local (non poussées) :
   -keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
   -keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }
