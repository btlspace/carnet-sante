# Room, Compose, serialization and SQLCipher ship consumer rules.
# Bouncy Castle is used only for the directly referenced Argon2id implementation;
# the app does not register a reflection-based Bouncy Castle JCA provider.

# WorkManager builds its input merger by reflection (Class.newInstance): without its no-argument constructor, R8 left
# OverwritingInputMerger unusable and Glance's SessionWorker never ran, so the widgets stayed on their loading layout.
-keep class * extends androidx.work.InputMerger { <init>(); }
-keepnames class androidx.work.InputMerger
# The workers themselves are created by reflection too, with (Context, WorkerParameters).
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }

# Glance creates the action callbacks by reflection (no-argument constructor): without it, R8 left a touched mood face,
# « Changer » and « Pris » doing nothing (NoSuchMethodException NoteMoodAction.<init>).
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
# Each widget is found by its own class (GlanceAppWidgetManager.getGlanceIds): R8 merged the five GlanceAppWidget classes
# into one, so a refresh drew « Prises du jour » in every widget.
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }

# ONNX Runtime's native code creates and reads its Java classes (OrtSession, OnnxTensor, NodeInfo…) through JNI, by name.
-keep class ai.onnxruntime.** { *; }
