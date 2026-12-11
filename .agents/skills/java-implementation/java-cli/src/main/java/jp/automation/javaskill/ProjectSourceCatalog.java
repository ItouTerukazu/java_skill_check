package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Port for non-executing project inspection. */
@FunctionalInterface
public interface ProjectSourceCatalog {
    List<ProjectSource> inspect(Path projectRoot) throws IOException;

    /** Coverage describes file discovery, independently of retained evidence hints. */
    record Scan(List<ProjectSource> sources, Map<String, Object> coverage) {
        public Scan {
            sources = List.copyOf(sources);
            coverage = Collections.unmodifiableMap(new LinkedHashMap<>(coverage));
        }
    }

    default Scan scan(Path projectRoot) throws IOException {
        List<ProjectSource> observed = inspect(projectRoot);
        return new Scan(observed, Map.of("diagnostics_available", false, "files_read", observed.size()));
    }
}
