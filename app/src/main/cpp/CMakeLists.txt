cmake_minimum_required(VERSION 3.18.1)
project(omnitrack_search LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(omnitrack_search SHARED native_search.cpp)

target_compile_options(omnitrack_search PRIVATE
    -O3
    -fvisibility=hidden
    -fno-exceptions
    -fno-rtti
)

target_link_options(omnitrack_search PRIVATE
    -Wl,-z,max-page-size=16384
)
