// Test-only helper: plays a speech clip as ordinary media so the caption app can capture it.
plugins {
    id("com.android.application")
}
android {
    namespace = "com.charles.speechplayer"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.charles.speechplayer"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
}
