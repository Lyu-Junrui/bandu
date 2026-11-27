plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    useLibrary("android.test.runner")
    useLibrary("android.test.base")
    namespace = "cn.aibandu"
    compileSdk = 36
    defaultConfig {
        applicationId = "cn.aibandu"
        minSdk = 26
        targetSdk = 36
        versionCode = 88
        versionName = "0.19.2"
        testInstrumentationRunner = "android.test.InstrumentationTestRunner"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

    testOptions { unitTests.isReturnDefaultValues = true }
}
dependencies {
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
