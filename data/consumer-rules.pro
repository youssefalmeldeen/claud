# SQLCipher uses JNI; keep its classes intact under R8.
-keep class net.zetetic.database.** { *; }
-keep class net.zetetic.** { *; }
