# Item bar touch

Adds swipe navigation for the item bar and tap-to-use for the selected item. The module owns its gesture state, HUD hit testing, selection pulses, settings, and Lua HUD-bounds probe. `TouchPad` routes claimed pointer IDs and merges the module's button mask through `RiseOptionalModules`.

Swipe mode is selectable in Touch controls. Hold-L mode sends L+Y when swiping left and L+A when swiping right; D-pad mode sends only left/right. A short tap sends Y to use the current item and can be disabled independently.

License: GPL-3.0.
