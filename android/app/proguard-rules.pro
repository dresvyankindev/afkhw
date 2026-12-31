# Правила R8 для release-сборки (сейчас minify выключен, файл на будущее).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.afkhw.study.** {
    *** Companion;
}
-keepclasseswithmembers class com.afkhw.study.** {
    kotlinx.serialization.KSerializer serializer(...);
}
