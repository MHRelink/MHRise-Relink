package io.github.iamwilmar.mhriseport;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

// The Steam-only schema patch is optional; a build without it keeps the previous save conversion behavior.
final class SteamSaveDefaultsBridge {
    private static final String IMPLEMENTATION = "io.github.iamwilmar.mhriseport.SteamSaveDefaults";
    private static volatile Boolean available;

    private SteamSaveDefaultsBridge() {}

    static boolean available() {
        Boolean cached = available;
        if (cached != null) return cached;
        try {
            Class.forName(IMPLEMENTATION, false, SteamSaveDefaultsBridge.class.getClassLoader());
            available = true;
        } catch (ClassNotFoundException removed) {
            available = false;
        }
        return available;
    }

    @SuppressWarnings("unchecked")
    static List<SaveData.Root> add(List<SaveData.Root> roots) throws IOException {
        if (!available()) return roots;
        try {
            Class<?> type = Class.forName(IMPLEMENTATION, false, SteamSaveDefaultsBridge.class.getClassLoader());
            Method method = type.getDeclaredMethod("add", List.class);
            method.setAccessible(true);
            return (List<SaveData.Root>) method.invoke(null, roots);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new IOException("Steam save defaults failed", cause);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IOException("Steam save defaults module could not start", e);
        }
    }
}
