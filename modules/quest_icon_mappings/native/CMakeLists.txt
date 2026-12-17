set(script "${CMAKE_CURRENT_LIST_DIR}/quest_icon_mappings.lua")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${script}")
file(READ "${script}" QUEST_ICON_MAPPINGS_LUA)
configure_file(embedded.h.in "${CMAKE_CURRENT_BINARY_DIR}/quest_icon_mappings_embedded.h" @ONLY)
target_sources(loader_core PRIVATE
  "${CMAKE_CURRENT_LIST_DIR}/module.cpp"
  "${CMAKE_CURRENT_LIST_DIR}/mappings.cpp")
target_include_directories(loader_core PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
