// YfeeCode pygame module — developer: @yfeeeee
// Included by settings.gradle.kts when the native files exist (default) unless -PyfeePygame=false. Holds the SDL2 Java classes, PygameActivity (process :pygame),
// the demo menu, Python demos (assets) and native libs built by tools/pygame/build_native.sh (CI):
//   pygame/sdl-java/org/libsdl/app/*.java        (copied from the SDL2 release tarball)
//   pygame/src/main/jniLibs/arm64-v8a/libSDL2.so, libSDL2_ttf.so, libSDL2_image.so, libSDL2_mixer.so, libyfeepg.so
plugins {
    id("com.android.library")
}

val sdlJava = file("sdl-java/org/libsdl/app/SDLActivity.java")
val sdlLibs = file("src/main/jniLibs/arm64-v8a/libSDL2.so")
val pgLib = file("src/main/jniLibs/arm64-v8a/libyfeepg.so")
val mediaLibs = listOf("libSDL2_ttf.so", "libSDL2_image.so", "libSDL2_mixer.so").map { file("src/main/jniLibs/arm64-v8a/$it") }
if (!sdlJava.exists() || !sdlLibs.exists() || !pgLib.exists() || mediaLibs.any { !it.exists() }) {
    throw GradleException(":pygame needs SDL2 Java sources and libSDL2.so, libSDL2_ttf/image/mixer.so and libyfeepg.so: run tools/pygame/build_native.sh (CI does it in build.yml)")
}

android {
    namespace = "dev.yfeeeee.yfeecode.pygame"
    compileSdk = 34
    defaultConfig {
        minSdk = 26
    }
    sourceSets {
        getByName("main") {
            // SDL2 Java classes (package org.libsdl.app, zlib license) are not stored in git: CI copies them here
            java.srcDir("sdl-java")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
