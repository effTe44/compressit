plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "fr.floriant4.compressit"
    compileSdk {
        // 37.1 : requis par Compose 1.13 (BOM 2026.11.01, Material 3 Expressive 1.5).
        version = release(37) {
            minorApiLevel = 1
        }
    }
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "fr.floriant4.compressit"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // Seule architecture visée (téléphones récents) ; FFmpeg n'est compilé que pour elle.
            abiFilters += "arm64-v8a"
        }
    }

    // Signature release optionnelle, fournie par l'environnement (CI ou local) :
    // COMPRESSIT_KEYSTORE (chemin du .jks), COMPRESSIT_KEYSTORE_PASSWORD,
    // COMPRESSIT_KEY_ALIAS, COMPRESSIT_KEY_PASSWORD. Sans elle, l'APK release n'est pas signé.
    val releaseKeystore = System.getenv("COMPRESSIT_KEYSTORE")?.takeIf { it.isNotBlank() }?.let(::file)
    if (releaseKeystore != null) {
        signingConfigs {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("COMPRESSIT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("COMPRESSIT_KEY_ALIAS")
                keyPassword = System.getenv("COMPRESSIT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
    packaging {
        jniLibs {
            // L'exécutable FFmpeg (libffmpeg.so) doit être extrait sur le disque à l'installation
            // pour pouvoir être lancé depuis nativeLibraryDir.
            useLegacyPackaging = true
        }
    }
}

/**
 * Copie l'exécutable FFmpeg compilé par native/build-ffmpeg.sh dans les jniLibs générées,
 * sous le nom libffmpeg.so (seuls les fichiers lib*.so sont extraits à l'installation).
 */
abstract class CopyFfmpegExecutable : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val ffmpegBinary: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val src = ffmpegBinary.get().asFile
        val dest = outputDir.get().dir("arm64-v8a").asFile.apply { mkdirs() }
        src.copyTo(File(dest, "libffmpeg.so"), overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val copyFfmpeg = tasks.register<CopyFfmpegExecutable>(
            "copyFfmpeg${variant.name.replaceFirstChar { it.uppercase() }}",
        ) {
            ffmpegBinary.set(rootProject.layout.projectDirectory.file("native/out/arm64-v8a/bin/ffmpeg"))
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(copyFfmpeg, CopyFfmpegExecutable::outputDir)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
