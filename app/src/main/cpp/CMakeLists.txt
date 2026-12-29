cmake_minimum_required(VERSION 3.22.1)

project(captionai_whisper LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)

set(WHISPER_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/whisper.cpp")

if(NOT EXISTS "${WHISPER_DIR}/src/whisper.cpp")
    message(FATAL_ERROR "whisper.cpp not found at ${WHISPER_DIR}. Run: git clone --depth 1 --branch v1.9.6 https://github.com/ggml-org/whisper.cpp.git third_party/whisper.cpp")
endif()

# Read whisper.cpp version string for WHISPER_VERSION definition
file(READ "${WHISPER_DIR}/CMakeLists.txt" WHISPER_CMAKE_CONTENT)
string(REGEX MATCH "project\\(\"whisper\\.cpp\" VERSION ([0-9]+\\.[0-9]+\\.[0-9]+)\\)" _match "${WHISPER_CMAKE_CONTENT}")
if(CMAKE_MATCH_1)
    set(WHISPER_VERSION "${CMAKE_MATCH_1}")
else()
    set(WHISPER_VERSION "1.9.6")
endif()
message(STATUS "CaptionAI building whisper.cpp version ${WHISPER_VERSION} for ABI ${ANDROID_ABI}")

# Configure ggml options for Android CPU inference without OpenMP runtime dependency
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)

add_subdirectory("${WHISPER_DIR}/ggml" "${CMAKE_BINARY_DIR}/ggml")

set(WHISPER_SOURCES
    "${WHISPER_DIR}/src/whisper.cpp"
    "${WHISPER_DIR}/src/aneforge/whisper-aneforge.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/whisper_jni.cpp"
)

add_library(captionai_whisper SHARED ${WHISPER_SOURCES})

target_include_directories(captionai_whisper PRIVATE
    "${WHISPER_DIR}"
    "${WHISPER_DIR}/src"
    "${WHISPER_DIR}/include"
    "${WHISPER_DIR}/ggml/include"
    "${WHISPER_DIR}/ggml/src"
    "${WHISPER_DIR}/ggml/src/ggml-cpu"
)

target_compile_definitions(captionai_whisper PRIVATE
    GGML_USE_CPU
    WHISPER_VERSION="${WHISPER_VERSION}"
)

target_compile_options(captionai_whisper PRIVATE
    -O3
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
)

# Android 15/16 16KB ELF page-size alignment compliance
target_link_options(captionai_whisper PRIVATE
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_options(captionai_whisper PRIVATE -march=armv8-a)
elseif(ANDROID_ABI STREQUAL "x86_64")
    target_compile_options(captionai_whisper PRIVATE -msse4.2)
endif()

find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

target_link_libraries(captionai_whisper PRIVATE
    ggml
    ${LOG_LIB}
    ${ANDROID_LIB}
)
