import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing. The keystore and its passwords are kept OUTSIDE the repository.
// Point XAGENTCV_KEYSTORE_PROPERTIES at a properties file, or put one at
// ~/.xagentcv/keystore.properties, with: storeFile, storePassword, keyAlias, keyPassword.
// Without it, the release build is signed with the debug key so it still installs.
val keystorePropsFile: File = (System.getenv("XAGENTCV_KEYSTORE_PROPERTIES")
    ?: "${System.getProperty("user.home")}/.xagentcv/keystore.properties").let(::File)
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) keystorePropsFile.inputStream().use(::load)
}
val hasReleaseKeystore = keystoreProps.getProperty("storeFile")?.let { File(it).isFile } == true

// The app ships arm64-v8a only (Pixel 8a is 64-bit ARM only).
// Pass -PemulatorAbi to add x86_64 for testing on an x86_64 emulator (debug or release).
// The APK that is delivered is always built WITHOUT this flag.
val emulatorAbi = providers.gradleProperty("emulatorAbi").isPresent

android {
    namespace = "com.deniz.xagentcv"
    // Android 17 = API 37. 37.2 is the current stable SDK platform (minor API level 2);
    // Compose 1.13 needs at least 37.1. targetSdk only takes the major level.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.deniz.xagentcv"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += "arm64-v8a"
            if (emulatorAbi) abiFilters += "x86_64"
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = File(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                logger.warn("xAgent CV: no release keystore found at $keystorePropsFile, signing release with the debug key.")
                signingConfigs.getByName("debug")
            }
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
        jniLibs {
            // PyTorch Mobile and fbjni (used by ExecuTorch) both ship libfbjni.so and
            // libc++_shared.so. Keep one copy of each. The copies that win are the ones added by
            // extractSharedNativeLibs (see "Shared native libraries" below).
            pickFirsts += setOf("**/libc++_shared.so", "**/libfbjni.so")
            // Current recommendation: store native libraries uncompressed and page-aligned
            // in the APK and load them from there (android:extractNativeLibs="false").
            useLegacyPackaging = false
        }
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/LICENSE*", "/META-INF/NOTICE*")
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    sourceSets {
        // The on-device tokenizer test checks the same Hugging Face reference vectors as the JVM test.
        getByName("androidTest") { assets.directories += "src/test/resources" }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
        // The APK ships arm64-v8a only on purpose (Pixel 8a and other 64-bit ARM phones), so no x86_64 for ChromeOS.
        disable += "ChromeOsAbiSupport"
    }
}

// ---- Shared native libraries --------------------------------------------------------------
// Both runtimes need libfbjni.so and libc++_shared.so, and two different builds of each are on
// the classpath: the 2023 NDK r21 copies bundled in pytorch_android_lite, and the NDK r27
// copies in fbjni 0.7.0 (what ExecuTorch is built against). `pickFirsts` keeps one, but which
// one is not something to leave to dependency order, so the chosen pair is extracted here and
// added as this module's own jniLibs, which take priority over libraries from dependencies.
// Select with -PsharedNativeLibs=pytorch|fbjni. The default is "pytorch": with PyTorch's own pair,
// PyTorch Mobile errors arrive as Java exceptions; with the fbjni 0.7.0 pair they crash the process
// (different C++ unwinder). ExecuTorch runs correctly with either pair. Details in TESTING.md.
val sharedNativeLibsChoice = providers.gradleProperty("sharedNativeLibs").getOrElse("pytorch")
val sharedNativeLibsSource: Configuration = configurations.create("sharedNativeLibsSource") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

abstract class ExtractSharedNativeLibs : DefaultTask() {
    @get:InputFiles
    abstract val aar: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val fs: FileSystemOperations

    @TaskAction
    fun extract() {
        fs.sync {
            from(archives.zipTree(aar.singleFile)) {
                include("jni/*/libfbjni.so", "jni/*/libc++_shared.so")
                // jni/<abi>/lib.so -> <abi>/lib.so
                eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
                includeEmptyDirs = false
            }
            into(outputDir)
        }
    }
}

val extractSharedNativeLibs = tasks.register<ExtractSharedNativeLibs>("extractSharedNativeLibs") {
    aar.from(sharedNativeLibsSource)
    inputs.property("choice", sharedNativeLibsChoice)
    outputDir.set(layout.buildDirectory.dir("generated/sharedNativeLibs"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(
            extractSharedNativeLibs,
            ExtractSharedNativeLibs::outputDir,
        )
    }
}

dependencies {
    sharedNativeLibsSource(
        when (sharedNativeLibsChoice) {
            "fbjni" -> "com.facebook.fbjni:fbjni:${libs.versions.fbjni.get()}@aar"
            "pytorch" -> "org.pytorch:pytorch_android_lite:${libs.versions.pytorchAndroid.get()}@aar"
            else -> error("sharedNativeLibs must be 'pytorch' or 'fbjni'")
        },
    )

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)

    // YOLO26n TorchScript (.pt) -> PyTorch Mobile lite interpreter.
    // Its POM pulls fbjni-java-only 0.2.2, which duplicates the classes in fbjni 0.7.0.
    implementation(libs.pytorch.android.lite) {
        exclude(group = "com.facebook.fbjni", module = "fbjni-java-only")
    }
    // SmolVLM2 (.pte) -> ExecuTorch (generic Module API; see SmolVlmEngine for why not LlmModule).
    implementation(libs.executorch.android)
    // One set of fbjni Java classes for both runtimes. Which native libfbjni.so / libc++_shared.so
    // is packaged is decided by extractSharedNativeLibs above.
    implementation(libs.fbjni)

    testImplementation(libs.junit)
    // A real org.json for JVM unit tests (the android.jar one is a stub there).
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
