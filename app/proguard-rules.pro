# SPDX-License-Identifier: GPL-3.0-or-later

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature

# Application entry points and Android custom views
-keep public class io.github.drawerdev.pathpocket.PathPocketApp
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# BRouter AIDL IPC interfaces and Binder stubs
-keep class btools.routingapp.** { *; }

# Mapsforge map rendering, themes, and POI SQLite support
-keep class org.mapsforge.** { *; }
-dontwarn org.mapsforge.**

# Must stay an object: see RoadGraphRouter.Ends (Android 7.0 loses double parameters).
-keep,allowobfuscation class io.github.drawerdev.pathpocket.core.RoadGraphRouter$Ends { *; }
