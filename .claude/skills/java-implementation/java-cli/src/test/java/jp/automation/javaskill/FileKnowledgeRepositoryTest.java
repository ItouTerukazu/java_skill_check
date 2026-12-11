package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.obj;

/** Dependency-free test of filesystem boundaries and lazy loading. */
public final class FileKnowledgeRepositoryTest {
    private static int count;
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        count++;
    }
    private static void rejects(Checked action, String message) throws Exception {
        try { action.run(); }
        catch (IllegalArgumentException | IOException expected) { count++; return; }
        throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("java-knowledge-test-");
        try {
            Files.createDirectories(root.resolve("modules"));
            for (String path : List.of("ontology.json", "evidence-sources.json", "modules/one.json", "modules/unlisted.json")) {
                Files.writeString(root.resolve(path), "fixture");
            }
            var calls = new ArrayList<Path>();
            Map<String, Object> manifest = obj("modules", List.of(obj("path", "modules/one.json")));
            JsonInput input = (path, maximum) -> {
                calls.add(path);
                if (maximum <= 0) throw new AssertionError("input must be bounded");
                return path.getFileName().toString().equals("ontology.json") ? manifest : obj("id", "fixture");
            };
            var repository = new FileKnowledgeRepository(root, input);
            check(calls.size() == 1, "only manifest read at startup");
            check(repository.descriptors().size() == 1, "indexed descriptor");
            check(repository.module("modules/one.json").get("id").equals("fixture"), "module read");
            check(calls.size() == 2, "module loaded lazily");
            check(repository.reference("evidence-sources.json") instanceof Map<?, ?>, "reference read");
            rejects(() -> repository.module("modules/unlisted.json"), "unindexed module rejected");
            rejects(() -> repository.reference("../outside.json"), "traversal rejected");
            rejects(() -> repository.reference(root.resolve("ontology.json").toString()), "absolute path rejected");
            rejects(() -> repository.reference("modules/one.json"), "nested reference rejected");
            rejects(() -> repository.reference("missing.json"), "missing file rejected");
            rejects(() -> new FileKnowledgeRepository(root, (p, m) -> obj("modules", List.of(obj("path", "../outside.json")))), "invalid descriptor rejected");
            rejects(() -> new FileKnowledgeRepository(root, (p, m) -> obj("modules", List.of(obj("path", "modules/one.json"), obj("path", "modules/one.json")))), "duplicate path rejected");
            boolean symlinks = true;
            try { Files.createSymbolicLink(root.resolve("linked.json"), root.resolve("ontology.json")); }
            catch (IOException | UnsupportedOperationException | SecurityException unavailable) { symlinks = false; }
            if (symlinks) rejects(() -> repository.reference("linked.json"), "symbolic link rejected");
            else System.out.println("symlink test skipped: unavailable");
            System.out.println("FileKnowledgeRepositoryTest passed=" + count);
        } finally {
            try (var files = Files.walk(root)) {
                for (Path p : files.sorted((a,b) -> b.getNameCount()-a.getNameCount()).toList()) Files.deleteIfExists(p);
            }
        }
    }
}
