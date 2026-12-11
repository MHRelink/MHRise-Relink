# Touch modules and JP address adaptation (2026-11-28)

Source changes belong to this repository. This change does not modify save handling,
replace existing I2F black-line fixes, or attempt the deferred moving-scene flicker fix.

## Independent modules

| Feature | Implementation | Behavior |
| --- | --- | --- |
| Custom touch-button icon | Controls.isCustomIcon, SettingsMenu, TouchPad | Replaces an existing on-screen game button's default drawing with a user image; original proportions and alpha silhouette are kept without clipping to preset shapes. Existing layout image import/export is reused. |
| Preset and combo names | LayoutFiles.java, Controls.java, SettingsMenu.java | Saved presets 1–20 can be renamed; replacing a preset retains its name. Combo names reuse the existing per-bar labels, appear in menu/wheel selectors and survive layout export/import. Combo appearance opens the existing image picker and preserves the image proportions and touch silhouette. Empty names restore numbered defaults. |
| Four wirebug shortcuts | modules/wirebug_mode, TouchPad.java | One optional module owns A/X/B/X+A touch shortcuts and the shared wirebug icon. A, X and X+A follow the game's current weapon, draw state, operation type and shoulder swap; B retains its existing ZL+B wirefall binding. Removing the directory hides all four controls and editor entries, disables their output and stops the mode probe, while ordinary inputs and other modules remain available. The new slot is appended to preserve all previous control IDs and saved layouts. |
| Auto ZR | android/java/io/github/iamwilmar/mhriseport/RiseAutoZr.java | One-third touch-stick travel, sheathed weapon, gameplay input enabled; native ZR with hysteresis. Action buttons suspend it. |
| Auto ZR switch | RiseAutoZrSwitch.java | Separate on-screen control and settings switch; saved in controls preferences and layout exports. |
| Custom action bars | modules/action_bars, Controls.java, SettingsMenu.java | Each of the existing 20 layouts contains one base bar and 20 custom bars, with independent names (up to 24 UTF-16 units), button positions, styles, combos and wheel mappings. Names follow preferences, layout exports and village/quest snapshots. Removing the module restores 14 visible bars while retaining all 21 stored slots and their names; controller binding selectors stay global. |
| Standalone combo buttons | modules/combo_branches_only | Combos → Standalone combo buttons independently enables the existing eight editable touch combo slots; default off. This preference follows layout extension export/import. The same combo may also be assigned to a wheel without hiding its standalone button. Disabling the switch preserves combo contents, layout and physical bindings. Removing the directory restores standalone visibility. |
| Action wheels | modules/wheel_combos, RiseTouchWheel.java, TouchPad.java | Combos → Combos on wheels independently gates the A / X / ZR branches; default on to preserve existing configured wheels. The module owns the switch, its layout extension key and all wheel mapping UI. Touch controls → Action wheels keeps three collapsed rows; expand one to edit its per-wheel switch and four combo branches. The standalone and wheel switches may both be on. Existing wheel assignments remain saved per action bar. Removing only modules/wheel_combos and rebuilding removes wheel settings and restores ordinary A / X / ZR buttons, while standalone combos and physical bindings continue working. A selected branch replaces the primary output; cancel, layout changes and pause release inputs. |
| Main-button camera swipe | modules/wheel_camera_swipe, TouchPad.java | Each expanded A / X / ZR wheel has an independent Allow single-button camera swipe toggle, off by default. Enabled: dragging that main button holds its primary action and uses the existing camera swipe; the four open branches remain tappable. Disabled or removed: dragging selects wheel branches as before. This module owns its three preferences and optional-layout JSON keys, independently of blank-screen and ordinary button camera switches. Removing its directory and rebuilding removes its settings without affecting other input modules. |
| DSH screen gestures | RiseDshGesture.java, TouchPad.java | Replaces Java dispatch to the former direct menu/item-pouch pointer and hunt item-bar gesture. A blank right-side touch supports camera swipe or tap-to-A; eligible left-side zones provide latched D-pad directions or tap/long-press A. Button-assisted camera swipe remains available while a game button is held. The existing physical/virtual left stick and this project's Auto ZR path remain in place. |
| Blank-screen A in quests | modules/quest_touch_a | Touch controls → Blank-screen A in quests is on by default. Turning it off stops short taps and holds in blank screen areas from sending A during quest gameplay. The on-screen A button, wheel and combo actions, camera swipes, D-pad gestures and non-quest input keep their normal behavior. The switch follows full layout exports; removing the module directory and rebuilding restores the original gestures. |
| Shortcut-palette swipe | RiseDshGesture.java, TouchPad.java | Reuses the stable-1340 APK's dominant-axis D-pad swipe, strict max(screen height × 0.06, 40 px) threshold and direction latch until release. Holding L and starting inside the edited shortcut-palette bounds selects this input even after moving the palette outside its original left-side zone. Directional gestures keep ownership over button-assisted camera swipe; other fingers release independently. |
| Action-wheel branches (141) | RiseTouchWheel.java, TouchPad.java, modules/wheel_icons | Uses the reference 141's four original direction PNGs, 1.7r spacing, .72r branch radius, screen-edge clamping, 170ms expansion and selected gold rings. Drawing and touch hits share animated geometry. Overlapping main-button and branch hits use normalized center distance, with ties favoring the main button, so a clamped branch cannot steal the A/X/ZR center and its own center remains clickable. An open branch sends its combo on DOWN and holds it until UP; no extra release-time pulse or primary button is added. The current custom pictures remain higher priority. |
| Game-state bridge | runtime/src/loader/rise_game_state.lua.h, rise_touch.cpp | Uses the existing verified PlayerManager update entry; independent built-in Lua state, no user script or MOD UI needed. |
| D-pad visibility | RiseDpadToggle.java | Dedicated shortcut toggles the existing D-pad; hiding it releases its held directions. |
| Floating left stick | RiseFloatingStick.java | A touch in the left movement area creates a temporary stick; releasing hides it. Turning the mode off restores the fixed stick and its saved position. |
| Map layout | RiseMapLayout.java, TouchPad.java, rise_map_layout.lua.h | The editor publishes the map frame's absolute center in the fitted game viewport. The quest minimap measures its background rectangle, control point and parent transform, then moves its dedicated View once to align that center with the frame. Normal minimap mode intentionally hides the background; its geometry remains the anchor, with MapBackHyakuryu used only when MapBack is absent. Relayouts and recreated Views do not become new position baselines. Removing the HUD adjustment module leaves the map request inactive. |
| Item-bar layout | RiseItemBarLayout.java, rise_item_layout.lua.h | The item handle moves `_ItemPanel`'s View once so its attached contents keep their game-defined layout; the independent action prompt remains fixed. |
| Game shortcut-ring touch | RiseRadialTouch.java, rise_radial_touch.lua.h | Reads the visible ring's actual center and icon positions. Touching an icon and lifting selects its direction through L and the right stick, using the game's Type1 release or Type2 R3 confirmation setting. The ring gets first chance to claim overlapping touch-control areas; other touches keep their normal routing. Menu, pause, layout changes and cancellation clear the operation; MOD windows keep priority. |
| Palamute button (141) | modules/palamute_ride/RisePalamuteRide.java, assets/palamute_141.png | An independent editable blue-dog button reuses the PALAMUTE layout slot in the village and quests with the weapon sheathed. It follows the actual 141 input: hold the button to output A and release to stop; it is not a one-tap ride request. The former ride-specific Lua/JNI/ActionSlider path is removed. Ordinary village touch A is limited to 100ms; combo and physical-controller input retain their mappings. Delete the single module directory and rebuild to remove the feature. |
| HUD editor | RiseHudEditor.java, rise_hud_layout.cpp/.h, the six rise_*_layout.lua.h scripts | Handle order, geometry, home positions, viewport conversion and drag clamping live in the editor module. All six game HUD handles use the actual game viewport, including letterbox offsets; the native game-position transforms remain in their own module. |
| Wirebug and quest-book layout | RiseWirebugLayout.java, rise_quest_layout.lua.h | Independent editor handles and transforms; the JP HUD's `root_HunterWire` and quest target's `_pnl_top` are moved separately. |
| Weapon scroll / 技书 | RiseWeaponScrollLayout.java, rise_weapon_scroll_layout.lua.h | One editor handle moves the dedicated weapon-technique View once; its scroll icon, diamond base and prompts retain their game-defined relative positions. Other HUD Views remain independent. |
| HUD transform scheduling | rise_hud_layout.cpp, rise_hud_transform.lua.h | Changed coordinates apply on the next game update. The active quest map keeps its absolute frame center on every game update, including after dragging stops; menus and loading retain the regular cadence. Other HUD modules keep numeric translation state, restore the game position at zero offset, and recheck stable positions at 250 ms. |
| Touch output | RiseTouchOutput.java | Suppresses identical JNI input packets, preserves stick ownership/release edges, and reduces idle polling without changing the renderer's frame rate. |
| Legacy Java gesture helpers | RiseMenuPointerTouch.java, RiseItemPouchTouch.java | Kept as source and for existing native module interfaces/tests; TouchPad no longer dispatches ordinary screen gestures through them. |
| Vulkan display adaptation | runtime/src/nnsdk/nvn/mhgu_display.cpp | MHGU viewport/depth/scissor semantics adapted to Rise draw state; also maps direct-menu input into the displayed picture, excluding black bars. Internal renderer path, not shown in Settings. |
| Graphics addresses | runtime/src/nnsdk/graphics_profile.h | Version-specific game graphics settings and dynamic resolution; each has its own code guard. |

