package io.github.iamwilmar.mhriseport;

public final class RiseSceneLayoutStateTest {
    public static void main(String[] args) {
        if (RiseSceneLayoutState.scene(32 | 2, -1) != 0) throw new AssertionError("village");
        if (RiseSceneLayoutState.scene(2 | 4, 0) != 1) throw new AssertionError("quest");
        if (RiseSceneLayoutState.scene(1, 1) != 1) throw new AssertionError("menu preserves scene");
        if (RiseSceneLayoutState.scene(64 | 1, 0) != 0) throw new AssertionError("loading preserves scene");
        if (RiseSceneLayoutState.scene(0, -1) != -1) throw new AssertionError("unknown stays unknown");
        System.out.println("Scene layout state: OK");
    }
}
