package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import org.json.JSONException;
import org.json.JSONObject;

// Only this bridge knows optional class names: removing a module directory needs no caller edits.
final class RiseOptionalModules {
    interface Menu {
        String tr(String en, String zh);
        void toggle(String title, String help, IntSupplier get, IntConsumer set);
        void exclusive(String title, String help, String[] options, String[] flags);
        void flag(String title, String help, String flag, boolean inverted);
        void number(String title, String help, int lo, int hi, int step, String suffix, IntSupplier get, IntConsumer set);
        void choice(String title, String help, String[] options, IntSupplier get, IntConsumer set);
        void action(String title, String help, Runnable action);
        default void header(String title) {}
        default void note(String text) {}
        default void rebuild() {}
        Ini ini();
        Controls controls();
        Context context();
        void changed();
        void pickImage(Consumer<Bitmap> callback);
        default void prompt(String title, String guide, String initial, int max, Consumer<String> done) {}
    }

    static abstract class Module {
        int actionBarCount() { return 14; }
        String actionBarLabel(Controls controls, int slot, String fallback) { return fallback; }
        void actionBarSettings(Menu ui) {}
        void load(SharedPreferences prefs) {}
        void attach(Context context) {}
        void settings(Menu ui, int page) {}
        boolean upscaler(Menu ui) { return false; }
        void luaSettings(Menu ui, GameActivity activity) {}
        void exportTo(JSONObject json) throws JSONException {}
        void importFrom(JSONObject json) throws JSONException {}
        void importFrom(JSONObject extensions, JSONObject root) throws JSONException {
            if (extensions != null) importFrom(extensions);
        }
        java.util.Map<String, byte[]> exportFiles() throws java.io.IOException { return java.util.Collections.emptyMap(); }
        void validateImport(JSONObject json, java.util.Map<String, byte[]> files) throws JSONException, java.io.IOException {}
        void importFiles(java.util.Map<String, byte[]> files) throws java.io.IOException {}
        void reset() {}
        void restoreDefaults() {}
        boolean radialTouchDown(int id, float x, float y, float[] geometry, long now) { return false; }
        void radialTouchMove(int id, float x, float y) {}
        void radialTouchUp(int id, float x, float y, long now) {}
        void radialTouchUpdate(long now, boolean visible) {}
        long radialTouchButtons() { return 0; }
        float radialTouchX() { return 0; }
        float radialTouchY() { return 0; }
        boolean radialTouchActive() { return false; }
        void radialTouchCancel() {}
        boolean itemBarTouchDown(int id, float x, float y, float rawX, float rawY, int state,
                                 boolean enabled, TouchPad pad, long now) { return false; }
        void itemBarTouchMove(int id, float x, float y, long now) {}
        void itemBarTouchUp(int id, float x, float y, long now, boolean cancelled) {}
        long itemBarTouchButtons(long now) { return 0; }
        boolean itemBarTouchActive() { return false; }
        void close() {}
        void foreground(boolean active) {}
        String[] flags() { return new String[0]; }
        boolean replacesAutoZr() { return false; }
        int autoRunState() { return -1; }
        boolean toggleAutoRun() { return false; }
        long stickButtons(boolean active, int state, boolean stick, float x, float y, long manual) { return 0; }
        long runButtons(boolean active, int state, boolean stick, float x, float y, long manual) { return 0; }
        void rumble(float left, float right) {}
        boolean onGameState(Controls controls, int state) { return false; }
        File controlImage(Controls.Ctl control) { return null; }
        Bitmap controlIcon(Controls.Ctl control) { return null; }
        boolean rideVisible(int state, boolean editing) { return false; }
        long rideButtons(boolean held, int state) { return 0; }
        long controlButtons(Controls.Ctl control, int state, long buttons) { return buttons; }
        boolean wirebugControlsEnabled() { return false; }
        boolean screenGestureAEnabled(int state) { return true; }
        long interactionButtons(long buttons, int state, long now) { return buttons; }
        Bitmap branchIcon(Controls.Ctl owner, int branch) { return null; }
        long[] padCombos() { return new long[0]; }
        long[] keyCombos() { return new long[0]; }
        boolean controlsVisible() { return true; }
        boolean standaloneCombosVisible() { return true; }
        boolean actionWheelsEnabled() { return false; }
        boolean wheelGlowEnabled() { return false; }
        int wheelGlowStyle() { return 0; }
        void wheelSettings(Menu ui, int wheel) {}
        boolean wheelCameraSwipe(int wheel) { return false; }
        void wheelOpened(int wheel, long now) {}
        void wheelReleased(int wheel, long now) {}
        void wheelUsed(int wheel, long now) {}
        boolean wheelOpen(int wheel, long now) { return false; }
        long nextWheelExpiry(long now) { return Long.MAX_VALUE; }
        boolean hudAdjustmentAvailable() { return false; }
        boolean shaderWarmupAvailable() { return false; }
        boolean hudAdjustmentEditing() { return false; }
        void hudAdjustmentEditing(boolean active) {}
        void resetHudLayout(float[][] positions) {}
    }

