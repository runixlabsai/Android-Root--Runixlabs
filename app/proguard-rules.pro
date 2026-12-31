# Keep source file and line numbers for readable release crash stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep AIDL interfaces and Shizuku UserService loaded reflectively by Shizuku server
-keep class com.example.shizuku.EdgeShellUserService { *; }
-keep interface com.example.shizuku.IEdgeShellService { *; }
-keep class com.example.shizuku.IEdgeShellService$Stub { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# Keep libsu shell classes invoked via reflection
-keep class com.topjohnwu.superuser.** { *; }
-dontwarn com.topjohnwu.superuser.**

# Keep Room database implementations and entity fields
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keepclassmembers class * {
    @androidx.room.TypeConverter *;
}

# Keep BroadcastReceiver, Services, and AppWidget entry points
-keep public class com.example.system.EdgeAutomationReceiver
-keep public class com.example.system.EdgeQuickSettingsTile
-keep public class com.example.system.McpToggleTileService
-keep public class com.example.system.EdgeMaintenanceJobService
-keep public class com.example.system.EdgeStatusWidgetProvider
-keep public class com.example.mcp.McpForegroundService
