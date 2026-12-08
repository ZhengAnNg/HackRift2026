cmake_minimum_required(VERSION 3.22.1)
project(truthlens_capture LANGUAGES CXX)

add_library(truthlens_capture SHARED frame.cpp jni_frame.cpp)
target_compile_features(truthlens_capture PRIVATE cxx_std_17)
target_compile_options(truthlens_capture PRIVATE -Wall -Wextra)
