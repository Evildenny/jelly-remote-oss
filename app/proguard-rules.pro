# The Jellyfin SDK, kotlinx.serialization, OkHttp, Hilt and navigation (and, in the Play edition,
# Play Billing) ship their own
# R8 rules. Add app-specific keep rules here if R8 strips something.

# Keep file names and line numbers in crash stack traces; Play de-obfuscates them with the mapping
# file that goes up inside the app bundle.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The Jellyfin SDK's logging library (kotlin-logging) can hand off to SLF4J when an app includes it.
# This app doesn't, and kotlin-logging falls back to Android's log without it.
-dontwarn org.slf4j.**

# review-ktx 2.0.2 refers to an annotation from Play services that isn't on the classpath; it's only
# an annotation, so nothing needs it at run time.
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite
