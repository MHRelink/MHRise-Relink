"""Run extracted production conversion code with host Lua and fake VM allocations."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[2]


def function(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth, end = 1, brace + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


def main():
    production = (ROOT / "runtime/src/loader/live_read.cpp").read_text(encoding="utf-8")
    enum = function(production, "enum class ValueKind") + ";"
    helpers = "\n".join(function(production, signature) for signature in (
        "std::span<uint8_t> boxed_payload(",
        "template <class T> void put_value(", "template <class T> T integer_arg(",
        "void write_scalar(", "void read_scalar(", "uintptr_t box_scalar(",
        "uintptr_t method_argument("))
    harness = r'''
#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <limits>
#include <memory>
#include <span>
#include <stdexcept>
#include <string>
#include <vector>
#include <lua.hpp>
using Bytes = std::span<const uint8_t>;
Bytes slice(Bytes bytes, size_t offset, size_t size) {
  if (offset > bytes.size() || size > bytes.size() - offset) throw std::runtime_error("range");
  return bytes.subspan(offset, size);
}
template<class T> T read(Bytes bytes, size_t offset) {
  T value; memcpy(&value, slice(bytes, offset, sizeof(T)).data(), sizeof(T)); return value;
}
@ENUM@
struct Tdb {
  std::vector<uint8_t> types = std::vector<uint8_t>(72 * 200);
  std::vector<uint8_t> sizes = std::vector<uint8_t>(48 * 200);
  Bytes impl(size_t row) { return Bytes(sizes).subspan(row / 72 * 48, 48); }
};
struct ReadFrame { Tdb db; };
struct Object { uintptr_t address; uint32_t type; uintptr_t release{}; };
constexpr char object_mt[] = "rise.sample.object";
ValueKind value_kind(Tdb&, uint32_t type) {
  if (type == 190) throw std::runtime_error("Unmanaged pointer signature");
  return static_cast<ValueKind>(type % 100);
}
bool isa(Tdb&, uint32_t actual, uint32_t expected) {
  return actual == expected || expected == uint32_t(ValueKind::Reference);
}
namespace mod_lua {
bool read_components(lua_State*, int, bool, float*, int) { return false; }
void push_components(lua_State*, bool, const float*, int) { throw std::runtime_error("unexpected vector"); }
}
bool push_cached_live_object(lua_State*, uintptr_t, uint32_t) { return false; }
uintptr_t managed_string(lua_State*, ReadFrame&, int) { throw std::runtime_error("unexpected string"); }
std::array<uintptr_t, 2> class_info{16, 0};
std::vector<std::unique_ptr<std::array<uint8_t, 80>>> allocations;
uintptr_t allocate_managed(ReadFrame&, uint32_t, bool) {
  allocations.push_back(std::make_unique<std::array<uint8_t, 80>>());
  auto* object = allocations.back()->data();
  auto info = reinterpret_cast<uintptr_t>(&class_info[1]);
  memcpy(object, &info, sizeof(info));
  return reinterpret_cast<uintptr_t>(object);
}
@HELPERS@
template<class T> void boxed(lua_State* L, ReadFrame& frame, uint32_t type, T value) {
  const uint32_t size = 16 + sizeof(T);
  memcpy(frame.db.types.data() + type * 72 + 20, &size, sizeof(size));
  auto address = allocate_managed(frame, type, false);
  memcpy(reinterpret_cast<void*>(address + 16), &value, sizeof(value));
  auto* handle = static_cast<Object*>(lua_newuserdatauv(L, sizeof(Object), 0));
  *handle = {address, type}; luaL_setmetatable(L, object_mt);
}
template<class T, class U> void converts(ReadFrame& frame, lua_State* L, ValueKind from,
                                       ValueKind to, T input, U expected, bool enum_source = false,
                                       bool enum_target = false) {
  lua_settop(L, 0);
  boxed(L, frame, uint32_t(from) + (enum_source ? 100 : 0), input);
  const uint32_t target = uint32_t(to) + (enum_target ? 100 : 0), payload = sizeof(U), size = 16 + payload;
  memcpy(frame.db.types.data() + target * 72 + 20, &size, sizeof(size));
  memcpy(frame.db.sizes.data() + target * 48 + 8, &payload, sizeof(payload));
  auto original = static_cast<Object*>(lua_touserdata(L, 1))->address;
  auto before = allocations.size();
  assert(method_argument(L, frame, 1, target, false) == 0);
  assert(lua_gettop(L) == 1 && allocations.size() == before);
  auto result = method_argument(L, frame, 1, target, true);
  assert(result != original && read<U>(boxed_payload(frame, result, target), 0) == expected);
  assert(read<T>(boxed_payload(frame, original, uint32_t(from) + (enum_source ? 100 : 0)), 0) == input);
  assert(lua_gettop(L) == 1);
}
void rejects(ReadFrame& frame, lua_State* L, ValueKind target, const char* error) {
  bool caught = false;
  try { method_argument(L, frame, 1, uint32_t(target), false); }
  catch (const std::runtime_error& ex) { caught = std::string(ex.what()) == error; }
  assert(caught);
}
int main() {
  auto* L = luaL_newstate(); assert(L); luaL_newmetatable(L, object_mt); lua_pop(L, 1);
  ReadFrame frame;
  converts<int32_t, float>(frame, L, ValueKind::I32, ValueKind::F32, 5, 5.0f);
  converts<int8_t, double>(frame, L, ValueKind::I8, ValueKind::F64, -7, -7.0);
  converts<float, int32_t>(frame, L, ValueKind::F32, ValueKind::I32, 2.0f, 2);
  converts<int32_t, double>(frame, L, ValueKind::I32, ValueKind::F64, 42, 42.0, true);
  converts<int32_t, uint8_t>(frame, L, ValueKind::I32, ValueKind::U8, 42, 42, false, true);
  converts<uint64_t, double>(frame, L, ValueKind::U64, ValueKind::F64, UINT64_MAX, double(UINT64_MAX));
  converts<uint64_t, uint64_t>(frame, L, ValueKind::U64, ValueKind::U64, UINT64_MAX, UINT64_MAX, false, true);
  converts<uint64_t, uint32_t>(frame, L, ValueKind::U64, ValueKind::U32, UINT32_MAX, UINT32_MAX);
  lua_settop(L, 0); boxed(L, frame, uint32_t(ValueKind::I32), int32_t(256));
  rejects(frame, L, ValueKind::U8, "Integer outside game type range");
  lua_settop(L, 0); boxed(L, frame, uint32_t(ValueKind::I32), int32_t(-1));
  rejects(frame, L, ValueKind::U32, "Integer outside game type range");
  for (double value : {2.5, std::numeric_limits<double>::infinity(), std::numeric_limits<double>::quiet_NaN()}) {
    lua_settop(L, 0); boxed(L, frame, uint32_t(ValueKind::F64), value);
    rejects(frame, L, ValueKind::I32, "Integer argument required");
  }
  lua_settop(L, 0); boxed(L, frame, uint32_t(ValueKind::U64), UINT64_MAX);
  rejects(frame, L, ValueKind::I64, "Integer outside game type range");
  lua_settop(L, 0); boxed(L, frame, uint32_t(ValueKind::F64), double(INT32_MAX) + 1);
  rejects(frame, L, ValueKind::I32, "Integer outside game type range");
  for (ValueKind type : {ValueKind::Bool, ValueKind::Reference, ValueKind::String, ValueKind::Struct, ValueKind::Vec3}) {
    lua_settop(L, 0); boxed(L, frame, uint32_t(type), uint64_t(0));
    rejects(frame, L, ValueKind::F32, "Incompatible managed argument");
  }
  lua_settop(L, 0); boxed(L, frame, 190, uint64_t(0));
  rejects(frame, L, ValueKind::F32, "Unmanaged pointer signature");
  lua_settop(L, 0); boxed(L, frame, uint32_t(ValueKind::I32), int32_t(5));
  rejects(frame, L, ValueKind::Struct, "Incompatible managed argument");
  rejects(frame, L, ValueKind::Bool, "Incompatible managed argument");
  auto original = static_cast<Object*>(lua_touserdata(L, 1))->address;
  assert(method_argument(L, frame, 1, uint32_t(ValueKind::I32), true) == original);
  assert(method_argument(L, frame, 1, uint32_t(ValueKind::Reference), true) == original);
  lua_settop(L, 0); lua_pushstring(L, "bad");
  rejects(frame, L, ValueKind::F32, "Numeric argument required");
  lua_settop(L, 0); lua_pushboolean(L, true);
  rejects(frame, L, ValueKind::I32, "Integer argument required");
  lua_close(L); std::puts("Production boxed numeric argument conversions and validation passed");
}
'''
    harness = harness.replace("@ENUM@", enum).replace("@HELPERS@", helpers)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/reframework-boxed-primitives"
    library = Path(sys.argv[2]) if len(sys.argv) > 2 else ROOT / "build/test-output/rise-touch-modules/lua-host.lib"
    lua = ROOT / "build/android-release-Ninja/_deps/lua54-src/src"
    if not lua.is_dir():
        lua = ROOT / "build/android-release/_deps/lua54-src/src"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "boxed_primitive_arguments_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler or not library.is_file():
        raise SystemExit("A C++ compiler and host Lua library are required")
    executable = run / ("boxed_primitive_arguments_test.exe" if os.name == "nt" else "boxed_primitive_arguments_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", f"/I{lua}", str(source),
                str(library), f"/Fo{run}/", f"/Fe{executable}"] if os.name == "nt" else
               [compiler, "-std=c++20", f"-I{lua}", str(source), str(library), "-o", str(executable)])
    env = dict(os.environ, TEMP=str(run), TMP=str(run))
    subprocess.run(command, cwd=run, env=env, check=True)
    subprocess.run([str(executable)], cwd=run, env=env, check=True)


if __name__ == "__main__":
    main()
