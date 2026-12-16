cmake_minimum_required(VERSION 3.22)
project(mali_numeric LANGUAGES CXX)
add_library(mali_numeric INTERFACE)
target_include_directories(mali_numeric INTERFACE "${CMAKE_CURRENT_LIST_DIR}/..")