The Java controls use the existing single native input merge, so physical-controller buttons remain
independent. MOD-window and visible virtual-control hits are resolved before blank-screen gesture
routing; an active touch keeps its original gesture owner. Action-wheel branches use the same merged
button output. Pause, cancellation, layout changes and view detachment clear gesture and tap queues.
The previous native menu/item pointer implementations remain available, but there is no Java event
dispatch into them from TouchPad. The project's original left-stick run/Auto ZR behavior is retained.

The retained native menu/item pointer implementation uses actual GUI hit tests and
SelectItem.ListIndex rather than guessed screen rows. Explicit routes cover title/main menus,
facility lists, shop buying and the active item-box grid; other pages can use their list controller.
Hidden/disabled items, ambiguous active managers, changed objects/pages, holds, drags and
cancellation do not confirm. This route remains available to native callers, but TouchPad no longer
dispatches blank-screen Java touches to it. The module has a bounded queue, expires stale events,
runs only when needed and uses its own Lua VM. The loader asks the renderer for picture-coordinate
conversion through nnsdk_game_point, without linking the loader to Vulkan or sharing menu logic with
the render backend.

The editor exposes separate MAP, ITEMS and item-action handles; they are layout controls, not synthetic
game buttons. Floating-stick, D-pad visibility, map, item and action-prompt positions are saved with the existing
controls preferences and JSON layouts. MAP refers to the quest minimap, not the full-screen map.

