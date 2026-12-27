plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "app.skinnylauncher"
    compileSdk = 34
    defaultConfig { applicationId = "app.skinnylauncher"; minSdk = 26; targetSdk = 34; versionCode = 8; versionName = "1.4.1" }
    buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("debug"); isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt")) } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }
    kotlinOptions { jvmTarget = "1.8" }
    androidResources { noCompress += "mp4" }
}
dependencies { testImplementation("junit:junit:4.13.2"); testImplementation("org.json:json:20240303") }
