cmake_minimum_required(VERSION 3.22.1)
project(fbneo_app CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(fbneohost SHARED host.cpp memsearch.cpp rewind.cpp jni.cpp)
target_compile_options(fbneohost PRIVATE -O3 -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(fbneohost android log ${CMAKE_DL_LIBS})

# Fake core, only used by the emulator test in CI (debug builds).
if (BUILD_TESTCORE)
  add_library(testcore SHARED testcore.cpp)
endif()
