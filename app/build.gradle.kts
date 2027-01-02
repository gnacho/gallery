import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("keystore.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

// The version code comes from the version name, so stable and dev builds of the package order
// correctly: ((X * 100 + Y) * 1000 + Z) * 1000 + n, with n = 999 for the stable X.Y.Z and
// n = 1..998 for X.Y.Z-dev.n. Versions up to 0.1.5 were published with codes 1 to 6.
val stableBuild = 999

fun versionCodeOf(version: String, n: Int): Int {
    val (x, y, z) = version.split('.').map { it.toInt() }
    require(y in 0..99 && z in 0..999 && n in 1..stableBuild) { "version $version build $n is out of range" }
    return ((x * 100 + y) * 1000 + z) * 1000 + n
}

/** The version after a release: 0.1.5 -> 0.1.6. */
fun nextVersion(version: String): String =
    version.substringBeforeLast('.') + "." + (version.substringAfterLast('.').toInt() + 1)

// -PdevBuild=n, which scripts/publish-dev.sh works out from the F-Droid repository.
val devBuildNumber = (findProperty("devBuild") as String?)?.toInt()
if (devBuildNumber == null && gradle.startParameter.taskNames.any { it.contains("Dev") }) {
    throw GradleException("The dev build needs its number: ./gradlew :app:assembleDev -PdevBuild=N")
}

android {
    namespace = "app.galeria"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "app.galeria"
        minSdk = 35
        targetSdk = 36
        versionName = "0.1.5"
        versionCode = versionCodeOf(versionName!!, stableBuild)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Only the maintainer has keystore.properties. CI and fresh clones must still
        // build the minified release, so without it there is no signing config at all:
        // an empty one makes packaging fail instead of producing an unsigned APK.
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The release build with the name and code of a dev build of the next version.
        create("dev") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // Lists the languages of res/values-* in the system's per-app language setting.
    androidResources {
        generateLocaleConfig = true
    }

    // AGP otherwise puts the dependency list in the APK signing block, encrypted with a
    // Google Play key. Only Play can read it, and F-Droid's scanner refuses a signed APK
    // that carries it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // Security floor (issue #39): media3 pulls a vulnerable Guava. Remove it once
    // media3 brings a fixed one itself.
    constraints {
        implementation(libs.guava.android)
    }

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.exifinterface)
    implementation(libs.osmdroid)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.androidx.print)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.robolectric)

    androidTestImplementation(libs.kotlin.test.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}

// Security floors for the lint tool's own classpath (issue #39), remove once AGP brings fixed versions.
// Matched by name: if AGP renames the configuration this stops applying, and only the dependency graph shows it.
configurations.matching { it.name == "androidLintTool" }.configureEach {
    listOf(
        libs.guava.jre,
        libs.bouncycastle.bcprov,
        libs.bouncycastle.bcpkix,
        libs.commons.lang3,
        libs.httpclient,
    ).forEach { dependencyConstraints.add(project.dependencies.constraints.create(it.get())) }
}

androidComponents {
    onVariants(selector().withBuildType("dev")) { variant ->
        val next = nextVersion(android.defaultConfig.versionName!!)
        val n = devBuildNumber ?: return@onVariants
        variant.outputs.forEach {
            it.versionName.set("$next-dev.$n")
            it.versionCode.set(versionCodeOf(next, n))
        }
    }
}
