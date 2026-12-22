plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "org.fb2player.library"
    compileSdk = 36
    defaultConfig { minSdk = 30; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets.getByName("androidTest").assets.srcDir(rootProject.file("test-data/books"))
    testOptions { unitTests.all { it.systemProperty("projectRoot", rootProject.projectDir.absolutePath) } }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
