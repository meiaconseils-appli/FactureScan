plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.meia.facturescan"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.meia.facturescan"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    buildFeatures {
        compose = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    compileOptions {
        // Nécessaire pour Apache POI (API java.time/nio utilisées en interne)
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
    }
    packaging {
        resources {
            // Conflits META-INF classiques avec POI / Drive sur Android
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/INDEX.LIST",
                "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    val composeVer = "1.6.8"
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.compose.ui:ui:$composeVer")
    implementation("androidx.compose.material3:material3:1.2.1")
    implementation("androidx.compose.ui:ui-tooling-preview:$composeVer")
    debugImplementation("androidx.compose.ui:ui-tooling:$composeVer")

    implementation("androidx.appcompat:appcompat:1.7.0")

    // OCR 100 % local (ML Kit, modèle embarqué, aucune donnée envoyée)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    // Google Drive (REST) + authentification
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    implementation("com.google.api-client:google-api-client-android:2.4.0") {
        exclude(group = "org.apache.httpcomponents")
    }

    implementation("com.google.apis:google-api-services-drive:v3-rev20261206-2.9.4") {
    exclude(group = "org.apache.httpcomponents")
    }
    // Lecture/écriture du classeur .xlsx
    implementation("org.apache.poi:poi-ooxml:5.2.5")
}
