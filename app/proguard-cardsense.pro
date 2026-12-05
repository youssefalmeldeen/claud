# CardSense release rules (in addition to proguard-rules.pro).
# SQLCipher uses JNI: keep its classes and native-facing members.
-keep class net.zetetic.database.** { *; }
-keep class net.zetetic.database.sqlcipher.** { *; }
-dontwarn net.zetetic.**
# WorkManager workers are created by class name.
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
# org.json is part of Android; nothing to keep.
# No logging in release builds: strip Log calls (SMS text must never reach logcat).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}
