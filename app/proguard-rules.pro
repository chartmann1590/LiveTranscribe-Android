# R8 rules for the minified release builds.
# Libraries such as Firebase, ML Kit, AdMob, Play Billing, Retrofit, WorkManager
# and DataStore ship their own rules; only what they don't cover is listed here.

# Readable Crashlytics stack traces (the mapping file is uploaded at build time).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Vosk talks to its native library through JNA, which finds classes, fields and
# methods by name at runtime.
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**

# Moshi reads these JSON models with Kotlin reflection (KotlinJsonAdapterFactory),
# so their names, constructors and Kotlin metadata must survive.
-keep class kotlin.Metadata { *; }
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
-keep class com.charles.livecaptionn.translation.LibreLanguage { *; }
-keep class com.charles.livecaptionn.translation.TranslateRequest { *; }
-keep class com.charles.livecaptionn.translation.TranslateResponse { *; }
-keep class com.charles.livecaptionn.data.feedback.CreateIssueRequest { *; }
-keep class com.charles.livecaptionn.data.feedback.Github* { *; }
-keep class com.charles.livecaptionn.data.feedback.PostCommentRequest { *; }
-keep class com.charles.livecaptionn.data.feedback.Upload* { *; }
-keep class com.charles.livecaptionn.data.feedback.BugReport { *; }

# Entitlements, audio source and engine choices are saved by enum name, and must
# still be readable after an update from an older version.
-keepclassmembers,allowoptimization enum com.charles.livecaptionn.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Some error messages show the exception's class name when it has no message.
-keepnames class * extends java.lang.Throwable
