package io.github.iamwilmar.mhriseport;

public final class RiseHudEditorTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void close(float expected, float actual, String message) {
        if (Math.abs(expected - actual) > 0.001f) throw new AssertionError(message + ": " + actual);
    }

    public static void main(String[] args) {
        check(RiseHudEditor.PART_COUNT == 6 || RiseHudEditor.PART_COUNT == 7,
                "six original handles plus the optional ammo handle");
        Controls.Ctl[] original = {Controls.Ctl.HUD_MAP, Controls.Ctl.HUD_ITEMS, Controls.Ctl.HUD_WIREBUG,
                Controls.Ctl.HUD_SCROLL, Controls.Ctl.HUD_RADIAL, Controls.Ctl.HUD_SHORTCUT};
        for (int i = 0; i < original.length; i++) check(RiseHudEditor.part(i) == original[i], "original native slot order");
        check((RiseHudEditor.PART_COUNT == 7) == RiseHudEditor.available(Controls.Ctl.HUD_AMMO),
                "module removal also removes its editor handle");
        float left = 320, top = 0, right = 2880, bottom = 1440;
        for (int i = 0; i < RiseHudEditor.PART_COUNT; i++) {
            Controls.Ctl part = RiseHudEditor.part(i);
            close(left + RiseHudEditor.homeX(part) * (right - left),
                    RiseHudEditor.screenX(part, RiseHudEditor.homeX(part), left, right), "HUD home X uses game viewport");
            close(top + RiseHudEditor.homeY(part) * (bottom - top),
                    RiseHudEditor.screenY(part, RiseHudEditor.homeY(part), top, bottom), "HUD home Y uses game viewport");
            float[] position = {0, 0, 1};
            RiseHudEditor.move(part, left + .75f * (right - left), top + .25f * (bottom - top),
                    left, top, right, bottom, position);
            close(.75f, position[0], "drag converts viewport X");
            close(.25f, position[1], "drag converts viewport Y");
            check(RiseHudEditor.width(part) > 0 && RiseHudEditor.height(part) > 0,
                    "each handle has its own hit-box size");
        }
        int[][] surfaces = {{3200, 1440, 0, 0}, {2880, 1380, 160, 24}, {2881, 1381, 161, 25}};
        float[] aspects = {16f / 9, 4f / 3, 16f / 10, 21f / 9, 0};
        float[][] destinations = {
                {RiseMapLayout.HOME_X, RiseMapLayout.HOME_Y, RiseMapLayout.HOME_X, RiseMapLayout.HOME_Y},
                {.5f, .5f, .5f, .5f}, {.75f, .25f, .75f, .25f},
                {-1, 2, RiseMapLayout.WIDTH / 2, 1 - RiseMapLayout.HEIGHT / 2},
                {2, -1, 1 - RiseMapLayout.WIDTH / 2, RiseMapLayout.HEIGHT / 2}
        };
        for (int[] surface : surfaces) for (float aspect : aspects) {
            float[] viewport = RiseMapLayout.viewport(surface[0], surface[1], aspect, surface[2], surface[3]);
            float width = viewport[2] - viewport[0], height = viewport[3] - viewport[1];
            close((viewport[0] + viewport[2]) / 2,
                    RiseHudEditor.screenX(Controls.Ctl.HUD_MAP, .5f, viewport[0], viewport[2]),
                    "map frame center uses the fitted game viewport X");
            close((viewport[1] + viewport[3]) / 2,
                    RiseHudEditor.screenY(Controls.Ctl.HUD_MAP, .5f, viewport[1], viewport[3]),
                    "map frame center uses the fitted game viewport Y");
            float[] position = {RiseMapLayout.HOME_X, RiseMapLayout.HOME_Y, 1};
            for (float[] destination : destinations) {
                RiseHudEditor.move(Controls.Ctl.HUD_MAP, viewport[0] + destination[0] * width,
                        viewport[1] + destination[1] * height,
                        viewport[0], viewport[1], viewport[2], viewport[3], position);
                close(destination[2], position[0], "map drag stores the selected or clamped viewport X");
                close(destination[3], position[1], "map drag stores the selected or clamped viewport Y");
                float frameX = RiseHudEditor.screenX(Controls.Ctl.HUD_MAP, position[0], viewport[0], viewport[2]);
                float frameY = RiseHudEditor.screenY(Controls.Ctl.HUD_MAP, position[1], viewport[1], viewport[3]);
                close(viewport[0] + destination[2] * width, frameX, "map frame follows the dragged X");
                close(viewport[1] + destination[3] * height, frameY, "map frame follows the dragged Y");
                RiseHudEditor.move(Controls.Ctl.HUD_MAP, frameX, frameY,
                        viewport[0], viewport[1], viewport[2], viewport[3], position);
                close(destination[2], position[0], "map frame X survives a screen round trip");
                close(destination[3], position[1], "map frame Y survives a screen round trip");
            }
        }
        float[] clamped = {0, 0, 1};
        RiseHudEditor.move(Controls.Ctl.HUD_ITEMS, -100, 2000, left, top, right, bottom, clamped);
        close(RiseItemBarLayout.WIDTH / 2, clamped[0], "item handle stays inside viewport left edge");
        close(1 - RiseItemBarLayout.HEIGHT / 2, clamped[1], "item handle stays inside viewport bottom edge");
        RiseHudEditor.move(Controls.Ctl.HUD_MAP, 1, 1, 4, 4, 4, 4, clamped);
        close(RiseMapLayout.HOME_X, clamped[0], "invalid viewport restores the map handle position");
        close(RiseMapLayout.HOME_Y, clamped[1], "invalid viewport restores the map handle position");
        System.out.println("RiseHudEditor tests passed.");
    }
}
