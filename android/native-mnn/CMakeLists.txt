cmake_minimum_required(VERSION 3.22.1)
project(mnn_vlm_jni LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT DEFINED MNN_SOURCE_DIR)
    message(FATAL_ERROR "MNN_SOURCE_DIR must be provided")
endif()
if(NOT DEFINED MNN_LIB_PATH)
    message(FATAL_ERROR "MNN_LIB_PATH must be provided")
endif()

add_library(mnn_vlm_jni SHARED
    mnn_vlm_jni.cpp
)

target_include_directories(mnn_vlm_jni PRIVATE
    "${MNN_SOURCE_DIR}/include"
    "${MNN_SOURCE_DIR}/transformers/llm/engine/include"
)

target_compile_options(mnn_vlm_jni PRIVATE
    -O3
    -fvisibility=hidden
)

target_link_options(mnn_vlm_jni PRIVATE
    "-Wl,-z,max-page-size=16384"
)

add_library(MNN SHARED IMPORTED)
set_target_properties(MNN PROPERTIES
    IMPORTED_LOCATION "${MNN_LIB_PATH}"
)

target_link_libraries(mnn_vlm_jni PRIVATE
    MNN
    android
    log
)
