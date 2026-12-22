plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "org.fb2player.ruvoice"
    compileSdk = 36
    defaultConfig { minSdk = 30; ndk { abiFilters += listOf("arm64-v8a", "x86_64") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += listOf("ptl", "bin") }
}
dependencies { implementation("org.pytorch:pytorch_android_lite:2.1.0") }