The built-in state bridge is compiled with MHRISE_LUA_DEBUG (the signed build script enables it).
It does not install user hooks, modify the user's Lua files, or depend on them being enabled.
State-read and target-lock errors are caught separately. No object pointer is retained between
updates; only the target-manager identity and previous camera mode are remembered.

## MHGU reference boundary

References were read only from a local MHGU reference repository:
runtime/touch.cpp, runtime/hle/mousecam.c, runtime/hle/itembar.h,
runtime/host_input.c and runtime/nvn/vulkan/exec.c.
No MHGU game addresses, 32-bit game-object offsets or APK executable code were copied to Rise.

The backend work is an ongoing **compatibility adaptation to Rise**, with the per-area mapping
and remaining gaps in nvn-vulkan-adaptation.md. Existing equivalent Rise implementations retain
ownership of shaders, render targets, resources, submission and presentation. This round also
adapts depth-format capability checks, sampler LOD rules and optional D24-as-D32 depth-bias units.
It does not replace the backend with MHGU C sources or claim complete MHGU feature parity.
The existing black-line shader fix and save code are preserved.

## JP fixed addresses

RVA values below are specific to NSO build ID d2fd97779381fb9a836c674192d0133adbf4acac.
The runtime checks all 32 module-ID bytes, including the zero suffix.

| Entry / storage | US 16.0.1 | JP 16.0.2 |
| --- | --- | --- |
| SceneManager pointer slot | 0x12674898 | 0x127277f8 |
| Runtime System.Type table slot | 0x12674830 | 0x12727790 |
| Native DTI registry | 0x12a8c030 | 0x12b3f048 |
| Motion-node lookup | 0x7d2513c | 0x7ddf52c |
| Renderer pointer | 0x12950538 | 0x12a035e0 |
| Shadow system pointer | 0x12950580 | 0x12a03628 |
| Mesh LOD pointer | 0x12950568 | 0x12a03610 |
| GPU occlusion GOT slot | 0x12674d08 | 0x12727c68 |
| Shadow-size setter | 0x7564f1c | 0x75de36c |
| Dynamic-shadow setter | 0x7930a18 | 0x79b8e88 |
| Shadow-cache invalidation | 0x755f374 | 0x75d87c8 |
| Image-quality setter | 0x78a0ea0 | 0x7928e80 |
| RenderOutput quality load | 0x7936e20 | 0x79bf060 |

