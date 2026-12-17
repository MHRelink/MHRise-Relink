package io.github.iamwilmar.mhriseport;

// SettingsMenu appends these to its existing mutually exclusive selector, not a second cap.
final class RiseHighFpsModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"fps_90", "fps_120"}; }
}
