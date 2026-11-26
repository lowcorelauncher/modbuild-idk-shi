cmake_minimum_required(VERSION 3.22.1)
project(lowcore_runtime C)

add_library(lowcore_runtime SHARED lowcore_jni.c)

find_library(log-lib log)
find_library(android-lib android)
find_library(dl-lib dl)

target_link_libraries(
    lowcore_runtime
    ${log-lib}
    ${android-lib}
    ${dl-lib}
)
