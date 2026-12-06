// YfeeCode — developer: @yfeeeee
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") // Termux terminal-view
    }
}
rootProject.name = "YfeeCode"
include(":app")
// Native pygame (graphics + Live Preview, docs/pygame) is part of the normal build. Developer: @yfeeeee
// :pygame needs the SDL2 Java classes, libSDL2.so/libSDL2_ttf.so/libSDL2_image.so/libSDL2_mixer.so/libyfeepg.so (tools/pygame/build_native.sh) and the pygame-ce wheel in app/wheels
// (both are made by CI before Gradle and are not stored in git). Without them (local or old builds) the module is skipped with a
// warning. -PyfeePygame=false switches it off, -PyfeePygame=true makes missing files an error.
val pygameFlag = providers.gradleProperty("yfeePygame").orNull
val pygameFilesReady =
    file("pygame/sdl-java/org/libsdl/app/SDLActivity.java").exists() &&
        file("pygame/src/main/jniLibs/arm64-v8a/libSDL2.so").exists() &&
        file("pygame/src/main/jniLibs/arm64-v8a/libSDL2_ttf.so").exists() &&
        file("pygame/src/main/jniLibs/arm64-v8a/libSDL2_image.so").exists() &&
        file("pygame/src/main/jniLibs/arm64-v8a/libSDL2_mixer.so").exists() &&
        file("pygame/src/main/jniLibs/arm64-v8a/libyfeepg.so").exists() &&
        (file("app/wheels").listFiles { f -> f.name.startsWith("pygame_ce") && f.name.endsWith(".whl") }?.isNotEmpty() ?: false)
if (pygameFlag == "true" && !pygameFilesReady) {
    throw GradleException("-PyfeePygame=true needs SDL2 (pygame/sdl-java, pygame/src/main/jniLibs) and the pygame-ce wheel (app/wheels): run tools/pygame/build_native.sh and the wheel build from .github/workflows/build.yml")
}
if (pygameFlag != "false") {
    if (pygameFilesReady) include(":pygame")
    else logger.warn("WARNING: pygame is disabled in this build: native SDL2 files or the pygame-ce wheel are missing (graphics and Live Preview are unavailable)")
}
