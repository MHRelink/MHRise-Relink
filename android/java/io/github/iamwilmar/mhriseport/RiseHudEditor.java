package io.github.iamwilmar.mhriseport;

final class RiseHudEditor {
    static class Layout {
        final float homeX, homeY, width, height;
        Layout(float homeX, float homeY, float width, float height) {
            this.homeX = homeX; this.homeY = homeY; this.width = width; this.height = height;
        }
    }
    private static final Layout ABSENT = new Layout(.5f, .5f, 0, 0);
    private static final Layout AMMO = loadAmmo();
    static final int PART_COUNT = AMMO == ABSENT ? 6 : 7;
    private static final Controls.Ctl[] PARTS = {
            Controls.Ctl.HUD_MAP, Controls.Ctl.HUD_ITEMS, Controls.Ctl.HUD_WIREBUG,
            Controls.Ctl.HUD_SCROLL, Controls.Ctl.HUD_RADIAL, Controls.Ctl.HUD_SHORTCUT, Controls.Ctl.HUD_AMMO
    };

    private static Layout loadAmmo() {
        try {
            return (Layout) Class.forName("io.github.iamwilmar.mhriseport.RiseAmmoHudLayout")
                    .getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException removed) {
            return ABSENT;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            System.err.println("[optional HUD] ammo: " + error);
            return ABSENT;
        }
    }

    static boolean available(Controls.Ctl part) { return part != Controls.Ctl.HUD_AMMO || AMMO != ABSENT; }
    static Controls.Ctl part(int index) { return PARTS[index]; }

    static float screenX(Controls.Ctl part, float value, float left, float right) {
        return left + x(part, value) * (right - left);
    }

    static float screenY(Controls.Ctl part, float value, float top, float bottom) {
        return top + y(part, value) * (bottom - top);
    }

    static float width(Controls.Ctl part) {
        switch (part) {
            case HUD_MAP: return RiseMapLayout.WIDTH;
            case HUD_ITEMS: return RiseItemBarLayout.WIDTH;
            case HUD_WIREBUG: return RiseWirebugLayout.WIDTH;
            case HUD_SCROLL: return RiseWeaponScrollLayout.WIDTH;
            case HUD_RADIAL: return RiseRadialLayout.WIDTH;
            case HUD_SHORTCUT: return RiseShortcutLayout.WIDTH;
            case HUD_AMMO: return AMMO.width;
            default: throw new IllegalArgumentException("Not a HUD part: " + part);
        }
    }

    static float height(Controls.Ctl part) {
        switch (part) {
            case HUD_MAP: return RiseMapLayout.HEIGHT;
            case HUD_ITEMS: return RiseItemBarLayout.HEIGHT;
            case HUD_WIREBUG: return RiseWirebugLayout.HEIGHT;
            case HUD_SCROLL: return RiseWeaponScrollLayout.HEIGHT;
            case HUD_RADIAL: return RiseRadialLayout.HEIGHT;
            case HUD_SHORTCUT: return RiseShortcutLayout.HEIGHT;
            case HUD_AMMO: return AMMO.height;
            default: throw new IllegalArgumentException("Not a HUD part: " + part);
        }
    }

    static float homeX(Controls.Ctl part) { return x(part, Float.NaN); }
    static float homeY(Controls.Ctl part) { return y(part, Float.NaN); }

    static void move(Controls.Ctl part, float pixelX, float pixelY, float left, float top, float right, float bottom,
                     float[] position) {
        if (right <= left || bottom <= top) {
            position[0] = homeX(part);
            position[1] = homeY(part);
            return;
        }
        position[0] = x(part, (pixelX - left) / (right - left));
        position[1] = y(part, (pixelY - top) / (bottom - top));
    }

    private static float x(Controls.Ctl part, float value) {
        switch (part) {
            case HUD_MAP: return RiseMapLayout.x(value);
            case HUD_ITEMS: return RiseItemBarLayout.x(value);
            case HUD_WIREBUG: return RiseWirebugLayout.x(value);
            case HUD_SCROLL: return RiseWeaponScrollLayout.x(value);
            case HUD_RADIAL: return RiseRadialLayout.x(value);
            case HUD_SHORTCUT: return RiseShortcutLayout.x(value);
            case HUD_AMMO: return Float.isFinite(value)
                    ? Math.max(AMMO.width / 2, Math.min(1 - AMMO.width / 2, value)) : AMMO.homeX;
            default: throw new IllegalArgumentException("Not a HUD part: " + part);
        }
    }

    private static float y(Controls.Ctl part, float value) {
        switch (part) {
            case HUD_MAP: return RiseMapLayout.y(value);
            case HUD_ITEMS: return RiseItemBarLayout.y(value);
            case HUD_WIREBUG: return RiseWirebugLayout.y(value);
            case HUD_SCROLL: return RiseWeaponScrollLayout.y(value);
            case HUD_RADIAL: return RiseRadialLayout.y(value);
            case HUD_SHORTCUT: return RiseShortcutLayout.y(value);
            case HUD_AMMO: return Float.isFinite(value)
                    ? Math.max(AMMO.height / 2, Math.min(1 - AMMO.height / 2, value)) : AMMO.homeY;
            default: throw new IllegalArgumentException("Not a HUD part: " + part);
        }
    }
}
