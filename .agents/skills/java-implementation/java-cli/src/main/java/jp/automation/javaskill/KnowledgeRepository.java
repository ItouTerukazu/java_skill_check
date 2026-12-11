package jp.automation.javaskill;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Read-only port for a versioned ontology. Consumers depend on this abstraction,
 * not on file I/O, GitHub, classpath resources, or an execution environment.
 */
public interface KnowledgeRepository {
    Map<String, Object> manifest();
    List<Map<String, Object>> descriptors();
    Map<String, Object> module(String manifestRelativePath) throws IOException;
    Object reference(String manifestRelativePath) throws IOException;
}
