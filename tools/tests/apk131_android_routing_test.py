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
        self.assertIn("RiseWeaponScrollLayout", touch)

    def test_dsh_gesture_routes_after_mod_and_controls_and_merges_once(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        down = method(touch, "case MotionEvent.ACTION_POINTER_DOWN:")
        self.assertLess(down.index("modTouch"), down.index("f.ctl = hit("))
        self.assertLess(down.index("f.ctl = hit("), down.index("f.gesture.down("))
        self.assertIn("if (!editing && f.ctl == null && !shortcutTouch)", down)
        self.assertIn("final RiseDshGesture gesture = new RiseDshGesture()", touch)
        self.assertIn("final RiseButtonPulse tapInput = new RiseButtonPulse()", touch)
        update = method(touch, "private void update(boolean moving)")
        self.assertIn("gesture.buttons(now)", update)
        self.assertIn("tapInput.buttons(now)", update)
        self.assertIn("autoZr.buttons(inputActive && !editing && cfg.autoZr", update)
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

    def test_l_held_shortcut_hud_swipe_reaches_game_touch(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        down = method(touch, "case MotionEvent.ACTION_POINTER_DOWN:")
        shortcut = down.index("boolean shortcutTouch =")
        self.assertIn("buttonHeld(Controls.L) && hudBox(Ctl.HUD_SHORTCUT).contains(f.x, f.y)", down[shortcut:])
        self.assertLess(shortcut, down.index("f.gesture.down("))
        self.assertIn("f.ctl == null && !shortcutTouch", down)
        self.assertIn("cfg.buttonCameraSwipe && f.ctl == null && !shortcutTouch", down)
        self.assertIn("if ((!f.gesture.active() || f.gesture.right()) && !hudTaken())", down)
        self.assertIn("host.touchPoint(MotionEvent.ACTION_MOVE, f.x, f.y", method(touch, "case MotionEvent.ACTION_MOVE:"))
        self.assertIn("private boolean buttonHeld(long buttons)", touch)

    def test_dsh_wheels_and_gesture_queues_are_cancelled(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        wheels = re.search(r"WHEEL_CONTROLS[ 	]*=[ 	]*{([^}]+)}", touch).group(1)
        for button in ["Ctl.A", "Ctl.X", "Ctl.ZL"]:
            self.assertIn(button, wheels)
        controls = (JAVA / "Controls.java").read_text(encoding="utf-8")
        settings = (JAVA / "SettingsMenu.java").read_text(encoding="utf-8")
        self.assertIn('return name == null ? "Combo " + (i + 1) : name;', controls)
        self.assertIn('String[] wheelNames = {"A", "X", "ZL"};', settings)
        self.assertIn('"组合键 " + (i + 1)', settings)
        self.assertNotIn("按键槽位", settings)
        draw_wheels = method(touch, "private void drawWheels(")
        self.assertIn("drawWheelGlow", draw_wheels)
        self.assertNotIn("glyphs.custom", draw_wheels)
        self.assertIn("canvas.drawArc", method(touch, "private void drawWheelGlow("))
        active = method(touch, "private boolean active(")
        self.assertIn("c.combo() && wheelCombo(c) && !editing", active)
        move = method(touch, "case MotionEvent.ACTION_MOVE:")
        self.assertIn("RiseTouchWheel.commandOrPrimary(primary, command, f.wheelTapSelected)", move)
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

    def test_open_action_wheel_accepts_a_tap_on_a_mapped_branch(self):
        touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
        down = method(touch, "case MotionEvent.ACTION_DOWN:")
        self.assertLess(down.index("wheelTapDown(f)"), down.index("f.ctl = hit(f.x, f.y)"))
        self.assertIn("RiseTouchWheel.tapBranch", method(touch, "private boolean wheelTapDown("))
        up = method(touch, "case MotionEvent.ACTION_UP:")
        self.assertIn("f.wheelTapOwner != null", up)
        self.assertIn("!all && !f.moved && wheel >= 0 && branch == f.wheelTapBranch", up)
        self.assertIn("tapInput.add(command, SystemClock.uptimeMillis())", up)
        self.assertIn("owner.wheelOwner == f.wheelTapOwner", up)
        self.assertIn("owner.wheelTapSelected = true", up)
        for native in ["rise_menu_pointer.cpp", "rise_menu_pointer.h", "rise_menu_pointer.lua.h"]:
            self.assertTrue((ROOT / "runtime/src/loader" / native).is_file(), native)
        self.assertNotIn("edgeRun", touch)
        self.assertIn("RiseAutoZrSwitch", (JAVA / "SettingsMenu.java").read_text(encoding="utf-8"))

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


if __name__ == "__main__":
    unittest.main()

