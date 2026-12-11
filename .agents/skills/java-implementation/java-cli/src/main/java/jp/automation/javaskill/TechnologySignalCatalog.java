package jp.automation.javaskill;

import java.util.Map;
import java.util.regex.Pattern;

/** Strategy port for recognizing technology *signals*, never automatic adoption. */
public interface TechnologySignalCatalog {
    Map<String, Pattern> hints();
    /** Exact group:artifact patterns; wrapper versions must not become underlying technology versions. */
    Map<String, Pattern> lockHints();
}
