package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Path;

/** Port for reading JSON documents; replaceable by a deterministic fake in tests. */
@FunctionalInterface
public interface JsonInput {
    Object read(Path file, int maximumBytes) throws IOException;
}
