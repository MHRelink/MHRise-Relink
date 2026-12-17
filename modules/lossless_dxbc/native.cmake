add_subdirectory("${CMAKE_CURRENT_LIST_DIR}/dxbc" dxbc EXCLUDE_FROM_ALL)
target_compile_options(dxbc PRIVATE -w -O2)
target_link_libraries(nnsdk PRIVATE dxbc)
target_compile_definitions(nnsdk PRIVATE MHRISE_DXBC=1)
