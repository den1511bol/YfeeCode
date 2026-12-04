# Local test of the native core (x86_64 or any host). Developer: @yfeeeee
# Build: see build_and_test.sh
cmake_minimum_required(VERSION 3.22.1)
project(yfeellm_native_test LANGUAGES C CXX)
set(CORE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../app/src/main/cpp")
set(LLAMA_CPP_DIR "/home/user/ggml-org/llama.cpp" CACHE PATH "llama.cpp checkout")
# Reuse the production CMake (builds libyfeellm.so with the same flags), then link the test against its sources.
add_subdirectory("${CORE_DIR}" core)
add_executable(native_test test_main.cpp)
target_include_directories(native_test PRIVATE "${CORE_DIR}")
target_link_libraries(native_test PRIVATE yfeellm)
