plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.hackbravia.home"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.hackbravia.home"
        minSdk = 28
        targetSdk = 35
        versionCode = 15
        versionName = "0.8.6-arte"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}


