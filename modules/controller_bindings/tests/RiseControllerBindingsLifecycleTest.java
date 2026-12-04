package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Field;
import java.util.Arrays;

public final class RiseControllerBindingsLifecycleTest {
    public static void main(String[] args) throws Exception {
        RiseControllerBindingsModule module = new RiseControllerBindingsModule();
        Field field = RiseControllerBindingsModule.class.getDeclaredField("data");
        field.setAccessible(true);
        RiseControllerBindingsData data = (RiseControllerBindingsData) field.get(module);
        data.output[0] = Controls.ZR | Controls.A;
        data.setPad(0, Controls.L | Controls.R);
        data.setKey(0, 96);
        module.reset();
        module.foreground(false);
        if (!Arrays.equals(module.padCombos(), new long[]{Controls.L | Controls.R, Controls.ZR | Controls.A})
                || !Arrays.equals(module.keyCombos(), new long[]{96, Controls.ZR | Controls.A}))
            throw new AssertionError("releasing touches must keep independent physical bindings");
        System.out.println("Controller binding lifecycle: OK");
    }
}
