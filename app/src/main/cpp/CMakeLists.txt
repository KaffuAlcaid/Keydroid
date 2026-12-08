# SPDX-License-Identifier: MIT
cmake_minimum_required(VERSION 3.22)
project(keydroid_jni LANGUAGES C)

add_library(game_launcher SHARED IMPORTED)
set_target_properties(game_launcher PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libgame_launcher.so"
    IMPORTED_NO_SONAME TRUE)

add_library(keydroid_jni SHARED keydroid_jni.c)
set_target_properties(keydroid_jni PROPERTIES C_STANDARD 11 C_STANDARD_REQUIRED YES C_EXTENSIONS NO)
target_link_libraries(keydroid_jni PRIVATE game_launcher android jnigraphics log)
target_link_options(keydroid_jni PRIVATE "-Wl,-z,max-page-size=16384")
