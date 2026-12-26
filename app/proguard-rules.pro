# Keep Keyora IME service & settings entry points
-keep public class com.keyora.ime.KeyoraImeService
-keep public class com.keyora.ime.settings.KeyoraSettingsActivity
# Compile-time annotations referenced by Tink (via security-crypto); not needed at runtime
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
# WorkManager opens its Room database by reflection. Room 2.6's own rule keeps that class but not its constructor, so R8
# removes the constructor and the app crashes as soon as it starts. Only release builds show it
-keepclassmembers class * extends androidx.room.RoomDatabase { <init>(); }
