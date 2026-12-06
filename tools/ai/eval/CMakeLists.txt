# Local evaluator of the AI assistant (llm_eval). Developer: @yfeeeee
# Build: see build_eval.sh
cmake_minimum_required(VERSION 3.22.1)
project(yfeellm_eval LANGUAGES C CXX)
set(CORE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../app/src/main/cpp")
set(LLAMA_CPP_DIR "/home/user/ggml-org/llama.cpp" CACHE PATH "llama.cpp checkout")
# Same production CMake as tools/ai/native_test: libyfeellm with identical flags.
add_subdirectory("${CORE_DIR}" core)
add_executable(llm_eval llm_eval.cpp)
target_include_directories(llm_eval PRIVATE "${CORE_DIR}")
target_link_libraries(llm_eval PRIVATE yfeellm)
