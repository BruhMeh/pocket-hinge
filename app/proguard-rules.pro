# Shizuku.newProcess is called by reflection (see ShizukuShell).
-keepclassmembers class rikka.shizuku.Shizuku { *** newProcess(...); }

# Run by app_process as root for the bottom touch lock (TouchLock).
-keep class com.brumeh.pockethinge.touch.TouchLockCli { public static void main(java.lang.String[]); }
