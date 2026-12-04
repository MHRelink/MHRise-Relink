package io.github.iamwilmar.mhriseport;

import java.util.Arrays;

/** Storage and ordering for independent physical-controller bindings. No touch-button slots are reused. */
final class RiseControllerBindingsData {
    static final int SLOTS = 16;
    static final long OUTPUT_MASK = (1L << 24) - 1, TRIGGER_MASK = (1L << 16) - 1;
    final long[] output = new long[SLOTS], pad = new long[SLOTS];
    final int[] key = new int[SLOTS];

    static boolean valid(long output, long pad, int key) {
        return output >= 0 && (output & ~OUTPUT_MASK) == 0 && pad >= 0 && (pad & ~TRIGGER_MASK) == 0
                && key >= 0 && key <= 65535;
    }

    void clear() { Arrays.fill(output, 0); Arrays.fill(pad, 0); Arrays.fill(key, 0); }

    void setPad(int slot, long mask) {
        for (int i = 0; i < SLOTS; i++) if (i != slot && pad[i] == mask && mask != 0) pad[i] = 0;
        pad[slot] = mask;
    }

    void setKey(int slot, int code) {
        for (int i = 0; i < SLOTS; i++) if (i != slot && key[i] == code && code != 0) key[i] = 0;
        key[slot] = code;
    }

    long[] padPairs() {
        long[] pairs = new long[SLOTS * 2];
        int n = 0;
        // A multi-button trigger consumes its component buttons before the single-button triggers.
        for (int bits = 16; bits >= 1; bits--)
            for (int i = 0; i < SLOTS; i++)
                if (output[i] != 0 && Long.bitCount(pad[i]) == bits) {
                    pairs[n++] = pad[i];
                    pairs[n++] = output[i];
                }
        return Arrays.copyOf(pairs, n);
    }

    long[] keyPairs() {
        long[] pairs = new long[SLOTS * 2];
        int n = 0;
        for (int i = 0; i < SLOTS; i++) if (output[i] != 0 && key[i] != 0) {
            pairs[n++] = key[i];
            pairs[n++] = output[i];
        }
        return Arrays.copyOf(pairs, n);
    }
}
