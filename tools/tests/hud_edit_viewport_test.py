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
        self.assertEqual(editor.count("case HUD_"), 24)
        self.assertNotIn("f.ctl == Ctl.HUD_MAP", touch)
        self.assertNotIn("f.ctl == Ctl.HUD_ITEMS", touch)
        self.assertNotIn("HUD_ITEM_ACTION", touch)


if __name__ == "__main__":
    unittest.main()