    interface ShaderPackVariantSupport {
        long fromSdf(long print, byte[] data, int controlOffset, int codeOffset, int codeSize) throws java.io.IOException;
        long fromPack(long print, RandomAccessFile pack, long codeOffset, byte[] control, int codeSize, int stage)
                throws java.io.IOException;
    }

    private static final String[] CLASSES = {"RiseWheelRetention", "RiseAutoRun", "RiseDrawDistanceModule",
            "RiseGyroMotionModule", "RiseGameRumbleModule", "RiseSceneLayoutModule", "RiseLoadingControlsModule",
            "RiseWheelIconsModule", "RiseControllerBindingsModule", "RisePerformanceHudModule",
            "RiseBindlessArraysModule", "RiseMesaCacheModule", "RiseWheelGlowModule",
            "RiseControlsExportModule", "RiseHudProbeModule", "RisePalamuteRide", "RiseComboBranchesOnly",
            "RiseWirebugMode", "RiseWheelCameraSwipe", "RiseHudAdjustmentModule", "RiseLuaReloadModule",
            "RisePowerHudModule", "RiseWheelCombosModule", "RiseQuestTouchA", "RiseThermalHudModule", "RiseRadialTouch", "RiseItemBarTouch",
            "RiseLanDiagnosticsModule", "RiseOtherHuntersCompanionsModule", "RiseWidescreenMenuMapModule", "RiseShaderWarmupModule", "RiseSgsr1Module",
            "RiseHighFpsModule", "RisePresentGridModule", "RiseCpuWorkModule", "RiseWidescreenFovModule"};
    static final Module ACTION_BARS = loadActionBars();
    static final RiseOptionalModules EMPTY = new RiseOptionalModules();
    private final ArrayList<Module> modules = new ArrayList<>();

    private RiseOptionalModules() {}
    private static Module loadActionBars() {
        try {
            return (Module) Class.forName("io.github.iamwilmar.mhriseport.RiseActionBars")
                    .getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException removed) {
            // Removing the module restores the original visible bar count.
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            System.err.println("[optional action bars] " + error);
        }
        return new Module() {};
    }
    private static final ShaderPackVariantSupport SHADER_PACK_VARIANTS = loadShaderPackVariants();
    private static ShaderPackVariantSupport loadShaderPackVariants() {
        try {
            return (ShaderPackVariantSupport) Class.forName(
                    "io.github.iamwilmar.mhriseport.RiseShaderPackBuilderModule", false,
                    RiseOptionalModules.class.getClassLoader()).getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException removed) {
            // Removing shader_pack_builder restores print-only builder identities.
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            System.err.println("[shader pack builder] Variant support unavailable: " + unavailable);
        }
        return null;
    }
    static ShaderPackVariantSupport shaderPackVariantSupport() { return SHADER_PACK_VARIANTS; }
    static ShaderPack.Source runtimeShaders() throws java.io.IOException {
        try {
            return (ShaderPack.Source) Class.forName("io.github.iamwilmar.mhriseport.RuntimeShaderJournal")
                    .getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException removed) {
            return null;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new java.io.IOException("Runtime shader journal unavailable", failure);
        }
    }
    static void shaderPackBuildAction(android.app.Activity activity, File data, DumpScanner.Result game,
                                      boolean chinese, java.util.function.BiConsumer<String, Runnable> add) {
        try {
            Class.forName("io.github.iamwilmar.mhriseport.RiseShaderPackBuilderModule")
                    .getDeclaredMethod("offer", android.app.Activity.class, File.class, DumpScanner.Result.class,
                            boolean.class, java.util.function.BiConsumer.class).invoke(null, activity, data, game, chinese, add);
        } catch (ClassNotFoundException removed) {
            // A build without the optional generator still imports shader packs as before.
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            System.err.println("[shader pack builder] " + error);
        }
    }

