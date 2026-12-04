package io.github.iamwilmar.mhriseport;

import java.util.Arrays;

public final class RiseControllerBindingsDataTest {
    public static void main(String[] args) {
        RiseControllerBindingsData data = new RiseControllerBindingsData();
        data.output[0] = 1; data.setPad(0, 1);
        data.output[1] = 4; data.setPad(1, 1 | 512);
        if (!Arrays.equals(data.padPairs(), new long[]{513, 4, 1, 1})) throw new AssertionError("multi-button first");
        data.output[2] = 8; data.setPad(2, 1); data.setKey(2, 96);
        if (data.pad[0] != 0) throw new AssertionError("duplicate physical trigger");
        data.setKey(1, 96);
        if (data.key[2] != 0 || !Arrays.equals(data.keyPairs(), new long[]{96, 4})) throw new AssertionError("unique key trigger");
        if (RiseControllerBindingsData.valid(1L << 24, 0, 0)
                || RiseControllerBindingsData.valid(1, 1L << 16, 0)
                || RiseControllerBindingsData.valid(1, 0, -1)) throw new AssertionError("mask validation");
        data.clear();
        if (data.padPairs().length != 0 || data.keyPairs().length != 0) throw new AssertionError("clear");
        System.out.println("Independent controller bindings: OK");
    }
}
