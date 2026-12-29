# R8 release rules for GooseSSH.
# AndroidX/Glance/Compose consumer rules are bundled with their libraries.
# Keep crash stack traces useful without keeping debug metadata in the APK.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room instantiates generated database implementations (WorkDatabase_Impl via
# WorkManager/Glance) reflectively, so keep their generated constructors.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}

# The vendored termlib native library resolves callbacks, record types and native
# methods by exact class/method name through JNI.
-keep class org.connectbot.terminal.** { *; }
