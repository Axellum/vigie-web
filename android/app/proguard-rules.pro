# The app's keep rules for R8 (release and benchmark builds). The libraries bring their own (MapLibre, OkHttp,
# kotlinx.serialization, WorkManager, Glance, Firebase); only what they cannot know is here.

# Keep the names in the stack traces of a crash report readable against the mapping file.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# GlanceAppWidgetManager keys widgets by their GlanceAppWidget class name: R8 must never merge or rename subclasses,
# otherwise distinct widgets (Place, Frise, Clock, Express) collide on update.
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidget
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
