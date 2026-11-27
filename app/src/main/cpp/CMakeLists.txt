cmake_minimum_required(VERSION 3.18.1)
project(astral_aaudio LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(astral_aaudio SHARED
    astral_aaudio.cpp
)

target_compile_options(astral_aaudio PRIVATE -O2 -fvisibility=hidden)
target_link_options(astral_aaudio PRIVATE "-Wl,-z,max-page-size=16384")

find_library(aaudio-lib aaudio REQUIRED)
find_library(log-lib log REQUIRED)

target_link_libraries(astral_aaudio
    ${aaudio-lib}
    ${log-lib}
)
