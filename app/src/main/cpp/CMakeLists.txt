# YfeeCode: native bridge to llama.cpp (libyfeellm.so). Developer: @yfeeeee
#
# llama.cpp is NOT stored in the repository: CI clones it into app/src/main/cpp/llama.cpp at the commit from
# LLAMA_COMMIT (or pass -DLLAMA_CPP_DIR=/path/to/llama.cpp). Without that folder the build is skipped:
# a placeholder target is made, the library is not produced and LlamaBridge.available becomes false.
cmake_minimum_required(VERSION 3.22.1)
project(yfeellm LANGUAGES C CXX)

set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp" CACHE PATH "Path to the llama.cpp checkout")

if(NOT EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(WARNING "yfeellm: llama.cpp not found in ${LLAMA_CPP_DIR}; the native AI library is skipped")
    add_custom_target(yfeellm_skipped COMMENT "llama.cpp is missing, libyfeellm.so is not built")
    return()
endif()

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

# ---------------------------------------------------------------------------------------------------------
# CPU variants. The main risk on phones is SIGILL: a binary built with dotprod/i8mm/SVE crashes on a CPU
# without them. Two safe modes:
#  1) YFEE_DL_BACKENDS=ON (default on Android arm64 and for -DYFEE_DL_BACKENDS=ON elsewhere): ggml builds
#     several CPU backends (armv8.0 ... armv9.2) as separate libggml-cpu-*.so. At load time ggml calls each
#     backend's score() function (it checks the real CPU through getauxval/HWCAP) and uses the best one that
#     the CPU supports, so old phones get the plain armv8.0 code and new ones get dotprod/i8mm.
#  2) YFEE_DL_BACKENDS=OFF: one static backend built for plain armv8-a (no dotprod/fp16/SVE). It never gives
#     SIGILL, but is slower. Switch to it with -PyfeeLlamaStaticArm=true in Gradle if variants fail to package.
# GGML_NATIVE is always OFF for Android (it would target the build machine).
# OpenMP is OFF: libomp.so would have to be packaged by hand; ggml's own pthread pool works fine on Android.
# KleidiAI is OFF: it is downloaded at configure time and is not needed for a 0.5B..1.5B model.
# ---------------------------------------------------------------------------------------------------------
if(ANDROID)
    set(_yfee_dl_default ON)
else()
    set(_yfee_dl_default OFF)
endif()
option(YFEE_DL_BACKENDS "Build ggml CPU backends as runtime-selected variants" ${_yfee_dl_default})

# One folder for libyfeellm.so and all libllama/libggml*/libggml-cpu-*.so: the core finds the variants next to
# itself (dladdr) and Android Gradle packs this folder (CMAKE_LIBRARY_OUTPUT_DIRECTORY) into the APK.
# llama.cpp forces its own ${CMAKE_BINARY_DIR}/bin, so its targets are redirected here after add_subdirectory.
if(NOT CMAKE_LIBRARY_OUTPUT_DIRECTORY)
    set(CMAKE_LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/libs")
endif()
set(YFEE_LIB_DIR "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")

set(LLAMA_BUILD_COMMON   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI       OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL        OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL           OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS   OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP          OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE       OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE          OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI    OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS     OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES  OFF CACHE BOOL "" FORCE)

if(YFEE_DL_BACKENDS)
    set(BUILD_SHARED_LIBS      ON  CACHE BOOL "" FORCE)
    set(GGML_BACKEND_DL        ON  CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS  ON  CACHE BOOL "" FORCE)
    set(GGML_NATIVE            OFF CACHE BOOL "" FORCE)
else()
    set(BUILD_SHARED_LIBS      OFF CACHE BOOL "" FORCE)
    set(GGML_BACKEND_DL        OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS  OFF CACHE BOOL "" FORCE)
    if(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
        set(GGML_NATIVE        OFF CACHE BOOL "" FORCE)
        set(GGML_CPU_ARM_ARCH  "armv8-a" CACHE STRING "" FORCE)
    elseif(ANDROID)
        set(GGML_NATIVE        OFF CACHE BOOL "" FORCE)
    endif()
endif()

# 16 KB page alignment (Android 15+ devices with 16 KB pages)
if(ANDROID)
    set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384")
    set(CMAKE_MODULE_LINKER_FLAGS "${CMAKE_MODULE_LINKER_FLAGS} -Wl,-z,max-page-size=16384")
endif()

add_subdirectory("${LLAMA_CPP_DIR}" llama.cpp-build)

# Redirect every shared library / backend module of llama.cpp into YFEE_LIB_DIR and drop the versioned
# file names (libllama.so.1 ...): Android cannot load a library that is stored under a versioned name.
function(yfee_collect_targets dir out)
    get_property(_t DIRECTORY "${dir}" PROPERTY BUILDSYSTEM_TARGETS)
    get_property(_s DIRECTORY "${dir}" PROPERTY SUBDIRECTORIES)
    foreach(_d IN LISTS _s)
        yfee_collect_targets("${_d}" _sub)
        list(APPEND _t ${_sub})
    endforeach()
    set(${out} ${_t} PARENT_SCOPE)
endfunction()
yfee_collect_targets("${LLAMA_CPP_DIR}" _yfee_llama_targets)
foreach(_t IN LISTS _yfee_llama_targets)
    get_target_property(_type ${_t} TYPE)
    if(_type STREQUAL "SHARED_LIBRARY" OR _type STREQUAL "MODULE_LIBRARY")
        set_target_properties(${_t} PROPERTIES
            LIBRARY_OUTPUT_DIRECTORY "${YFEE_LIB_DIR}"
            RUNTIME_OUTPUT_DIRECTORY "${YFEE_LIB_DIR}")
        set_property(TARGET ${_t} PROPERTY VERSION)
        set_property(TARGET ${_t} PROPERTY SOVERSION)
    endif()
endforeach()

add_library(yfeellm SHARED llm_core.cpp llm_jni.cpp)
target_include_directories(yfeellm PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${LLAMA_CPP_DIR}/include"
    "${LLAMA_CPP_DIR}/ggml/include")
target_link_libraries(yfeellm PRIVATE llama)
if(YFEE_DL_BACKENDS)
    target_compile_definitions(yfeellm PRIVATE YFEE_LLM_BACKEND_DL=1)
endif()
if(ANDROID)
    target_link_libraries(yfeellm PRIVATE log)
else()
    target_link_libraries(yfeellm PRIVATE dl)
endif()
find_package(Threads REQUIRED)
target_link_libraries(yfeellm PRIVATE Threads::Threads)

# JNI headers: on Android they come with the NDK, for the local x86_64 test pass -DJNI_INCLUDE_DIRS=...
if(NOT ANDROID)
    if(NOT JNI_INCLUDE_DIRS)
        find_package(JNI REQUIRED)
    endif()
    target_include_directories(yfeellm PRIVATE ${JNI_INCLUDE_DIRS})
endif()
