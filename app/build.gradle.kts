plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Public identifiers, supplied by environment or Gradle property. Never put a secret here.
fun publicId(name: String): String =
    providers.environmentVariable(name).orElse(providers.gradleProperty(name)).getOrElse("")
        .filter { it.isLetterOrDigit() || it in "._-" }

android {
    // Release signing comes from the environment, so no key or password is stored in the repository.
    val keystore = System.getenv("POCKETCMS_KEYSTORE_FILE")
    if (!keystore.isNullOrEmpty()) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("POCKETCMS_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("POCKETCMS_KEY_ALIAS")
            keyPassword = System.getenv("POCKETCMS_KEY_PASSWORD")
        }
    }
    namespace = "com.pocketcms"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.pocketcms"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "1.1.2"
        buildConfigField("String", "GITHUB_CLIENT_ID", "\"${publicId("POCKETCMS_GITHUB_CLIENT_ID")}\"")
        buildConfigField("String", "GITHUB_APP_SLUG", "\"${publicId("POCKETCMS_GITHUB_APP_SLUG")}\"")
    }
    // SnakeYAML references java.beans in code paths the app never calls.
    lint { disable += "InvalidPackage" }
    buildFeatures { compose = true
        buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":domain"))
    implementation(project(":data"))
    implementation(project(":core:designsystem"))
    implementation(project(":integrations:github"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:content"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:publishing"))
    implementation(project(":feature:media"))
    implementation(project(":feature:dashboard"))
    implementation(project(":feature:projects"))
    implementation(project(":feature:settings"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
}
