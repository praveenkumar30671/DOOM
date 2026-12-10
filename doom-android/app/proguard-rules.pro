-keepattributes *Annotation*
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class com.doom.media.data.db.** { *; }
-dontwarn androidx.media3.**
