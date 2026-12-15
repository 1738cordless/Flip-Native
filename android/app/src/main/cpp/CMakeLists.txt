cmake_minimum_required(VERSION 3.22.1)
project(flipnative LANGUAGES C CXX ASM)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)

# Configure melonDS static core
set(BUILD_QT_SDL OFF CACHE BOOL "" FORCE)
set(ENABLE_OGLRENDERER OFF CACHE BOOL "" FORCE)
set(ENABLE_GDBSTUB OFF CACHE BOOL "" FORCE)
set(ENABLE_LTO OFF CACHE BOOL "" FORCE)
set(ENABLE_LTO_RELEASE OFF CACHE BOOL "" FORCE)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(ENABLE_JIT ON CACHE BOOL "" FORCE)
    set(ARCHITECTURE "ARM64" CACHE STRING "" FORCE)
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(ENABLE_JIT ON CACHE BOOL "" FORCE)
    set(ARCHITECTURE "x86_64" CACHE STRING "" FORCE)
else()
    set(ENABLE_JIT OFF CACHE BOOL "" FORCE)
endif()

# Include melonDS core CMake directly
list(APPEND CMAKE_MODULE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/third_party/melonDS/cmake")
add_subdirectory(third_party/melonDS/src melonds_core EXCLUDE_FROM_ALL)

if(ENABLE_JIT)
    target_compile_definitions(core PUBLIC JIT_ENABLED)
endif()

add_library(flipnative SHARED
    FlipLogger.cpp
    PlatformAndroid.cpp
    NdsRomAnalyzer.cpp
    FlipCoreEngine.cpp
    FlipNativeJNI.cpp
)

target_include_directories(flipnative PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/melonDS/src
)

target_link_libraries(flipnative PRIVATE
    core
    android
    log
    GLESv3
    EGL
)
