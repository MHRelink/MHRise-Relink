package io.github.iamwilmar.mhriseport;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class QuestPacksImportTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("quest-pack-import-");
        try {
            Path ok = dir.resolve("ok.json");
            if (QuestPacks.copyLimited(new ByteArrayInputStream(new byte[] {1, 2, 3}), ok.toFile(), 3) != 3 ||
                    Files.size(ok) != 3) throw new AssertionError("bounded copy keeps in-limit input");
            Path tooLarge = dir.resolve("large.json");
            try {
                QuestPacks.copyLimited(new ByteArrayInputStream(new byte[] {1, 2, 3}), tooLarge.toFile(), 2);
                throw new AssertionError("bounded copy accepted over-limit input");
            } catch (IOException expected) {
                if (Files.exists(tooLarge)) throw new AssertionError("failed copy left a partial file");
            }
            System.out.println("QuestPacksImportTest OK");
        } finally {
            Files.deleteIfExists(dir.resolve("ok.json"));
            Files.deleteIfExists(dir.resolve("large.json"));
            Files.deleteIfExists(dir);
        }
    }
}
