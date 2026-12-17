cmake_minimum_required(VERSION 3.22.1)
project(flipnative LANGUAGES C CXX ASM)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)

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

list(APPEND CMAKE_MODULE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/third_party/melonDS/cmake")
add_subdirectory(third_party/melonDS/src melonds_core EXCLUDE_FROM_ALL)

# melonDS core includes StaticAotRuntime.h (JIT execute loop integration).
target_include_directories(core PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/StaticAot
)

if(ENABLE_JIT)
    target_compile_definitions(core PUBLIC JIT_ENABLED)
endif()

# Release-grade ARM64 SIMD optimization for maximum FPS & battery efficiency.
# NDEBUG removes hot-path assertions, and ThinLTO lets the optimizer inline across the
# core's translation units (CPU, GPU, SPU, JIT) into the Flip Native engine layer.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_options(core PRIVATE -O3 -fomit-frame-pointer -march=armv8-a+simd -DNDEBUG -flto=thin)
    target_link_options(core INTERFACE -flto=thin)
else()
    target_compile_options(core PRIVATE -O3 -fomit-frame-pointer -DNDEBUG -flto=thin)
    target_link_options(core INTERFACE -flto=thin)
endif()

set(FLIP_STATICAOT_SOURCES
    StaticAot/ArmDecode.cpp
    StaticAot/AArch64Emitter.cpp
    StaticAot/StaticAotCache.cpp
    StaticAot/StaticAotRuntime.cpp
)
# StaticAotCodegen.cpp is owned by the codegen half of the hybrid core. Globbing
# with CONFIGURE_DEPENDS picks it up automatically once it exists, while keeping
# CMake configure working before then.
file(GLOB FLIP_STATICAOT_CODEGEN CONFIGURE_DEPENDS
    "${CMAKE_CURRENT_SOURCE_DIR}/StaticAot/StaticAotCodegen.cpp")
list(APPEND FLIP_STATICAOT_SOURCES ${FLIP_STATICAOT_CODEGEN})

add_library(flipnative SHARED
    FlipLogger.cpp
    PlatformAndroid.cpp
    NdsRomAnalyzer.cpp
    FlipCoreEngine.cpp
    FlipNativeJNI.cpp
    ${FLIP_STATICAOT_SOURCES}
)

target_compile_options(flipnative PRIVATE -O3 -fomit-frame-pointer -DNDEBUG -flto=thin)
target_link_options(flipnative PRIVATE -flto=thin)

target_include_directories(flipnative PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/StaticAot
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/melonDS/src
)

target_link_libraries(flipnative PRIVATE
    core
    android
    log
    GLESv3
    EGL
)
