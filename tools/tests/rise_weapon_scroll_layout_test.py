from pathlib import Path
import unittest


class WeaponScrollLayoutTest(unittest.TestCase):
    def test_layout_moves_the_dedicated_view_without_moving_its_children(self):
        root = Path(__file__).resolve().parents[2]
        source = (root / "runtime/src/loader/rise_weapon_scroll_layout.lua.h").read_text()
        self.assertIn("get_refGuiHud_WeaponTechniqueMySet()", source)
        self.assertIn("get_field('pnl_WeaponTechniqueMyset')", source)
        self.assertEqual(source.count("create_hud_transform(true)"), 1)
        self.assertIn("return apply(component and component:call('get_View()'), dx, dy)", source)
        self.assertNotIn("-dx", source)
        self.assertNotIn("-dy", source)
        self.assertNotIn("GuiHud_QuestTarget", source)
        self.assertNotIn("_ActionPanel", source)
        self.assertFalse((root / "runtime/src/loader/rise_quest_layout.lua.h").exists())

    def test_pouch_handle_moves_the_item_view_once_and_leaves_action_prompt_fixed(self):
        root = Path(__file__).resolve().parents[2]
        source = (root / "runtime/src/loader/rise_item_layout.lua.h").read_text()
        self.assertEqual(source.count("create_hud_transform(true)"), 1)
        self.assertIn("local panel = hud and hud:get_field('_ItemPanel')", source)
        self.assertIn("return apply(component and component:call('get_View()'), dx, dy)", source)
        for field in ("_ItemIconPanel", "_ItemNameText", "_ItemButtonPanel", "_ItemActionPanel", "_ActionPanel"):
            self.assertNotIn(field, source)
        self.assertFalse((root / "runtime/src/loader/rise_item_action_layout.lua.h").exists())
        controls = (root / "android/java/io/github/iamwilmar/mhriseport/Controls.java").read_text()
        self.assertNotIn("HUD_ITEM_ACTION", controls)
        self.assertNotIn("HUD_ITEM_ACTION", (root / "android/java/io/github/iamwilmar/mhriseport/TouchPad.java").read_text())

    def test_radial_touch_claims_overlapping_control_area_first(self):
        root = Path(__file__).resolve().parents[2]
        source = (root / "android/java/io/github/iamwilmar/mhriseport/TouchPad.java").read_text()
        start = source.index("case MotionEvent.ACTION_DOWN:", source.index("boolean onTouchEvent"))
        end = source.index("case MotionEvent.ACTION_MOVE:", start)
        down = source[start:end]
        self.assertLess(down.index("f.radial = radial.down"), down.index("f.ctl = hit(f.x, f.y)"))
        self.assertNotIn("f.ctl == null && radialVisible", down)

    def test_own_shape_stick_picture_replaces_the_whole_visible_stick(self):
        root = Path(__file__).resolve().parents[2]
        source = (root / "android/java/io/github/iamwilmar/mhriseport/Glyphs.java").read_text()
        start = source.index("void stick(")
        end = source.index("// A button with the look", start)
        stick = source[start:end]
        replace = stick.index("if (picture != null && ownShape)")
        base = stick.index("c.drawRoundRect(box, round, round, fill)")
        self.assertLess(replace, base)
        self.assertIn("fitted(picture, cx, cy, r)", stick[replace:base])
        self.assertIn("touch still uses", (root / "android/java/io/github/iamwilmar/mhriseport/SettingsMenu.java").read_text())

if __name__ == "__main__":
    unittest.main()
