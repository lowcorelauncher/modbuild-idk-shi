-dontshrink
-dontoptimize
-allowaccessmodification
-overloadaggressively
-repackageclasses 'dev.lowcore.a'
-renamesourcefileattribute 'SourceFile'

-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeInvisibleParameterAnnotations,Signature,InnerClasses,EnclosingMethod,BootstrapMethods

# Keep Fabric client entrypoint intact for fabric.mod.json instantiation
-keep public class dev.lowcore.LowCoreClient {
    public <init>();
    public void onInitializeClient();
}

# Keep Fabric Mixins intact so lowcore.mixins.json and refmaps match 100%
-keep class dev.lowcore.mixin.** { *; }

# Keep Enum values()/valueOf() for ConfigManager deserialization
-keepclassmembers class * extends java.lang.Enum {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep Zero-Lag Replay engine structs intact
-keep class dev.lowcore.replay.** { *; }

-dontnote **
-dontwarn **