    static void shaderPackBeforeLaunch(android.app.Activity activity, File data, DumpScanner.Result game,
                                       boolean chinese, Runnable launch) {
        AtomicBoolean launched = new AtomicBoolean();
        AtomicReference<Throwable> launchFailure = new AtomicReference<>();
        Runnable launchOnce = () -> {
            if (!launched.compareAndSet(false, true)) return;
            try {
                launch.run();
            } catch (RuntimeException | Error failure) {
                launchFailure.set(failure);
                throw failure;
            }
        };
        try {
            Class.forName("io.github.iamwilmar.mhriseport.RiseShaderPreparationModule")
                    .getDeclaredMethod("beforeLaunch", android.app.Activity.class, File.class,
                            DumpScanner.Result.class, boolean.class, Runnable.class)
                    .invoke(null, activity, data, game, chinese, launchOnce);
        } catch (ClassNotFoundException | NoSuchMethodException removed) {
            launchOnce.run();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            Throwable failure = launchFailure.get();
            if (failure instanceof RuntimeException) throw (RuntimeException) failure;
            if (failure instanceof Error) throw (Error) failure;
            System.err.println("[shader pack startup] " + error);
            launchOnce.run();
        }
    }

    static String syncLooseNatives(File data) throws java.io.IOException {
        try {
            Class<?> type = Class.forName("io.github.iamwilmar.mhriseport.LooseNatives", false,
                    RiseOptionalModules.class.getClassLoader());
            return (String) type.getDeclaredMethod("sync", File.class).invoke(null, data);
        } catch (ClassNotFoundException removed) {
            return null;
        } catch (java.lang.reflect.InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof java.io.IOException) throw (java.io.IOException) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new java.io.IOException("Loose natives sync failed", cause);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            throw new java.io.IOException("Loose natives sync module could not start", failure);
        }
    }
    static void prepareLaunch(Context context) {
        for (String name : CLASSES) {
            try {
                Class.forName("io.github.iamwilmar.mhriseport." + name)
                        .getDeclaredMethod("prepareLaunch", Context.class).invoke(null, context);
            } catch (ClassNotFoundException removed) {
                if (context != null && "RiseItemBarTouch".equals(name)) cleanupItemBarTouch(context);
            } catch (NoSuchMethodException absent) {
                // Most modules only run after the game opens.
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                System.err.println("[optional launch] " + name + ": " + error);
            }
        }
    }
    private static void cleanupItemBarTouch(Context context) {
        File files = context.getFilesDir();
        for (String path : new String[] {"reframework/autorun/dsh_item_bar_bounds.lua",
                "reframework/autorun/dsh_item_bar_bounds.lua.tmp", "item_touch_bounds.txt", "item_touch_bounds.txt.tmp"}) {
            try { java.nio.file.Files.deleteIfExists(new File(files, path).toPath()); }
            catch (java.io.IOException error) { System.err.println("[optional cleanup] item bar touch: " + error); }
        }
    }

    RiseOptionalModules(SharedPreferences prefs, Context context) {
        for (String name : CLASSES) {
            try {
                Module module = (Module) Class.forName("io.github.iamwilmar.mhriseport." + name)
                        .getDeclaredConstructor().newInstance();
                module.load(prefs);
                module.attach(context);
                modules.add(module);
            } catch (ClassNotFoundException removed) {
                // A deleted module leaves its original game behavior in place.
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                System.err.println("[optional] " + name + ": " + error);
            }
        }
    }
    static boolean lanDiagnosticsEnabled(Context context) {
        try {
            Class.forName("io.github.iamwilmar.mhriseport.RiseLanDiagnosticsModule", false,
                    RiseOptionalModules.class.getClassLoader());
            return BugReport.shouldIncludeLanDiagnostics(true, context.getSharedPreferences("controles", Context.MODE_PRIVATE)
                    .getBoolean("lan_diagnostics_enabled", false));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return BugReport.shouldIncludeLanDiagnostics(false, false);
        }
    }
    int size() { return modules.size(); }
    void settings(Menu ui, int page) { for (Module m : modules) m.settings(ui, page); }
    boolean upscaler(Menu ui) { for (Module m : modules) if (m.upscaler(ui)) return true; return false; }
    void luaSettings(Menu ui, GameActivity activity) { for (Module m : modules) m.luaSettings(ui, activity); }
    void wheelSettings(Menu ui, int wheel) { for (Module m : modules) m.wheelSettings(ui, wheel); }
    boolean wheelCameraSwipe(int wheel) { for (Module m : modules) if (m.wheelCameraSwipe(wheel)) return true; return false; }
    void exportTo(JSONObject json) throws JSONException { for (Module m : modules) m.exportTo(json); }
    void importFrom(JSONObject json) throws JSONException { if (json != null) for (Module m : modules) m.importFrom(json); }
    void importFrom(JSONObject extensions, JSONObject root) throws JSONException {
        for (Module m : modules) m.importFrom(extensions, root);
    }
    java.util.Map<String, byte[]> exportFiles() throws java.io.IOException {
        java.util.Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        for (Module m : modules) files.putAll(m.exportFiles());
        return files;
    }
    void importFiles(java.util.Map<String, byte[]> files) throws java.io.IOException { for (Module m : modules) m.importFiles(files); }
    void validateImport(JSONObject json, java.util.Map<String, byte[]> files) throws JSONException, java.io.IOException {
        if (json != null) for (Module m : modules) m.validateImport(json, files);
    }
    void reset() { for (Module m : modules) m.reset(); }
    void restoreDefaults() { for (Module m : modules) m.restoreDefaults(); }
    boolean radialTouchDown(int id, float x, float y, float[] geometry, long now) {
        for (Module m : modules) if (m.radialTouchDown(id, x, y, geometry, now)) return true;
        return false;
    }
    void radialTouchMove(int id, float x, float y) { for (Module m : modules) m.radialTouchMove(id, x, y); }
    void radialTouchUp(int id, float x, float y, long now) { for (Module m : modules) m.radialTouchUp(id, x, y, now); }
    void radialTouchUpdate(long now, boolean visible) { for (Module m : modules) m.radialTouchUpdate(now, visible); }
    long radialTouchButtons() { long buttons = 0; for (Module m : modules) buttons |= m.radialTouchButtons(); return buttons; }
    float radialTouchX() { for (Module m : modules) if (m.radialTouchActive()) return m.radialTouchX(); return 0; }
    float radialTouchY() { for (Module m : modules) if (m.radialTouchActive()) return m.radialTouchY(); return 0; }
    boolean radialTouchActive() { for (Module m : modules) if (m.radialTouchActive()) return true; return false; }
    void radialTouchCancel() { for (Module m : modules) m.radialTouchCancel(); }
    boolean itemBarTouchDown(int id, float x, float y, float rawX, float rawY, int state,
                             boolean enabled, TouchPad pad, long now) {
        for (Module m : modules) if (m.itemBarTouchDown(id, x, y, rawX, rawY, state, enabled, pad, now)) return true;
        return false;
    }
    void itemBarTouchMove(int id, float x, float y, long now) { for (Module m : modules) m.itemBarTouchMove(id, x, y, now); }
    void itemBarTouchUp(int id, float x, float y, long now, boolean cancelled) {
        for (Module m : modules) m.itemBarTouchUp(id, x, y, now, cancelled);
    }
    long itemBarTouchButtons(long now) { long buttons = 0; for (Module m : modules) buttons |= m.itemBarTouchButtons(now); return buttons; }
    boolean itemBarTouchActive() { for (Module m : modules) if (m.itemBarTouchActive()) return true; return false; }
    void close() { for (Module m : modules) m.close(); }
    void foreground(boolean value) { for (Module m : modules) m.foreground(value); }
    String[] flags() {
        ArrayList<String> flags = new ArrayList<>();
        for (Module m : modules) java.util.Collections.addAll(flags, m.flags());
        return flags.toArray(new String[0]);
    }
    boolean replacesAutoZr() { for (Module m : modules) if (m.replacesAutoZr()) return true; return false; }
    int autoRunState() {
        for (Module m : modules) { int state = m.autoRunState(); if (state >= 0) return state; }
        return -1;
    }
    boolean toggleAutoRun() {
        for (Module m : modules) if (m.toggleAutoRun()) return true;
        return false;
    }
    long stickButtons(boolean active, int state, boolean stick, float x, float y, long manual) {
        long out = 0;
        for (Module m : modules) out |= m.stickButtons(active, state, stick, x, y, manual);
        return out;
    }
    long runButtons(boolean active, int state, boolean stick, float x, float y, long manual) {
        long out = 0;
        for (Module m : modules) out |= m.runButtons(active, state, stick, x, y, manual);
        return out;
    }
    void rumble(float left, float right) { for (Module m : modules) m.rumble(left, right); }
    boolean onGameState(Controls controls, int state) {
        boolean changed = false;
        for (Module m : modules) changed |= m.onGameState(controls, state);
        return changed;
    }
    File controlImage(Controls.Ctl control) {
        for (Module m : modules) { File f = m.controlImage(control); if (f != null) return f; }
        return null;
    }
    Bitmap controlIcon(Controls.Ctl control) {
        for (Module m : modules) { Bitmap b = m.controlIcon(control); if (b != null) return b; }
        return null;
    }
    boolean rideVisible(int state, boolean editing) {
        for (Module m : modules) if (m.rideVisible(state, editing)) return true;
        return false;
    }
    long rideButtons(boolean held, int state) {
        long buttons = 0;
        for (Module m : modules) buttons |= m.rideButtons(held, state);
        return buttons;
    }
    boolean screenGestureAEnabled(int state) {
        for (Module m : modules) if (!m.screenGestureAEnabled(state)) return false;
        return true;
    }
    long interactionButtons(long buttons, int state, long now) {
        for (Module m : modules) buttons = m.interactionButtons(buttons, state, now);
        return buttons;
    }
    long controlButtons(Controls.Ctl control, int state, long buttons) {
        for (Module m : modules) buttons = m.controlButtons(control, state, buttons);
        return buttons;
    }
    boolean wirebugControlsEnabled() { for (Module m : modules) if (m.wirebugControlsEnabled()) return true; return false; }
    Bitmap branchIcon(Controls.Ctl owner, int branch) {
        for (Module m : modules) { Bitmap b = m.branchIcon(owner, branch); if (b != null) return b; }
        return null;
    }
    private long[] bindings(boolean keys) {
        int size = 0;
        for (Module m : modules) size += (keys ? m.keyCombos() : m.padCombos()).length;
        long[] result = new long[size];
        int n = 0;
        for (Module m : modules) {
            long[] part = keys ? m.keyCombos() : m.padCombos();
            System.arraycopy(part, 0, result, n, part.length); n += part.length;
        }
        return result;
    }
    long[] padCombos() { return bindings(false); }
    long[] keyCombos() { return bindings(true); }
    boolean controlsVisible() { for (Module m : modules) if (!m.controlsVisible()) return false; return true; }
    boolean standaloneCombosVisible() { for (Module m : modules) if (!m.standaloneCombosVisible()) return false; return true; }
    boolean actionWheelsEnabled() { for (Module m : modules) if (m.actionWheelsEnabled()) return true; return false; }
    boolean wheelGlowEnabled() { for (Module m : modules) if (m.wheelGlowEnabled()) return true; return false; }
    int wheelGlowStyle() { for (Module m : modules) if (m.wheelGlowEnabled()) return m.wheelGlowStyle(); return 0; }
    void wheelOpened(int wheel, long now) { for (Module m : modules) m.wheelOpened(wheel, now); }
    void wheelReleased(int wheel, long now) { for (Module m : modules) m.wheelReleased(wheel, now); }
    void wheelUsed(int wheel, long now) { for (Module m : modules) m.wheelUsed(wheel, now); }
    boolean wheelOpen(int wheel, long now) { for (Module m : modules) if (m.wheelOpen(wheel, now)) return true; return false; }
    long nextWheelExpiry(long now) {
        long expiry = Long.MAX_VALUE;
        for (Module m : modules) expiry = Math.min(expiry, m.nextWheelExpiry(now));
        return expiry;
    }
    boolean hudAdjustmentAvailable() { for (Module m : modules) if (m.hudAdjustmentAvailable()) return true; return false; }
    boolean shaderWarmupAvailable() { for (Module m : modules) if (m.shaderWarmupAvailable()) return true; return false; }
    boolean hudAdjustmentEditing() { for (Module m : modules) if (m.hudAdjustmentEditing()) return true; return false; }
    void hudAdjustmentEditing(boolean active) { for (Module m : modules) m.hudAdjustmentEditing(active); }
    void resetHudLayout(float[][] positions) { for (Module m : modules) m.resetHudLayout(positions); }
}
