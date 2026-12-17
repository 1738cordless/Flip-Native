import java.util.Properties
import java.io.FileInputStream
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.flipnative.app"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.flipnative.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 51
        versionName = "0.1.50"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-O3", "-fexceptions", "-frtti")
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }

    // Signing material lives outside the repository (and in GitHub Actions secrets for CI).
    // Local builds read $HOME/.flipnative-signing/signing.properties or FLIP_SIGNING_PROPERTIES.
    // If no private signing configuration exists, fall back to the standard Android debug key
    // so builds still succeed without ever embedding credentials or a keystore in git.
    val signingPropsFile = file(
        System.getenv("FLIP_SIGNING_PROPERTIES")
            ?: File(System.getProperty("user.home"), ".flipnative-signing/signing.properties").absolutePath
    )
    val signingProps = Properties()
    val hasPrivateSigning = signingPropsFile.exists()
    if (hasPrivateSigning) {
        FileInputStream(signingPropsFile).use { signingProps.load(it) }
    }
    signingConfigs {
        if (hasPrivateSigning) {
            create("flipNative") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasPrivateSigning) signingConfigs.getByName("flipNative") else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            signingConfig = if (hasPrivateSigning) signingConfigs.getByName("flipNative") else signingConfigs.getByName("debug")
        }
    }

    applicationVariants.all {
        val vName = versionName
        outputs.all {
            val out = this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl
            out?.outputFileName = "flip-native.${vName}.apk"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.documentfile:documentfile:1.0.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
}
