plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "ai.prompix.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "ai.prompix.android"
        minSdk = 26
        targetSdk = 36
        manifestPlaceholders["verifyWebsiteLinks"] = "false"
        versionCode = 5
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets {
        getByName("main").baselineProfiles.srcDir("src/main/generated/baselineProfiles")
        listOf("benchmark", "profileGen").forEach { name ->
            maybeCreate(name).apply {
                java.srcDir(rootProject.file("benchmark/target/java"))
                assets.srcDir(rootProject.file("benchmark/target/assets"))
                manifest.srcFile(rootProject.file("benchmark/target/AndroidManifest.xml"))
            }
        }
        listOf("debug", "preview", "benchmark", "profileGen").forEach { name ->
            maybeCreate(name).java.srcDir("src/noPlayReview/java")
        }
        listOf("release", "preview", "debug").forEach { name ->
            maybeCreate(name).java.srcDir("src/standard/java")
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            manifestPlaceholders["verifyWebsiteLinks"] = "true"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        for (variant in listOf("benchmark", "profileGen")) {
            create(variant) {
                initWith(getByName("release"))
                manifestPlaceholders["verifyWebsiteLinks"] = "false"
                applicationIdSuffix = if (variant == "benchmark") ".benchmark" else ".profilegen"
                signingConfig = signingConfigs.getByName("debug")
                matchingFallbacks += "release"
                isMinifyEnabled = variant == "benchmark"
                isShrinkResources = variant == "benchmark"
            }
        }
        create("preview") {
            initWith(getByName("release"))
            manifestPlaceholders["verifyWebsiteLinks"] = "false"
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview.${defaultConfig.versionCode}"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.11.01"))
    implementation("androidx.activity:activity-compose:1.12.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.navigation3:navigation3-ui:1.0.0")
    implementation("androidx.window:window:1.4.0")
    implementation("androidx.browser:browser:1.9.0")
    releaseImplementation("com.google.android.play:review:2.0.2")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.11.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
