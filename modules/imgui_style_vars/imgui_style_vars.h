#pragma once
#include <imgui_internal.h>
#include <lua.hpp>

namespace mod_lua {
inline void push_style_var(lua_State *L, ImGuiStyleVar var, ImVec2 (*vec2)(lua_State *, int)) {
  ImVec2 value;
  if (lua_istable(L, 2) || lua_isuserdata(L, 2))
    value = vec2(L, 2);
  else
    value.x = value.y = float(luaL_checknumber(L, 2));

  if (ImGui::GetStyleVarInfo(var)->Count == 2) ImGui::PushStyleVar(var, value);
  else ImGui::PushStyleVar(var, value.x);
}
} // namespace mod_lua
