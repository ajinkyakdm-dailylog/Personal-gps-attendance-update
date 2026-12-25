# Keep Room database, entities, and DAOs
-keep class com.personal.attendance.v2.data.db.** { *; }
-keep class com.personal.attendance.v2.data.model.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Keep Receivers and Workers referenced by manifest / WorkManager
-keep class com.personal.attendance.v2.geofence.** { *; }

# Keep Google Play Services Location classes
-keepattributes Signature
-keepattributes *Annotation*
