# Direct camera swipe

This optional module lets touch drags write the active player camera angle after the Lua hook learns which angle component and sign each right stick axis drives. The existing smoothed right-stick path handles any axis that has not been learned or is unavailable.

Blank-area and button-held swipes both send positive Y for up to the game. During pitch calibration, the hook checks that the rendered view rises or falls with the stick for three consecutive samples. Until then, or if the view matrix is unavailable, vertical swipes stay on the stick. Horizontal calibration is independent.

The Lua hook is registered transactionally with the resident gameplay modules. It is restricted to builds accepted by `game_profile::has_managed_mod_features`, an active hunt or village state, and the player camera. Menus, the item pouch, radial touch, ignored camera input, reverse-option changes, stale axis masks, unsupported builds, missing module builds, and rejected angle writes use the existing stick path.

The UI retains the existing `camera_swipe` and `swipe_speed` preference keys. Sensitivity is clamped to 25–500% when loaded and imported. Without this directory, the JNI entry returns an empty axis mask and the original right-stick path handles both axes.

The Lua hook adapts [camera_swipe.cpp](https://github.com/klark231/mhrise-recomp/blob/v1.0.139/runtime/src/loader/camera_swipe.cpp) from mhrise-recomp v1.0.139 (GPL-3.0-or-later). Relink adds touch-scene checks and resets the learned axes when input options change.
