cmake_minimum_required(VERSION 3.22.1)
project("sinuca_core")

add_library(
    sinuca_core
    SHARED
    sinuca_core.cpp
)

target_compile_options(
    sinuca_core
    PRIVATE
    -O3
    -fvisibility=hidden
    -Wall
)

target_link_options(
    sinuca_core
    PRIVATE
    -Wl,--gc-sections
    -Wl,-s
)

find_library(log-lib log)

target_link_libraries(
    sinuca_core
    ${log-lib}
)
