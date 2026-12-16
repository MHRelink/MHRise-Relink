if(NOT CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a" OR
   NOT EXISTS "${CMAKE_CURRENT_LIST_DIR}/spin.cpp" OR
   NOT EXISTS "${CMAKE_CURRENT_LIST_DIR}/spin.h" OR
   NOT EXISTS "${CMAKE_CURRENT_LIST_DIR}/spin_detect.h" OR
   NOT EXISTS "${CMAKE_CURRENT_LIST_DIR}/spin_slow.S")
  return()
endif()
target_sources(loader_core PRIVATE
  "${CMAKE_CURRENT_LIST_DIR}/spin.cpp"
  "${CMAKE_CURRENT_LIST_DIR}/spin_slow.S"
)
target_compile_definitions(loader_core PRIVATE MHRISE_SPIN_WAIT_MODULE=1)
