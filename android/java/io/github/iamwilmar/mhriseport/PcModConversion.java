package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

// Optional PC resource conversion entry point. The base importer keeps working when its implementation is removed.
final class PcModConversion {
    private static final String IMPLEMENTATION = "io.github.iamwilmar.mhriseport.PcModConversionModule";
    private static final Pattern PC_RESOURCE = Pattern.compile("(?i)(?:^|/)natives/stm/.+");

    static final class Result {
        final Map<String, File> files;
        final String description;
        final String leftOutReport;

        Result(Map<String, File> files, String description, String leftOutReport) {
            this.files = files;
            this.description = description;
            this.leftOutReport = leftOutReport;
        }
    }

    static final class Unknown extends IOException {
        Unknown() { super("can't tell whether this .pak is for PC or Switch"); }
    }

    private PcModConversion() {}

    static Result convert(Map<String, File> files, List<File> pcPaks, File data, File work, File staged)
            throws IOException {
        Class<?> type;
        try {
            type = Class.forName(IMPLEMENTATION, false, PcModConversion.class.getClassLoader());
        } catch (ClassNotFoundException removed) {
            if (!pcPaks.isEmpty() || files.keySet().stream().anyMatch(path -> PC_RESOURCE.matcher(path.replace('\\', '/')).find()))
                throw new IOException("PC MOD conversion module is missing");
            return new Result(files, null, null);
        }
        try {
            Method method = type.getDeclaredMethod("convert", Map.class, List.class, File.class, File.class, File.class);
            method.setAccessible(true);
            return (Result) method.invoke(null, files, pcPaks, data, work, staged);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new IOException("PC MOD conversion failed", cause);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IOException("PC MOD conversion module could not start", e);
        }
    }
}
