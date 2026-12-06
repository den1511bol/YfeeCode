// YfeeCode — developer: @yfeeeee
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

// Native AI bridge (llama.cpp). CI clones llama.cpp into app/src/main/cpp/llama.cpp (commit: app/src/main/cpp/LLAMA_COMMIT).
// Without that folder the native build is skipped and LlamaBridge.available is false. Developer: @yfeeeee
val llamaCppReady = file("src/main/cpp/llama.cpp/CMakeLists.txt").exists()
// -PyfeeLlamaStaticArm=true: one plain armv8-a CPU backend instead of runtime-selected variants (fallback, slower)
val llamaStaticArm = (project.findProperty("yfeeLlamaStaticArm") as String?) == "true"

// Native pygame (docs/pygame/RESEARCH.md): module :pygame (SDL2 activity in process :pygame), the pygame-ce wheel from app/wheels
// (built by CI before Gradle) and BuildConfig.PYGAME. settings.gradle.kts includes :pygame by default when the native files and the
// wheel exist; without them the build goes on without graphics (BuildConfig.PYGAME = false). Developer: @yfeeeee
val pygameOn = findProject(":pygame") != null
// -PyfeePygameProto=true (used only by .github/workflows/pygame-proto.yml): trial APK next to the working app
val pygameProto = (project.findProperty("yfeePygameProto") as String?) == "true"
val pygameWheel = file("wheels").listFiles { f -> f.name.startsWith("pygame_ce") && f.name.endsWith(".whl") }?.minByOrNull { it.name }
if (pygameOn && pygameWheel == null) {
    throw GradleException("module :pygame needs the pygame-ce wheel in app/wheels (see .github/workflows/build.yml)")
}

android {
    namespace = "dev.yfeeeee.yfeecode"
    compileSdk = 34
    // NDK r27c (clang 18, 16 KB aligned libc++_shared.so and the new CPU variants); AGP 8.5.2 accepts any installed
    // NDK >= r19 through ndkVersion (r26 is only its default). Keep in sync with .github/workflows/build.yml.
    // Used only when native code is built. Developer: @yfeeeee
    if (llamaCppReady) ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "dev.yfeeeee.yfeecode"
        minSdk = 26
        targetSdk = 34
        // CI sets these so every build is newer than the previous one (needed for in-app updates)
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        buildConfigField("String", "GIT_SHA", "\"" + (System.getenv("GITHUB_SHA") ?: "dev") + "\"")
        buildConfigField("boolean", "PYGAME", pygameOn.toString())
        // Trial APK (-PyfeePygameProto=true) installs next to the working app: other applicationId (FileProvider authorities use
        // ${applicationId}, the code uses ctx.packageName) and another launcher label. The normal build has neither.
        if (pygameProto) applicationIdSuffix = ".pgproto"
        manifestPlaceholders["appLabel"] = if (pygameProto) "YfeeCode pg" else "𝒴𝒻𝑒𝑒𝒞𝑜𝒹𝑒"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
        if (llamaCppReady) {
            externalNativeBuild {
                cmake {
                    arguments(
                        "-DANDROID_STL=c++_shared",
                        "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                        "-DCMAKE_BUILD_TYPE=Release",
                        "-DCMAKE_C_FLAGS_RELEASE=-O3 -DNDEBUG",
                        "-DCMAKE_CXX_FLAGS_RELEASE=-O3 -DNDEBUG",
                        "-DYFEE_DL_BACKENDS=" + (if (llamaStaticArm) "OFF" else "ON"),
                        "-DGGML_OPENMP=OFF",
                        "-DGGML_LLAMAFILE=OFF",
                        "-DLLAMA_BUILD_COMMON=OFF",
                        "-DLLAMA_BUILD_TESTS=OFF",
                        "-DLLAMA_BUILD_TOOLS=OFF",
                        "-DLLAMA_BUILD_EXAMPLES=OFF",
                        "-DLLAMA_BUILD_SERVER=OFF",
                        "-DLLAMA_CURL=OFF",
                    )
                }
            }
        }
    }

    if (llamaCppReady) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    }

    // One fixed key for every CI build, so a new APK can be installed over the old one.
    // The key is NOT in the repository: CI decodes it from the secrets YFEECODE_KEYSTORE_B64 / YFEECODE_KEYSTORE_PASSWORD
    // and passes its path and password in the environment. Local builds (no variables) use Android's own debug key.
    signingConfigs {
        getByName("debug") {
            val ksPath = System.getenv("YFEECODE_KEYSTORE")
            if (!ksPath.isNullOrEmpty()) {
                val ksPass = System.getenv("YFEECODE_KEYSTORE_PASSWORD") ?: ""
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = "yfeecode"
                keyPassword = ksPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    packaging {
        // Extract native libs so proot can be executed. The AI also depends on it: libggml-cpu-*.so are dlopen-ed at run
        // time from the native library folder (see LlamaBridge.setBackendDir / applicationInfo.nativeLibraryDir).
        jniLibs.useLegacyPackaging = true
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

chaquopy {
    defaultConfig {
        version = "3.13"
        pip {
            // aiogram 2 pins aiohttp<3.9, which has no wheel for Python 3.13 in the Chaquopy repository,
            // so dependencies are listed by hand (--no-deps). Developer: @yfeeeee
            options("--no-deps")
            install("requests")
            install("urllib3")
            install("charset-normalizer")
            install("idna")
            install("certifi")
            install("pyTelegramBotAPI==4.21.0")
            install("aiogram==2.25.2")
            install("Babel<2.12")
            install("pytz")
            install("magic-filter")
            install("aiohttp==3.10.10")
            install("aiohappyeyeballs")
            install("aiosignal")
            install("attrs")
            install("frozenlist")
            install("multidict")
            install("yarl")
            install("propcache")
            install("pyrogram==2.0.106")
            install("pysocks")
            if (pygameOn) install("wheels/" + pygameWheel!!.name) // pygame-ce built for Android (CI), not stored in git
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("com.github.termux.termux-app:terminal-view:v0.118.1")
    if (pygameOn) implementation(project(":pygame"))
}
