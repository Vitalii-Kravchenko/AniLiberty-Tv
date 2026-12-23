# kotlinx.serialization: сохраняем сериализаторы моделей API и маршрутов навигации
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class com.anilibertytv.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.anilibertytv.**$$serializer { *; }
# Ktor/OkHttp тянут необязательные классы
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
# В журнал и отчёты пишется имя ошибки: после сжатия там стояло «нет интернета: sb»
-keepnames class * extends java.lang.Throwable
