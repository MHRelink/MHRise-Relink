"""Source checks for Android routing that cannot initialize GameActivity on a host JVM."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "android/java/io/github/iamwilmar/mhriseport"


def method(source: str, signature: str) -> str:
    start = source.index(signature)
    first = source.index("{", start)
    depth = 1
    at = first + 1
    while depth:
        depth += (source[at] == "{") - (source[at] == "}")
        at += 1
    return source[first + 1:at - 1]


class Android131RoutingTest(unittest.TestCase):
    def test_optional_stick_actions_interrupt_run_before_output_merge(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        update = method(touch, "private void update(boolean moving)")
        action = "long stickAssist = cfg.optional().stickButtons(inputActive && !editing, gameState, (on & 1) != 0, lx, ly, buttons);"
        self.assertIn(action, update)
        self.assertIn("buttons |= stickAssist;", update)
        self.assertIn("autoZr.buttons(inputActive && !editing && stickAssist == 0", update)
        self.assertIn("cfg.optional().runButtons(inputActive && !editing && stickAssist == 0", update)
        self.assertLess(update.index(action), update.index("long manualButtons = buttons;"))
        self.assertLess(update.index(action), update.index("autoZr.buttons("))
        self.assertLess(update.index(action), update.index("cfg.optional().runButtons("))
        self.assertLess(update.index("cfg.optional().runButtons("), update.index("host.send("))

    def test_left_stick_141_switch_is_optional_and_does_not_press_a_game_key(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        self.assertIn("c == Ctl.AUTO_RUN_R && cfg.optional().autoRunState() < 0",
                      method(touch, "private boolean active("))
        self.assertIn("c == Ctl.AUTO_ZR && cfg.optional().autoRunState() >= 0",
                      method(touch, "private boolean active("))
        self.assertIn("c != Ctl.AUTO_RUN_R", method(touch, "private static boolean isButton("))
        press = method(touch, "private void press(")
        self.assertIn("c == Ctl.AUTO_RUN_R) return;", press)
        self.assertLess(press.index("c == Ctl.AUTO_RUN_R"), press.index("f.mask = cfg.buttons(c)"))
        release = method(touch, "private void release(")
        self.assertIn("c == Ctl.AUTO_RUN_R && lifted && !f.moved && cfg.optional().toggleAutoRun()", release)
        self.assertIn("ctl == Ctl.AUTO_RUN_R && cfg.optional().autoRunState() == 1",
                      method(touch, "private boolean syncAppearance("))
        self.assertIn('ctl == Ctl.AUTO_RUN_R ? "跑"', method(touch, "private void draw("))
        update = method(touch, "private void update(boolean moving)")
        self.assertIn("long manualButtons = buttons;", update)
        self.assertNotIn("runManualButtons", update)
        self.assertIn("cfg.optional().runButtons(", update)
        self.assertIn("Ctl.AUTO_RUN_R", method((JAVA / "SettingsMenu.java").read_text(encoding="utf-8"),
                                               "void editControl("))
        settings = (JAVA / "SettingsMenu.java").read_text(encoding="utf-8")
        self.assertIn('if (cfg.optional().autoRunState() < 0) toggle(tr("Auto ZR"', method(settings, "private void buildTouch("))
        self.assertIn('importFrom(o.optJSONObject("optionalModules"), o)',
                      method((JAVA / "Controls.java").read_text(encoding="utf-8"), "void fromJson("))

    def test_141_ride_control_is_optional_and_separate_from_short_a(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        active = method(touch, "private boolean active(")
        self.assertIn("c == Ctl.PALAMUTE && !cfg.optional().rideVisible(gameState, editing)", active)
        update = method(touch, "private void update(boolean moving)")
        self.assertIn("if (f.id < 0 || editing) continue;", update)
        self.assertIn("if (f.ctl == Ctl.PALAMUTE) rideHeld = true;", update)
        self.assertIn("if (f.ctl == Ctl.A)", update)
        self.assertIn("cfg.optional().interactionButtons(interaction, gameState, now)", update)
        self.assertIn("cfg.optional().rideButtons(inputActive && !editing && rideHeld, gameState)", update)
        self.assertLess(update.index("cfg.optional().rideButtons("), update.index("output.changed("))
        self.assertIn("cfg.optional().reset()", method(touch, "void releaseAll("))
        self.assertIn("cfg.optional().controlIcon(ctl)", method(touch, "private void draw("))
        self.assertIn("defaultRideIcon || cfg.fit[k]", method(touch, "private void draw("))
        self.assertNotIn("RisePalamuteRide", touch)
        for source in (touch, (JAVA / "GameActivity.java").read_text(encoding="utf-8"),
                       (ROOT / "runtime/src/loader/android_main.cpp").read_text(encoding="utf-8"),
                       (ROOT / "runtime/src/loader/rise_touch.cpp").read_text(encoding="utf-8"),
                       (ROOT / "runtime/CMakeLists.txt").read_text(encoding="utf-8")):
            self.assertNotIn("nativePalamuteRide", source)
            self.assertNotIn("rise_palamute_ride", source)

    def test_picker_request_codes_are_unique_and_save_route_is_retained(self):
        activity = (JAVA / "GameActivity.java").read_text(encoding="utf-8")
        names = ["PICK_IMAGE", "EXPORT_LAYOUT", "IMPORT_LAYOUT", "IMPORT_MOD", "IMPORT_CHEATS",
                 "IMPORT_DRIVER", "IMPORT_DLL", "IMPORT_SHADERS", "SAVE_ZIP", "SAVE_FOLDER",
                 "CONVERT_ZIP", "CONVERT_FOLDER", "SAVE_OUT", "LEARN_ZIP", "LEARN_FOLDER"]
        codes = {name: int(re.search(r"\b" + name + r"\s*=\s*(\d+)", activity).group(1)) for name in names}
        self.assertEqual(len(codes.values()), len(set(codes.values())), codes)
        result = method(activity, "protected void onActivityResult(")
        shader_branch = result[:result.index("} else if")]
        self.assertIn("request == IMPORT_SHADERS", shader_branch)
        self.assertNotIn("request == SAVE_ZIP", shader_branch)
        self.assertRegex(result, r"request == SAVE_ZIP[\s\S]+savePicked\(request, uri\)")
        self.assertIn("IMPORT_SHADERS", method(activity, "void importShaders("))
        self.assertIn("SAVE_ZIP", method(activity, "void pickSave("))

    def test_existing_back_policy_and_hud_editor_are_preserved(self):
        activity = (JAVA / "GameActivity.java").read_text(encoding="utf-8")
        self.assertIn("controls.androidBackOpensSettings", method(activity, "void applyPad("))
        self.assertIn("controls.androidBackOpensSettings", method(activity, "public void onBackPressed("))
        self.assertFalse((JAVA / "HudEditor.java").exists())
        self.assertFalse((JAVA / "HudLayout.java").exists())
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        self.assertIn("RiseHudEditor", touch)
        self.assertIn("RiseWeaponScrollLayout", (JAVA / "RiseHudEditor.java").read_text(encoding="utf-8"))

    def test_dsh_gesture_routes_after_mod_and_controls_and_merges_once(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        down = method(touch, "case MotionEvent.ACTION_POINTER_DOWN:")
        self.assertLess(down.index("modTouch"), down.index("f.ctl = hit("))
        self.assertLess(down.index("f.ctl = hit("), down.index("f.gesture.down("))
        self.assertIn("if (!editing && f.ctl == null)", down)
        self.assertIn("final RiseDshGesture gesture = new RiseDshGesture()", touch)
        self.assertIn("final RiseButtonPulse tapInput = new RiseButtonPulse()", touch)
        update = method(touch, "private void update(boolean moving)")
        self.assertIn("gesture.buttons(now)", update)
        self.assertIn("tapInput.buttons(now)", update)
        auto_zr = re.search(r"autoZr\.buttons\(([\s\S]+?)\);", update).group(1)
        self.assertIn("inputActive && !editing", auto_zr)
        self.assertIn("cfg.autoZr", auto_zr)
        self.assertIn("!cfg.optional().replacesAutoZr()", auto_zr)
        self.assertIn("cfg.optional().runButtons(", update)
        self.assertIn("long manualButtons = buttons;", update)
        self.assertRegex(update, r"runButtons\([^;]*manualButtons\)")
        self.assertLess(update.index("long manualButtons = buttons;"), update.index("autoZr.buttons("))
        self.assertLess(update.index("cfg.optional().runButtons("), update.index("output.changed("))
        self.assertNotIn("cfg.autoZr =", update)
        self.assertEqual(1, touch.count("host.send(buttons, on, lx, -ly, rightX, -rightY)"))

    def test_right_tap_cancels_native_touch_before_queuing_a(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        up = method(touch, "case MotionEvent.ACTION_UP:")
        self.assertIn("f.gesture.up(e.getX(i), e.getY(i)", up)
        self.assertIn("tap != 0 || all ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP", up)
        self.assertIn("if (tap != 0) { tapInput.add(tap, SystemClock.uptimeMillis()); host.tick(); }", up)
        self.assertIn("f.gesture.cameraEligible()", method(touch, "case MotionEvent.ACTION_MOVE:"))

    def test_hunt_item_bar_custom_touch_route_and_switch_are_absent(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        controls = (JAVA / "Controls.java").read_text(encoding="utf-8")
        settings = (JAVA / "SettingsMenu.java").read_text(encoding="utf-8")
        self.assertNotIn("RiseItemBarTouch", touch)
        self.assertNotIn("itemBarInput", touch)
        self.assertNotIn("itemBarTouch", controls)
        self.assertNotIn("item_bar_touch", controls)
        self.assertNotIn("itemBarTouch", settings)
        self.assertFalse((JAVA / "RiseItemBarTouch.java").exists())
        self.assertFalse((ROOT / "tools/tests/RiseItemBarTouchTest.java").exists())
        self.assertIn("HUD_ITEMS", controls)
        self.assertIn("RiseItemBarLayout", (JAVA / "RiseHudEditor.java").read_text(encoding="utf-8"))

    def test_l_held_shortcut_hud_swipe_uses_stable_pad_input(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        down = method(touch, "case MotionEvent.ACTION_POINTER_DOWN:")
        shortcut = down.index("boolean shortcutTouch =")
        self.assertIn("buttonHeld(Controls.L) && hudBox(Ctl.HUD_SHORTCUT).contains(f.x, f.y)", down[shortcut:])
        self.assertLess(shortcut, down.index("f.gesture.down("))
        guard = down[shortcut:down.index("if (!editing && f.ctl == null)", shortcut)]
        self.assertIn("cfg.touchOn", guard)
        self.assertIn("RiseGameState.HUNT_HUD | RiseGameState.MENU | RiseGameState.ITEM_POUCH", guard)
        self.assertNotIn("hudTaken()", guard)
        self.assertIn("getResources().getDisplayMetrics().density, f.down, shortcutTouch)", down)
        self.assertIn("(!f.gesture.active() || f.gesture.cameraEligible())", down)
        self.assertNotIn("!shortcutTouch", down)
        self.assertIn("if ((!f.gesture.active() || f.gesture.right()) && !hudTaken())", down)
        self.assertIn("buttons |= gesture & ~Controls.A", method(touch, "private void update(boolean moving)"))
        self.assertIn("private boolean buttonHeld(long buttons)", touch)

    def test_dsh_wheels_and_gesture_queues_are_cancelled(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        wheels = re.search(r"WHEEL_CONTROLS[ 	]*=[ 	]*{([^}]+)}", touch).group(1)
        self.assertEqual(["Ctl.A", "Ctl.X", "Ctl.ZR"], [button.strip() for button in wheels.split(",")])
        controls = (JAVA / "Controls.java").read_text(encoding="utf-8")
        settings = (JAVA / "SettingsMenu.java").read_text(encoding="utf-8")
        self.assertIn('return name == null ? "Combo " + (i + 1) : name;', controls)
        self.assertIn('String[] wheelNames = {"A", "X", "ZR"};', settings)
        self.assertIn('"组合键 " + (i + 1)', settings)
        self.assertNotIn("按键槽位", settings)
        draw_wheels = method(touch, "private void drawWheels(")
        self.assertIn("drawWheelBranches", draw_wheels)
        self.assertNotIn("glyphs.custom", draw_wheels)
        self.assertIn("canvas.drawCircle", method(touch, "private void drawWheelGlow("))
        self.assertNotIn("canvas.drawArc", method(touch, "private void drawWheelGlow("))
        active = method(touch, "private boolean active(")
        self.assertIn("c.combo() && wheelCombo(c) && !editing", active)
        move = method(touch, "case MotionEvent.ACTION_MOVE:")
        self.assertIn("if (moveWheel(f, e.getEventTime())) continue;", move)
        self.assertIn("RiseTouchWheel.commandOrPrimary(primary, command, f.wheelTapSelected)",
                      method(touch, "private boolean moveWheel("))
        release = method(touch, "void releaseAll(")
        for fragment in ["f.gesture.cancel()", "tapInput.cancel()", "f.wheelOwner = null",
                         "f.wheelBranch = -1", "autoZr.reset()"]:
            self.assertIn(fragment, release)
        for legacy in ["menuPointerTouch.", "itemPouchTouch."]:
            self.assertNotIn(legacy, touch)
        self.assertIn("final RiseButtonCameraSwipe buttonCameraSwipe", touch)
        self.assertIn("f.buttonCameraCandidate && buttonHeld()", touch)
        self.assertIn("buttonCameraSwipe.up(f.id)", touch)
        self.assertIn("cfg.cameraSwipe && f.gesture.cameraEligible()", method(touch, "case MotionEvent.ACTION_MOVE:"))

    def test_wheel_camera_is_optional_and_reuses_existing_camera_cleanup(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        move = method(touch, "case MotionEvent.ACTION_MOVE:")
        self.assertLess(move.index("if (f.wheelTapOwner != null) continue;"), move.index("if (moveWheel("))
        self.assertLess(move.index("if (moveWheel("), move.index("f.gesture.move("))
        down = method(touch, "case MotionEvent.ACTION_DOWN:")
        self.assertIn("cfg.buttonCameraSwipe || (f.wheelOwner != null", down)
        self.assertIn("cfg.optional().wheelCameraSwipe(wheelIndex(f.wheelOwner))", down)
        self.assertIn("releaseButtonCamera(f);", method(touch, "case MotionEvent.ACTION_UP:"))
        self.assertIn("releaseButtonCamera(primary);", method(touch, "private boolean wheelTapDown("))
        self.assertIn("buttonCameraSwipe.cancel()", method(touch, "void releaseAll("))
        settings = (JAVA / "SettingsMenu.java").read_text(encoding="utf-8")
        self.assertIn("cfg.optional().wheelSettings(this, w);", method(settings, "private void buildActionWheels("))

    def test_action_wheel_settings_are_compact_under_touch_controls(self):
        settings = (JAVA / "SettingsMenu.java").read_text(encoding="utf-8")
        touch = method(settings, "private void buildTouch(")
        combos = method(settings, "private void buildCombos(")
        wheels = method(settings, "private void buildActionWheels(")
        self.assertIn("buildActionWheels();", touch)
        for fragment in ["buildActionWheels", "wheelEnabled", "wheelCombo", '"Action wheels"']:
            self.assertNotIn(fragment, combos)
        self.assertIn("private int expandedWheel = -1;", settings)
        self.assertIn('String[] wheelNames = {"A", "X", "ZR"};', wheels)
        self.assertIn("wheel < Controls.WHEELS", wheels)
        self.assertIn("expandedWheel = expandedWheel == w ? -1 : w; build();", wheels)
        self.assertLess(wheels.index("row(tr(wheelNames[w]"), wheels.index("if (expandedWheel != w) continue;"))
        self.assertLess(wheels.index("if (expandedWheel != w) continue;"), wheels.index('toggle(tr("Enable wheel"'))
        self.assertIn("cfg.wheelEnabled[w] = v != 0; build();", wheels)
        self.assertIn("branch < Controls.WHEEL_BUTTONS", wheels)
        self.assertIn("cfg.wheelCombo[w][b] = v", wheels)
        self.assertIn("comboName(i - 1)", wheels)
        choice = method(settings, "public void choice(")
        self.assertIn("changed();", choice)

    def test_open_action_wheel_accepts_a_tap_on_a_mapped_branch(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        down = method(touch, "case MotionEvent.ACTION_DOWN:")
        self.assertLess(down.index("wheelTapDown(f)"), down.index("f.ctl = hit(f.x, f.y)"))
        branch_down = method(touch, "private boolean wheelTapDown(")
        self.assertIn("wheelBranchAt(wheel, f.x, f.y)", branch_down)
        self.assertIn("f.mask = wheelButton(wheel, branch)", branch_down)
        self.assertIn("primary.wheelOwner == owner", branch_down)
        self.assertIn("primary.mask = 0", branch_down)
        self.assertIn("primary.wheelBranch = -1", branch_down)
        self.assertIn("primary.wheelTapSelected = true", branch_down)
        self.assertIn("latched[owner.ordinal()] = false", branch_down)
        press = method(touch, "private void press(")
        self.assertIn("branch.wheelTapOwner == f.wheelOwner", press)
        self.assertIn("f.wheelTapSelected = true", press)
        self.assertLess(press.index("branch.wheelTapOwner"), press.index("cfg.hold[c.ordinal()]"))
        up = method(touch, "case MotionEvent.ACTION_UP:")
        self.assertIn("f.wheelTapOwner != null", up)
        branch_up = up[up.index("} else if (f.wheelTapOwner != null)"):up.index("} else if (f.hud)")]
        self.assertIn("f.mask = 0", branch_up)
        self.assertIn("wheelUsed(wheel, SystemClock.uptimeMillis())", branch_up)
        self.assertNotIn("tapInput.add", branch_up)
        self.assertIn("if (f.wheelTapOwner != null) continue;", method(touch, "case MotionEvent.ACTION_MOVE:"))
        self.assertIn("f.wheelTapOwner == WHEEL_CONTROLS[i]", method(touch, "private boolean wheelOpen("))
        update = method(touch, "private void update(boolean moving)")
        self.assertIn("else buttons |= cfg.optional().controlButtons(f.ctl, gameState, f.mask)", update)
        self.assertNotIn("f.ctl == null || editing", update)
        release = method(touch, "void releaseAll(")
        self.assertIn("f.wheelTapOwner = null", release)
        self.assertIn("f.mask = 0", release)
        for native in ["rise_menu_pointer.cpp", "rise_menu_pointer.h", "rise_menu_pointer.lua.h"]:
            self.assertTrue((ROOT / "runtime/src/loader" / native).is_file(), native)
        self.assertNotIn("edgeRun", touch)
        self.assertIn("RiseAutoZrSwitch", (JAVA / "SettingsMenu.java").read_text(encoding="utf-8"))

    def test_wheel_141_drawing_and_hit_test_share_geometry_and_cached_pictures(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        draw = method(touch, "private void drawWheelBranches(")
        hit = method(touch, "private int wheelBranchAt(")
        for source in (draw, hit):
            self.assertIn("RiseTouchWheel.slot(", source)
            self.assertIn("wheelButton(wheel, branch)", source)
        self.assertIn("RiseTouchWheel.contains(x, y, wheelSlot)", hit)
        self.assertIn("rect.set(bx - sr, by - sr, bx + sr, by + sr)", draw)
        self.assertIn("alpha * ease", draw)
        self.assertIn("f.wheelTapOwner == owner", method(touch, "private void drawWheels("))
        self.assertNotIn("glyphs.keyLabel", draw)
        icons = (ROOT / "modules/wheel_icons/java/RiseWheelIconsModule.java").read_text(encoding="utf-8")
        self.assertIn('context.getAssets().open("wheel_branch_"', method(icons, "public void attach("))
        self.assertIn("defaults[branch]", method(icons, "public Bitmap branchIcon("))
        self.assertNotIn("decode", method(icons, "public Bitmap branchIcon(").split("return cache")[1])

    def test_wirebug_buttons_are_direct_taps_with_a_zl_b_variant(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        controls = (JAVA / "Controls.java").read_text(encoding="utf-8")
        down = method(touch, "case MotionEvent.ACTION_POINTER_DOWN:")
        self.assertIn("press(f, true);", down)
        self.assertNotIn("wirebugGesture", touch)
        self.assertNotIn("RiseWirebugGesture", touch)
        self.assertNotIn("drawWirebugGestures", touch)
        self.assertIn("WIREBUG_A, WIREBUG_X, WIREBUG_B", controls)
        self.assertIn("case WIREBUG_B: return ZL | B;", controls)
        self.assertIn("ctl == Ctl.WIREBUG_B", touch)
        self.assertIn("ctl == Ctl.WIREBUG_XA", touch)
        self.assertIn("picture = wirebugAction", touch)
        self.assertIn("if (c.wirebug() && !cfg.optional().wirebugControlsEnabled()) return false;", touch)

    def test_hide_releases_all_touch_state_and_retains_gear(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        settings = (JAVA / "SettingsMenu.java").read_text(encoding="utf-8")
        self.assertIn("if (hiddenByPad()) releaseAll();", method(touch, "void setPadConnected("))
        release = method(touch, "void releaseAll(")
        for fragment in ["f.gesture.cancel()", "tapInput.cancel()", "f.wheelOwner = null",
                         "f.wheelBranch = -1", "autoZr.reset()", "floatingStick.cancel()",
                         "java.util.Arrays.fill(latched, false)", "lx = ly = rx = ry = 0"]:
            self.assertIn(fragment, release)
        self.assertNotIn("targetLock", touch)
        self.assertIn("cfg.cameraSwipe && f.gesture.cameraEligible()", method(touch, "case MotionEvent.ACTION_MOVE:"))
        self.assertIn("滑动转动视角", settings)
        active = method(touch, "private boolean active(")
        self.assertLess(active.index("Ctl.MENU"), active.index("hiddenByPad()"))
        self.assertIn("!hiddenByPad()", method(touch, "private boolean floatingMode("))

    def test_multicast_permission_and_lifecycle(self):
        manifest = (ROOT / "android/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn("android.permission.CHANGE_WIFI_MULTICAST_STATE", manifest)
        activity = (JAVA / "GameActivity.java").read_text(encoding="utf-8")
        self.assertIn("setLanDiscoveryActive(true)", method(activity, "protected void onResume("))
        for lifecycle in ["protected void onPause(", "protected void onDestroy("]:
            self.assertIn("setLanDiscoveryActive(false)", method(activity, lifecycle))

    def test_optional_sensors_and_rumble_require_resumed_window_focus(self):
        activity = (JAVA / "GameActivity.java").read_text(encoding="utf-8")
        focus = method(activity, "public void onWindowFocusChanged(")
        self.assertIn("if (controls != null) controls.optional().foreground(resumed && focused);", focus)
        self.assertLess(focus.index("super.onWindowFocusChanged(focused)"),
                        focus.index("controls.optional().foreground(resumed && focused)"))
        resume = method(activity, "protected void onResume(")
        self.assertIn("controls.optional().foreground(hasWindowFocus())", resume)
        self.assertLess(resume.index("resumed = true"), resume.index("controls.optional().foreground("))
        self.assertNotIn("controls.optional().foreground(true)", resume)
        pause = method(activity, "protected void onPause(")
        self.assertLess(pause.index("resumed = false"), pause.index("controls.optional().foreground(false)"))

    def test_scene_change_releases_input_before_republishing_controller_mappings(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        poll = method(touch, "private void pollGameState(")
        self.assertIn("boolean sceneChanged = cfg.optional().onGameState(cfg, next);", poll)
        changed = method(poll, "if (sceneChanged || controlsWereVisible != cfg.optional().controlsVisible())")
        self.assertLess(changed.index("releaseAll()"), changed.index("host.buttonRemoved()"))
        self.assertRegex(changed, r"if\s*\(sceneChanged\)\s*host\.buttonRemoved\(\)")
        self.assertLess(changed.index("host.buttonRemoved()"), changed.index("invalidate()"))
        activity = (JAVA / "GameActivity.java").read_text(encoding="utf-8")
        removed = method(activity, "public void buttonRemoved(")
        self.assertIn("applyPad()", removed)
        apply = method(activity, "void applyPad(")
        self.assertRegex(apply, r"nativePad\([^;]*controls\.padCombos\(\),\s*controls\.padMapping\(\)\)")

    def test_optional_import_is_validated_before_settings_or_images_change(self):
        source = (JAVA / "LayoutFiles.java").read_text(encoding="utf-8")
        imported = method(source, "private static void importArchive(")
        validation = imported.index('cfg.optional().validateImport(layout.optJSONObject("optionalModules"), optional)')
        settings = imported.index("cfg.fromJson(layout)")
        deletion = imported.index("cfg.imageFile(c).delete()")
        writing = imported.index("new FileOutputStream(target)")
        module_files = imported.index("cfg.optional().importFiles(optional)")
        self.assertLess(imported.index("validatePictures(optional)"), validation)
        for mutation in [settings, deletion, writing, module_files]:
            self.assertLess(validation, mutation)
        self.assertLess(settings, deletion)
        self.assertLess(module_files, imported.index("cfg.mirrorOptionalImages()"))
        bridge = (JAVA / "RiseOptionalModules.java").read_text(encoding="utf-8")
        self.assertIn("for (Module m : modules) m.validateImport(json, files)",
                      method(bridge[bridge.index("int size()"):], "void validateImport("))

    def test_scene_image_edits_also_update_the_base_image_for_module_removal(self):
        controls = (JAVA / "Controls.java").read_text(encoding="utf-8")
        image = method(controls, "void setImage(")
        self.assertIn("java.io.File target = imageFile(c)", image)
        self.assertIn('java.io.File base = new java.io.File(images, c.name() + ".png")', image)
        mirror = method(image, "if (!target.equals(base))")
        self.assertIn("java.nio.file.Files.copy(target.toPath(), base.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)", mirror)
        self.assertLess(image.index("tmp.renameTo(target)"), image.index("java.nio.file.Files.copy("))
        cleared = method(controls, "void clearImage(")
        self.assertIn("imageFile(c).delete()", cleared)
        self.assertIn('new java.io.File(images, c.name() + ".png").delete()', cleared)


if __name__ == "__main__":
    unittest.main()

