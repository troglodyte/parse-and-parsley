# Stack traces in bug reports stay readable: the app is open source, so there is nothing to hide.
-dontobfuscate

# An optional JPEG 2000 decoder for PDFs that the app does not include.
-dontwarn com.gemalto.jp2.JP2Decoder

# The ML Kit text reader's native code and its protobuf messages look classes and fields up by name.
# Without these rules every photo import fails, and only on a device: check one after changing them.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
