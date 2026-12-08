import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Supabase publishable (anon) key: never hardcoded in source (AppDoctor gate,
// see docs/APPDOCTOR.md). Local devs put `supabase.anon.key=...` in the
// gitignored local.properties; CI passes the SUPABASE_ANON_KEY secret/env.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val supabaseAnonKey = (System.getenv("SUPABASE_ANON_KEY")
    ?: localProps.getProperty("supabase.anon.key", "")).replace("\"", "")
if (supabaseAnonKey.isBlank()) {
    logger.warn(
        "SUPABASE_ANON_KEY is empty: cloud sync will fail at runtime. " +
            "Set supabase.anon.key in local.properties (see docs/APPDOCTOR.md)."
    )
}

android {
    namespace = "com.jupiterconnect"
    compileSdk = 35

    defaultConfig {
        // Keep the original package identity: Play Protect trusts this package
        // from earlier installs, while a brand-new package is flagged as an
        // unknown sideload even though the signing key is identical.
        applicationId = "com.jupiterconnect"
        minSdk = 26
        targetSdk = 35
        versionCode = 41
        versionName = "0.8.3"
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
    }

    signingConfigs {
        // Local keystore is never committed; CI falls back to the debug key.
        val props = Properties().apply {
            val f = rootProject.file("keystore.properties")
            if (f.exists()) f.inputStream().use { load(it) }
        }
        if (props.containsKey("storeFile")) {
            create("release") {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Sign debug with the same project key as release so an installed
        // Jupiter Connect can be upgraded in place. Without this, debug builds
        // use the shared Android Debug key and `adb install -r` (or a tapped
        // update) fails with INSTALL_FAILED_UPDATE_INCOMPATIBLE.
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Dark, keyless parked-spot map. No Google Maps API key is needed.
    implementation("org.osmdroid:osmdroid-android:6.1.20")

    // Fused location for weather spot hunts: LocationManager delivery and
    // provider caches freeze screen-off on many OEMs (weather pinned to
    // the ride-start point), while fused still delivers with the
    // location foreground-service type held.
    implementation("com.google.android.gms:play-services-location:21.0.1")
    // play-services-location drags in fragment 1.0.0, which trips lint's
    // InvalidFragmentVersionForActivityResult against activity-ktx 1.9.3;
    // pin the matching modern fragment explicitly.
    implementation("androidx.fragment:fragment-ktx:1.8.5")

    // 2x2 "Last ride" home-screen widget.
    implementation("androidx.glance:glance-appwidget:1.1.0")
    implementation("androidx.glance:glance-material3:1.1.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    // android.jar's org.json is a stub in JVM unit tests; use the real parser.
    testImplementation("org.json:json:20240303")
}
