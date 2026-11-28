# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.farouk.sys.**$$serializer { *; }
-keepclassmembers class com.farouk.sys.** {
    *** Companion;
}
-keepclasseswithmembers class com.farouk.sys.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room & Hilt
-keep class * extends androidx.room.RoomDatabase
-keep @dagger.hilt.android.AndroidEntryPoint class *
-keep @dagger.hilt.android.HiltAndroidApp class *
-dontwarn androidx.work.**
-dontwarn okhttp3.**
-dontwarn okio.**
