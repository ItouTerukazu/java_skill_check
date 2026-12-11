package jp.automation.javaskill;

import java.util.List;

/** Immutable observation of a candidate project file; not proof of runtime use. */
public record ProjectSource(String relativePath, List<String> lines) {
    public ProjectSource {
        lines = List.copyOf(lines);
    }
}
