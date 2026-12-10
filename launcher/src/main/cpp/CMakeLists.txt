cmake_minimum_required(VERSION 3.22.1)
project(vertex_native LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_library(log-lib log)
find_library(android-lib android)
find_library(egl-lib EGL)
find_library(gles2-lib GLESv2)

# 1. Pojav/LWJGL-compatible GLFW bridge library with explicit default symbol visibility
add_library(vertex_glfw SHARED
    vertex_glfw_bridge.cpp
)

target_compile_options(vertex_glfw PRIVATE
    -fvisibility=default
    -Wall
    -Wextra
    -Wno-unused-parameter
)

target_link_libraries(vertex_glfw
    ${android-lib}
    ${egl-lib}
    ${gles2-lib}
    ${log-lib}
    dl
)

# 2. JVM JLI launcher & JNI bridge
add_library(vertex_jni SHARED
    vertex_jvm_loader.cpp
    vertex_jni_bridge.cpp
)

target_compile_options(vertex_jni PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
)

target_link_libraries(vertex_jni
    vertex_glfw
    ${android-lib}
    ${log-lib}
    dl
)
