import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ---------------------------------------------------------------------------
// Contournement Windows : lorsque le chemin du projet contient des caractères
// non ASCII (ex. « Projet par défaut »), le worker de test JVM décode mal le
// fichier @classpath écrit par Gradle -> ClassNotFoundException.
// On déplace alors uniquement les sorties de build vers un dossier ASCII.
// ---------------------------------------------------------------------------
val relocatedBuildDir: File? = run {
    val nonAscii = rootDir.absolutePath.any { it.code > 127 }
    if (!nonAscii) return@run null
    val base = File(System.getProperty("java.io.tmpdir"), "gestionnaire-fichiers-build")
    if (base.absolutePath.any { it.code > 127 }) return@run null
    File(base, "${rootProject.name}/${project.name}")
}
if (relocatedBuildDir != null) {
    layout.buildDirectory.set(relocatedBuildDir)
    logger.lifecycle(
        "Chemin de projet non ASCII détecté : sorties de build déplacées vers ${relocatedBuildDir.absolutePath}",
    )
}

// Clé de signature release dédiée (hors clé de debug). Les secrets sont dans
// keystore.properties et le keystore dans keystore/release.jks.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}

android {
    namespace = "fr.gestionnaire.fichiers"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "fr.gestionnaire.fichiers"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "1.7"
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
            // Schémas de signature APK v2 (Android 7+) et v3 (Android 9+).
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            // Application sans réflexion : pas besoin de minification ni de règles ProGuard.
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    // Expose BuildConfig.VERSION_NAME (écran Paramètres) pour éviter un numéro de version en dur.
    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        // Ressources Android réelles (R.*, thème, layout) pour les tests Robolectric.
        unitTests.isIncludeAndroidResources = true
    }
}

// Message clair si l'on tente de construire une release sans les secrets de signature.
gradle.taskGraph.whenReady {
    val needsReleaseSigning = allTasks.any {
        it.project == project && (
            it.name.startsWith("assembleRelease") ||
                it.name.startsWith("bundleRelease") ||
                it.name.startsWith("packageRelease") ||
                it.name.startsWith("signRelease")
            )
    }
    if (needsReleaseSigning && !keystorePropertiesFile.exists()) {
        throw GradleException(
            "keystore.properties introuvable à la racine du projet : " +
                "voir la section « Signature release » du README.",
        )
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Uniquement sur la JVM des tests : org.json réel à la place du stub d'android.jar.
    testImplementation("org.json:json:20240303")
    // Uniquement sur la JVM des tests : framework Android simulé (aucun code embarqué dans l'APK).
    testImplementation("org.robolectric:robolectric:4.15.1")
}
