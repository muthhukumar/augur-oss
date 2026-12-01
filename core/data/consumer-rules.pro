# SQLCipher is reached through JNI; keep its classes and native-facing members.
-keep class net.zetetic.database.** { *; }

# protobuf-lite reads message fields by name through reflection (DataStore settings).
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
