# Classes that libraries create by name. Their own rules keep only the class, and since version 9 the Android
# Gradle plugin no longer keeps the constructor with it (android.r8.strictFullModeForKeepRules).
# Room, for WorkManager's database: without it the app crashes at start.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
# WorkManager, which updates the widgets.
-keep class * extends androidx.work.InputMerger { <init>(); }
# Glance: what a button of a widget does (PlayWidgetAudioAction).
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
