#pragma once
#include <cstdint>
struct Module;
namespace rise { struct Tdb; }
namespace rise_touch {
enum State : unsigned { Menu = 1, HuntHud = 2, CanRun = 4, ItemPouch = 16, Village = 32 };
void update(const Module &, rise::Tdb &, uintptr_t context, uintptr_t manager, uintptr_t encoded_base);
unsigned state();
bool radial_geometry(float out[5]);
void interacting(bool active);
}
