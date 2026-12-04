from pathlib import Path
import unittest


class HudEditViewportTest(unittest.TestCase):
    def test_all_hud_handles_use_the_independent_game_viewport_editor(self):
        root = Path(__file__).resolve().parents[2]
        touch = (root / "android/java/io/github/iamwilmar/mhriseport/TouchPad.java").read_text()
        editor = (root / "android/java/io/github/iamwilmar/mhriseport/RiseHudEditor.java").read_text()
        self.assertIn("RiseHudEditor.PART_COUNT", touch)
        self.assertIn("RiseHudEditor.move(f.ctl", touch)
        self.assertIn("if (c.hud())", touch)
        self.assertIn("screenX(Controls.Ctl part", editor)
        self.assertIn("screenY(Controls.Ctl part", editor)
        self.assertEqual(editor.count("case HUD_"), 28)
        self.assertNotIn("f.ctl == Ctl.HUD_MAP", touch)
        self.assertNotIn("f.ctl == Ctl.HUD_ITEMS", touch)
        self.assertNotIn("HUD_ITEM_ACTION", touch)

    def test_imported_ammo_position_is_clamped_before_native_publish(self):
        root = Path(__file__).resolve().parents[2]
        touch = (root / "android/java/io/github/iamwilmar/mhriseport/TouchPad.java").read_text()
        start = touch.index("private void publishHudLayout()")
        end = touch.index("private float scale", start)
        publish = touch[start:end]
        clamp = publish.index("if (part == Ctl.HUD_AMMO) RiseHudEditor.move(part, p[0], p[1], 0, 0, 1, 1, p)")
        self.assertLess(clamp, publish.index("float dx ="))
        self.assertLess(clamp, publish.index("host.hudPosition(i, dx, dy)"))


if __name__ == "__main__":
    unittest.main()
