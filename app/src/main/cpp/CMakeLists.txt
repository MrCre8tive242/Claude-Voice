cmake_minimum_required(VERSION 3.22.1)
project(cvwhisper LANGUAGES C CXX)

# Always optimise the native code, even in debug APKs: Whisper is unusably
# slow at -O0.
set(CMAKE_BUILD_TYPE Release)
add_compile_options(-O3 -fPIC)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Android 15+ devices may use 16 KB pages.
add_link_options(-Wl,-z,max-page-size=16384)

include(FetchContent)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)
set(WHISPER_SDL2 OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# OnePlus 15R class phones: ARMv8.2-A with dot product and half-float math.
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)

FetchContent_Declare(whisper
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG v1.9.6
    GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(whisper)

add_library(cvwhisper SHARED whisper_jni.cpp)
target_link_libraries(cvwhisper PRIVATE whisper log)
