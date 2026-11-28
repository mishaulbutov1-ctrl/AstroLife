plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.astrolife.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.astrolife.app"; minSdk = 26; targetSdk = 36
        versionCode = (System.getenv("ASTROLIFE_VERSION_CODE") ?: "23").toInt()
        versionName = "0.3.5"
    }
    val keyFile = System.getenv("ASTROLIFE_KEYSTORE_FILE")
    val secretPassword = System.getenv("ASTROLIFE_KEYSTORE_PASSWORD")
    if (!keyFile.isNullOrBlank() && !secretPassword.isNullOrBlank()) {
        signingConfigs.create("stable") {
            storeFile = file(keyFile); storePassword = secretPassword
            keyAlias = "astrolife"; this.keyPassword = secretPassword; storeType = "PKCS12"
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("stable")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.webkit:webkit:1.13.0")
    implementation("androidx.core:core:1.15.0")
    testImplementation("junit:junit:4.13.2")
}
