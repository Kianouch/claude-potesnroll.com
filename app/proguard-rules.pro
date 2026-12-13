# Le code de l'appli est petit : on le garde tel quel (classes citées dans le manifeste,
# les réglages XML et WorkManager), R8 ne réduit que les bibliothèques.
-keep class com.potesnroll.app.** { *; }

# jsoup : dépendances optionnelles absentes
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.annotations.**
