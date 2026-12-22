# Shizuku.newProcess is called by reflection (see ShizukuShell).
-keepclassmembers class rikka.shizuku.Shizuku { *** newProcess(...); }

# Run by app_process as root for the bottom touch lock (TouchLock).
-keep class com.brumeh.pockethinge.touch.TouchLockCli { public static void main(java.lang.String[]); }

# Run by app_process as root to power a panel off and on (ScreenOff).
-keep class com.brumeh.pockethinge.screens.PanelPowerCli { public static void main(java.lang.String[]); }
