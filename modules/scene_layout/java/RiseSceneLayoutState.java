package io.github.iamwilmar.mhriseport;

/** Pure scene classification: menu and loading samples retain the last playable scene. */
final class RiseSceneLayoutState {
    static int scene(int state, int previous) {
        if ((state & 64) != 0) return previous;
        if ((state & 32) != 0) return 0;
        return (state & (2 | 4)) != 0 ? 1 : previous;
    }
}
