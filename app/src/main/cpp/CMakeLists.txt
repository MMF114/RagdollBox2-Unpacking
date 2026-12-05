cmake_minimum_required(VERSION 3.22.1)
project(rdb2zstd C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)

set(ZSTD_LIB ${CMAKE_CURRENT_SOURCE_DIR}/zstd-src/lib)

# 只要解压路径：common + decompress，compress/dictBuilder 不参与编译
file(GLOB ZSTD_COMMON_SRC ${ZSTD_LIB}/common/*.c)
file(GLOB ZSTD_DEC_SRC ${ZSTD_LIB}/decompress/*.c)

add_library(rdb2zstd SHARED
    zstd_jni.cpp
    ${ZSTD_COMMON_SRC}
    ${ZSTD_DEC_SRC}
)

target_include_directories(rdb2zstd PRIVATE
    ${ZSTD_LIB}
    ${ZSTD_LIB}/common
    ${ZSTD_LIB}/decompress
)

# 不编译 x86 的汇编优化路径，全平台走可移植实现
target_compile_definitions(rdb2zstd PRIVATE
    ZSTD_DISABLE_ASM
    ZSTD_LEGACY_SUPPORT=0
    ZSTD_MULTITHREAD=0
)

target_compile_options(rdb2zstd PRIVATE -O2 -fvisibility=hidden)
