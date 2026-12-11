package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static jp.automation.javaskill.JsonValues.*;

/** Regression tests for byte-bounded JSON file reads. */
public final class LocalJsonInputTest {
    private static int count;
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("unexpected input result");
        count++;
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static void rejects(Checked action) throws Exception {
        try { action.run(); }
        catch (IllegalArgumentException | IOException expected) { count++; return; }
        throw new AssertionError("invalid input accepted");
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("java-skill-input-");
        try {
            var reader = new LocalJsonInput(); Path file = root.resolve("data.json");
            Files.writeString(file, "{\"ok\":true}");
            int bytes = Math.toIntExact(Files.size(file));
            check(Boolean.TRUE.equals(map(reader.read(file, bytes)).get("ok")));
            rejects(() -> reader.read(file, bytes - 1));
            rejects(() -> reader.read(file, 0));
            rejects(() -> reader.read(file, Integer.MAX_VALUE));
            rejects(() -> reader.read(root, 64));
            rejects(() -> reader.read(root.resolve("missing.json"), 64));
            Files.write(file, new byte[]{(byte) 0xc3, (byte) 0x28});
            rejects(() -> reader.read(file, 64));
            Files.writeString(file, "{\"a\":1,\"a\":2}");
            rejects(() -> reader.read(file, 64));
            Files.writeString(file, "\"日本語\"");
            int utf8Bytes = Math.toIntExact(Files.size(file));
            check("日本語".equals(reader.read(file, utf8Bytes)));
            rejects(() -> reader.read(file, utf8Bytes - 1));
            Path link = root.resolve("link.json"); boolean symlink = true;
            try { Files.createSymbolicLink(link, file); }
            catch (IOException | UnsupportedOperationException | SecurityException unavailable) { symlink = false; }
            if (symlink) rejects(() -> reader.read(link, 64));
            else System.out.println("symlink check skipped: unavailable");
        } finally {
            try (var files = Files.walk(root)) { for (Path file : files.sorted((a,b) -> b.getNameCount() - a.getNameCount()).toList()) Files.deleteIfExists(file); }
        }
        System.out.println("LocalJsonInputTest passed=" + count);
    }
}
