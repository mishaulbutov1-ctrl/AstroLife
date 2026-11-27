plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android { namespace = "com.astrolife.app"; compileSdk = 36
 defaultConfig { applicationId = "com.astrolife.app"; minSdk = 26; targetSdk = 36; versionCode = 9; versionName = "0.3.3" }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("androidx.work:work-runtime-ktx:2.10.1"); implementation("androidx.webkit:webkit:1.13.0") }
