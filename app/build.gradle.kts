plugins {
    id("com.android.application")
    kotlin("plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
android {
    namespace = "fr.carnetsante"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "fr.carnetsante"
        minSdk = 31
        targetSdk = 36
        versionCode = providers.environmentVariable("CARNET_VERSION_CODE").orNull?.toInt() ?: 1
        versionName = providers.environmentVariable("CARNET_VERSION_NAME").orNull ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appLabel"] = "Carnet Santé"
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    signingConfigs {
        // Clé debug publique versionnée : tous les APK debug, locaux comme CI,
        // portent la même signature et se mettent donc à jour entre eux.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("releaseLocal") {
            val path = providers.environmentVariable("CARNET_KEYSTORE").orNull
            if (path != null) {
                storeFile = file(path)
                storePassword = providers.environmentVariable("CARNET_STORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("CARNET_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("CARNET_KEY_PASSWORD").orNull
            }
        }
    }
    buildTypes {
        // Paquet distinct : le build debug s'installe à côté de la release
        // (coffre et données séparés) au lieu de la remplacer.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appLabel"] = "Carnet Santé (debug)"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("releaseLocal")
        }
    }
    packaging {
        resources.excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/LICENSE*", "META-INF/NOTICE*")
        // Native libraries compressed in the APK (ONNX Runtime weighs on the download), extracted at install.
        jniLibs.useLegacyPackaging = true
    }
}
// Document reading runs on arm64-v8a, and on x86_64 for the emulator of debug builds: ONNX Runtime and llama.cpp (Llamatik,
// « Lecture avancée ») are left out elsewhere. SQLCipher keeps all its architectures.
androidComponents {
    onVariants { variant ->
        val abis = if (variant.buildType == "release") listOf("armeabi-v7a", "x86", "x86_64") else listOf("armeabi-v7a", "x86")
        val native = listOf("libonnxruntime*.so", "libllama*.so", "libggml*.so", "libomp.so", "libwhisper.so", "libparakeet.so")
        abis.forEach { abi -> native.forEach { lib -> variant.packaging.jniLibs.excludes.add("lib/$abi/$lib") } }
    }
}
dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.fragment:fragment-ktx:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.biometric:biometric:1.4.0")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("net.zetetic:sqlcipher-android:4.22.0")
    implementation("androidx.sqlite:sqlite:2.7.1")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")
    implementation("androidx.datastore:datastore-preferences-core:1.3.0")
    // QR codes: ZXing core draws and reads them (no Google Play services), CameraX films for the scanner.
    implementation("com.google.zxing:core:3.6.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // Profile sync: the WebDAV transport (fr.carnetsante.share.ShareWebDav).
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    // Document reading (rule 61): the PP-OCRv6 models of assets/ocr run on the phone.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    // « Lecture avancée des ordonnances », optional: llama.cpp (MIT) runs the downloaded model on the phone.
    implementation("com.llamatik:core:2.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