sdk.hook was already enabled for JP through managed_mod_features_verified. It continues to
resolve each method from the initialized TDB and the JP PlayerManager anchor, rather than using
US function RVAs. This patch adds the missing address consumers above. Primary-camera methods
are looked up by via.SceneManager.get_MainView and via.SceneView.get_PrimaryCamera.

Target-camera metadata was checked against both binaries: GetTargetEnemyList returns
List<TargetCameraManager.TargetEnemyList>, not a list of enemies. The module extracts
_RefEnemy, filters _TargetPossibleType == Possible, get_isBossEnemy() and
isDieBehaviorActive(), and passes the resulting enemy to ChangeTargetEnemy.
TargetCameraType.Continue and TargetPossibleType.Possible are both 2 in these two builds.

## Checks and limits

Host-test scripts are kept locally and are not distributed with the public repository. They cover
Java DSH screen-gesture and pulse/auto-ZR tests, C++ display geometry and version-profile tests,
and the embedded state/target scripts against Lua mock objects. Additional checks use the real US/JP expanded
images, pointer-producing instruction pairs, code guards, metadata signatures and enum constants.
These images are analysis inputs, not bundled game files. No device is used by these tests.

Additional host checks cover menu tapping/drag cancellation, actual embedded pointer Lua,
item-box and scroll cursor selection, popup blocking, picture-coordinate mapping, invalid LOD
ranges, depth-format capabilities, optional depth-bias dispatch and one-shot shadow-cache
invalidation when shadows are re-enabled. The real-image test verifies that both regional
dynamic-shadow setters branch to the guarded shadow invalidator.

HEAT work reduces redundant JNI calls and idle state/HUD polling. It does not cap FPS, reduce
resolution/quality, disable GPU features or change frame generation. No temperature or power
measurement has been made, so no numerical HEAT improvement is claimed.

The provided JP main was checked against the expanded image with all three NSO segment SHA-256
hashes. Build success and host mocks do not prove in-game behavior. Menu-state timing, target
camera behavior, HUD hit regions, real FPS and graphics behavior still need device validation.

## Optional feature modules (2026-12-04)

The selected wheel retention, unified auto-running and features 4–17 live in independent `modules/` directories.
See [module map and removal procedure](../modules/README.md). The fixed Java bridge uses optional
class loading; native callers use conditional includes. Both Java and native build inputs follow
the directories that still exist. Runtime reset releases input only; it preserves saved layouts,
controller bindings, switches and images. Layout ZIPs include module settings and bounded PNG assets.

`modules/auto_run` owns one run switch and follows the game's selected R/ZR run key. It retains
the original two button layout slots and legacy preferences for removal fallback; deleting the
module restores the old Auto ZR path without changing other modules.

`modules/bow_stick_x` independently recognizes the equipped bow and holds the game's selected
charge key only with the weapon drawn while the touch left stick moves beyond its configured deadzone. It reads the
same operation-type decision and shooting shoulder getter as BowReadyShot: X for portable
controls, otherwise R or ZR according to the game's shoulder swap. Centering, menus, the
item wheel, sheathing and manual actions release its output. Manual Y pauses charging beyond key-up
until confirmed sheathing or stick/input release; transient HUD resets preserve that pause.
Sheathed movement can run using the existing auto-run switch and mode. Any stick-assist output suspends both
automatic run paths without changing their switches. Removing the directory removes its
weapon/control-mode probe and charge action without changing other modules or saved layouts.

`modules/combo_branches_only` provides a standalone combo button switch, disabled by default.
Disabling it hides the buttons in play and layout editing, including their Add/Delete/Copy/appearance
entries; enabling it restores them. `modules/wheel_combos` controls the A/X/ZR wheels independently,
so both can be enabled together. Combo mappings, controller/keyboard bindings and stored layout
data remain intact. Deleting the standalone button module restores the original display policy on rebuild.

`modules/item_bar_touch` owns the item-bar swipe and tap-to-use input. It installs its own Lua bounds probe, captures only pointers that start on the live item bar, sends Y on a short tap, and keeps the v49 Hold-L / D-pad swipe modes. Removing the directory removes the module behavior; the optional bridge clears its deployed probe and stale bounds file on the next launch.

`modules/ammo_hud_layout` adds the independent Ammo / 子弹袋 handle to the existing HUD editor.
It moves the dedicated quest bullet/coating HUD View once, keeping descendant panels and contents
in the same coordinate space. Its Java file owns the handle geometry; its Lua file owns the
game-node lookup and transform state. Removing this directory and rebuilding hides that handle
and drops native slot 6; the original six slots and saved control identifiers remain intact.
See its [evidence and device-validation limits](../modules/ammo_hud_layout/evidence.md).
