plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.eynnzerr.telemetrycleaner"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.android.compileSdkMinor.get().toInt()

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        consumerProguardFiles("proguard-rules.pro")
        // Keep the upstream identity in diagnostics/update metadata. This is a library namespace,
        // not the installed UniCanta package; the latter is separately protected from mutations.
        buildConfigField("String", "APPLICATION_ID", "\"com.eynnzerr.telemetrycleaner\"")
        buildConfigField("String", "VERSION_NAME", "\"1.7\"")
        buildConfigField("int", "VERSION_CODE", "10")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(platform(libs.tc.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.tc.compose.animation)
    implementation(libs.tc.compose.material3)
    implementation(libs.tc.compose.ui)
    implementation(libs.tc.compose.ui.graphics)
    implementation(libs.tc.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.tc.datastore.preferences)
    implementation(libs.tc.lifecycle.runtime.ktx)
    implementation(libs.tc.lifecycle.runtime.compose)
    implementation(libs.tc.navigation3.runtime)
    implementation(libs.tc.navigation3.ui)
    implementation(libs.tc.koin.android)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.dhizuku.api)
    implementation(libs.hiddenapibypass)
    implementation(libs.tc.libsu.core)
    implementation(libs.tc.kotlinx.serialization.core)
}
