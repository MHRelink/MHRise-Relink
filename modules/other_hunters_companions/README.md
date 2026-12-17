# Other hunters and companions

`other_hunters.lua` adapts [other_hunters.cpp](https://github.com/klark231/mhrise-recomp/blob/v1.0.139/runtime/src/loader/other_hunters.cpp) from mhrise-recomp v1.0.139 (GPL-3.0-or-later). It can preserve the full presentation, disable effects, or replace remote hunters and companions with colored markers. The marker mode also shows remote hunter names when available.

The loader passes a callback that reads the existing `mhr.ini` settings. Relink adds an `on_script_reset` callback that restores hidden objects before Lua reloads. A failed load rolls back this module's hook and event registrations. The settings row is available in Lua builds.
