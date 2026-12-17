# Widescreen menu and map fixes

- `fit_wide_screens.lua` adapts [wide_screens.cpp](https://github.com/klark231/mhrise-recomp/blob/v1.0.139/runtime/src/loader/wide_screens.cpp) from mhrise-recomp v1.0.139 (GPL-3.0-or-later), which credits yun-wulian's `adaptive_gui.lua`. It resizes loading screens, dialogs, lobby and quest maps, result backdrops, and event filters.
- `fix_wide_map.lua` adapts [map_fix.cpp](https://github.com/klark231/mhrise-recomp/blob/v1.0.139/runtime/src/loader/map_fix.cpp) from the same release. It corrects map-corner coordinates after `updateMapPos` and `updateMapPosForHyakuryu`.

The loader supplies the UI canvas after the game build and window patch checks pass. Wide ratios use `(1080 × aspect, 1080)` and narrow ratios use `(1920, 1920 ÷ aspect)`. Relink skips registration at 16:9, checks for a missing SceneManager, and stores map-hook state per invocation. A failed script load rolls back its hook registrations. The settings row is available in Lua builds.
