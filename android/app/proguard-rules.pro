# The app's keep rules for R8 (release and benchmark builds). The libraries bring their own (MapLibre, OkHttp,
# kotlinx.serialization, WorkManager, Glance, Firebase); only what they cannot know is here.

# Keep the names in the stack traces of a crash report readable against the mapping file.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
