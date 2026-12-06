// YfeeCode pygame prototype module — developer: @yfeeeee
// Included only with -PyfeePygame=true (see settings.gradle.kts). Holds the SDL2 Java classes, PygameActivity (process :pygame),
// the demo menu, Python demos (assets) and native libs built by .github/workflows/pygame-proto.yml:
//   pygame/sdl-java/org/libsdl/app/*.java        (copied from the SDL2 release tarball)
//   pygame/src/main/jniLibs/arm64-v8a/libSDL2.so, libyfeepg.so
plugins {
    id("com.android.library")
}

val sdlJava = file("sdl-java/org/libsdl/app/SDLActivity.java")
val sdlLibs = file("src/main/jniLibs/arm64-v8a/libSDL2.so")
val pgLib = file("src/main/jniLibs/arm64-v8a/libyfeepg.so")
if (!sdlJava.exists() || !sdlLibs.exists() || !pgLib.exists()) {
    throw GradleException(":pygame needs SDL2 Java sources and libSDL2.so/libyfeepg.so: run the workflow .github/workflows/pygame-proto.yml (or tools/pygame/build_native.sh)")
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
