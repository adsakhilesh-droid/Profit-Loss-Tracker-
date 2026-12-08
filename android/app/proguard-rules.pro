# kotlinx.serialization: keep generated serializers for @Serializable classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.tradetracker.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.tradetracker.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# JavaScript bridge used once to move data from the old web version
-keepclassmembers class com.tradetracker.app.data.LegacyMigrator$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
