#include "loader/lua_values.h"
#include <cassert>
#include <cstdio>
#include <lua.hpp>

int main() {
  auto *L = luaL_newstate();
  assert(L);
  luaL_openlibs(L);
  mod_lua::open_values(L);
  const char *source = R"lua(
    local function raises(fn) assert(not pcall(fn)) end
    local axes = {"x", "y", "z", "w"}
    for dimension, constructor in pairs({[2] = Vector2f, [3] = Vector3f, [4] = Vector4f}) do
      local components = {1, -2, 3, -4}
      local v = constructor.new(table.unpack(components, 1, dimension))
      for _, scalar in ipairs({2, 0.5, 0, -3}) do
        local left, right = scalar * v, v * scalar
        for i = 1, dimension do
          assert(left[axes[i]] == components[i] * scalar)
          assert(right[axes[i]] == left[axes[i]])
          assert(v[axes[i]] == components[i])
        end
        assert(getmetatable(left) == getmetatable(v))
        assert(getmetatable(right) == getmetatable(v))
      end
      local sum, difference = v + v, v - v
      for i = 1, dimension do
        assert(sum[axes[i]] == 2 * components[i])
        assert(difference[axes[i]] == 0)
      end
      raises(function() return v * v end)
      for _, invalid in ipairs({false, "bad", {}, Quaternion.identity()}) do
        raises(function() return v * invalid end)
        raises(function() return invalid * v end)
      end
      raises(function() return -v end)
    end
    local q = Quaternion.identity()
    assert(q.w == 1 and q.x == 0 and q.y == 0 and q.z == 0)
    raises(function() return 2 * q end)
    raises(function() return q * 2 end)
  )lua";
  int status = luaL_dostring(L, source);
  if (status != LUA_OK)
    std::fprintf(stderr, "%s\n", lua_tostring(L, -1));
  lua_close(L);
  if (status == LUA_OK)
    std::puts("Lua vector scalar multiplication tests passed");
  return status == LUA_OK ? 0 : 1;
}
