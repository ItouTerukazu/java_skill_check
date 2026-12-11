package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Read-only, manifest-indexed filesystem adapter. Modules are read on demand. */
public final class FileKnowledgeRepository implements KnowledgeRepository {
    private static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    private final Path root;
    private final JsonInput input;
    private final Map<String, Object> manifest;
    private final List<Map<String, Object>> descriptors;
    private final Set<String> modulePaths;

    public FileKnowledgeRepository(Path knowledgeRoot, JsonInput input) throws IOException {
        this.input = Objects.requireNonNull(input);
        this.root = Objects.requireNonNull(knowledgeRoot).toRealPath();
        require(Files.isDirectory(root), "knowledge root must be a directory");
        this.manifest = map(read("ontology.json"));
        var entries = new ArrayList<Map<String, Object>>();
        var paths = new HashSet<String>();
        for (Object raw : list(manifest.get("modules"))) {
            var descriptor = map(raw);
            String path = str(descriptor.get("path"));
            require(path.matches("modules/[A-Za-z0-9_-]+\\.json"), "invalid module path: " + path);
            require(paths.add(path), "duplicate module path: " + path);
            entries.add(descriptor);
        }
        this.descriptors = List.copyOf(entries);
        this.modulePaths = Set.copyOf(paths);
    }

    @Override public Map<String, Object> manifest() { return manifest; }
    @Override public List<Map<String, Object>> descriptors() { return descriptors; }

    @Override public Map<String, Object> module(String path) throws IOException {
        require(modulePaths.contains(path), "module not indexed by manifest: " + path);
        return map(read(path));
    }

    @Override public Object reference(String path) throws IOException {
        require(path != null && path.matches("[A-Za-z0-9_.-]+\\.json"), "invalid reference path");
        return read(path);
    }

    private Object read(String relative) throws IOException {
        Path current = root;
        for (Path component : Path.of(relative)) {
            current = current.resolve(component);
            require(!Files.isSymbolicLink(current), "symbolic link in knowledge path: " + relative);
        }
        require(current.normalize().startsWith(root) && Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS),
                "knowledge file missing or outside root: " + relative);
        require(current.toRealPath().startsWith(root), "knowledge path escapes root: " + relative);
        return input.read(current, MAX_JSON_BYTES);
    }
}
