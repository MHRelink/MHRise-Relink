#pragma once
struct lua_State;
namespace other_hunters_companions {
bool install(lua_State*);
constexpr int mode_for(bool hidden, bool no_effects) { return hidden ? 2 : no_effects ? 1 : 0; }
} // namespace other_hunters_companions
