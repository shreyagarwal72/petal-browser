import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing lives outside the repo: ~/.ark-signing/signing.properties (or the file named by
// ARK_SIGNING) points at the keystore and password (new.store / new.alias / new.pass). Without it, release
// builds come out unsigned and debug builds use the normal Android debug key.
//
// Releases are signed with the new key ONLY, with no rotation lineage. 1.6.0 shipped a v3 rotation
// (old key -> new key), but then Android reports the original, leaked key as the app's identity
// (signingCertificateHistory[0], which androidx CallingAppInfo checks against privileged-browser allow
// lists) while Bitwarden & co. record the current key when you trust a browser. The two never match, so
// every passkey request failed with "browser signature does not match". Phones on 1.6.0 accept a
// new-key-only update and drop the old key from their history; phones still on 1.5.x or older must
// install 1.6.0 first (or reinstall).
val signing = Properties().apply {
    val f = file(System.getenv("ARK_SIGNING") ?: "${System.getProperty("user.home")}/.ark-signing/signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasSigning = signing.getProperty("new.store") != null

android {
    namespace = "dev.vis.ark"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.petal.browser.ark"
        minSdk = 26
        targetSdk = 36
        versionCode = 45
        versionName = "1.14.1"
        buildConfigField("String", "UPDATE_REPO", "\"shreyagarwal72/ark-browser\"")
        // SHA-256 of Ark's release signing certificate. The updater won't install an APK signed with anything else,
        // even one that came from the right GitHub repository.
        buildConfigField("String", "UPDATE_CERT_SHA256", "\"43686640ccf63073fb45e642d1d5e2fab7ac8672d00fbb0e5f046c2632f5f890\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // -ParkIdSuffix=.base installs a second copy next to the normal one (side-by-side benchmarking).
        providers.gradleProperty("arkIdSuffix").orNull?.let { applicationIdSuffix = it }
    }

    flavorDimensions += "abi"
    productFlavors {
        create("arm64") {
            dimension = "abi"
            ndk { abiFilters += "arm64-v8a" }
        }
        // 32-bit ARM: Android Go phones (e.g. Infinix Smart 9) run a 32-bit-only system even on 64-bit CPUs.
        create("arm32") {
            dimension = "abi"
            ndk { abiFilters += "armeabi-v7a" }
        }
        create("x64") {
            dimension = "abi"
            ndk { abiFilters += "x86_64" }
        }
    }

    signingConfigs {
        if (hasSigning) create("ark") {
            storeFile = file(signing.getProperty("new.store"))
            storePassword = signing.getProperty("new.pass")
            keyAlias = signing.getProperty("new.alias")
            keyPassword = signing.getProperty("new.pass")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasSigning) signingConfigs.getByName("ark") else null
        }
        debug {
            if (hasSigning) signingConfig = signingConfigs.getByName("ark")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version") }
    }
}

dependencies {
    val gecko = "161.0.20261118180411"
    "arm64Implementation"("org.mozilla.geckoview:geckoview-arm64-v8a:$gecko")
    "arm32Implementation"("org.mozilla.geckoview:geckoview-armeabi-v7a:$gecko")
    "x64Implementation"("org.mozilla.geckoview:geckoview-x86_64:$gecko")

    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3:1.5.0-rc01")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // On-device tests: ./gradlew connectedX64DebugAndroidTest (emulator) or connectedArm64DebugAndroidTest (phone)
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.5.2")
    androidTestImplementation("androidx.test:core:1.5.0")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
}
