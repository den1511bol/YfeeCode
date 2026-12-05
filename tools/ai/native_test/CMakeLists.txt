# Local test of the native core (x86_64 or any host). Developer: @yfeeeee
# Build: see build_and_test.sh
cmake_minimum_required(VERSION 3.22.1)
project(yfeellm_native_test LANGUAGES C CXX)
set(CORE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../app/src/main/cpp")
# llama.cpp checkout: -DLLAMA_CPP_DIR=..., env LLAMA_CPP_DIR, or the clone CI makes inside app/src/main/cpp
if(NOT LLAMA_CPP_DIR AND DEFINED ENV{LLAMA_CPP_DIR})
    set(LLAMA_CPP_DIR "$ENV{LLAMA_CPP_DIR}")
endif()
if(NOT LLAMA_CPP_DIR)
    set(LLAMA_CPP_DIR "${CORE_DIR}/llama.cpp")
endif()
if(NOT EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "llama.cpp not found in ${LLAMA_CPP_DIR}. Clone it (commit from app/src/main/cpp/LLAMA_COMMIT) "
                        "and pass -DLLAMA_CPP_DIR=/path or set the LLAMA_CPP_DIR environment variable.")
endif()
set(LLAMA_CPP_DIR "${LLAMA_CPP_DIR}" CACHE PATH "llama.cpp checkout" FORCE)
# Reuse the production CMake (builds libyfeellm.so with the same flags), then link the test against its sources.
add_subdirectory("${CORE_DIR}" core)
add_executable(native_test test_main.cpp)
target_include_directories(native_test PRIVATE "${CORE_DIR}")
target_link_libraries(native_test PRIVATE yfeellm)
