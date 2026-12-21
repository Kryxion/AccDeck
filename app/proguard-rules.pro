# AccDeck ProGuard / R8 rules

# Keep line numbers for crash stack traces while hiding local source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve persisted preference enum names used by PreferencesRepository.
-keepclassmembers enum io.github.kryxion.accdeck.data.local.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve kotlinx.serialization generated serializers for AccDeck models.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class io.github.kryxion.accdeck.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.kryxion.accdeck.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.kryxion.accdeck.**$$serializer { *; }
