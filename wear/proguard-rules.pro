# Keep Health Journal Wear OS companion classes intact for R8/Proguard shrinking.
-keepattributes Signature,RuntimeVisibleAnnotations,AnnotationDefault,EnclosingMethod,InnerClasses,*Annotation*

# Room: entities and database implementations referenced via generated code.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *

# WorkManager 2.9.0 consumer rules omit `{ <init>(); }` on InputMerger.
-keep class * extends androidx.work.InputMerger {
    public <init>();
}

# Gson & Wearable Data Layer wire DTOs serialized via reflection.
-keep class sun.misc.Unsafe { *; }
-keep class com.google.gson.stream.** { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keep class * implements com.google.gson.TypeAdapter
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keep class com.example.healthjournal.core.sync.** { *; }
-keep class com.example.healthjournal.core.domain.** { *; }
-keep class com.example.healthjournal.wear.workout.** { *; }

# Strip verbose and debug logs in minified builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
