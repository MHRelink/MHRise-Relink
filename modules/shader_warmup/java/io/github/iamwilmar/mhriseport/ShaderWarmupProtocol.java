package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** File protocol shared by the shader warm-up settings surface and native runtime. */
final class ShaderWarmupProtocol {
    private static final Pattern RUN_ID = Pattern.compile("[0-9]+-[0-9]+");
    private ShaderWarmupProtocol() {}

    static Map<String, String> readStatus(File file) throws IOException {
        if (!file.isFile() || file.length() > 16 * 1024) return null;
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            int equals = line.indexOf('=');
            if (equals > 0) values.put(line.substring(0, equals), line.substring(equals + 1));
        }
        return "1".equals(values.get("version")) ? values : null;
    }

    static String control(String runId, String command) {
        if (runId == null || !RUN_ID.matcher(runId).matches() ||
                !("pause".equals(command) || "continue".equals(command) || "skip".equals(command)))
            throw new IllegalArgumentException("invalid warm-up command");
        return "version=1\nrun_id=" + runId + "\ncommand=" + command + "\n";
    }
}
