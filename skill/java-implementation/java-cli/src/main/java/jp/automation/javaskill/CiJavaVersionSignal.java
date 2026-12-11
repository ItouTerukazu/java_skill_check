package jp.automation.javaskill;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Lexical workflow hints only. Never evaluates YAML, matrix expressions, or CI steps. */
final class CiJavaVersionSignal {
    private static final Pattern FIELD = Pattern.compile("^ *java-version *: *(.*)$");
    private static final Pattern LITERAL = Pattern.compile(
            "^(?:([0-9]+(?:\\.[0-9]+){0,3})|'([0-9]+(?:\\.[0-9]+){0,3})'|\"([0-9]+(?:\\.[0-9]+){0,3})\")(?: +#.*)?$");
    private static final Pattern MATRIX = Pattern.compile("^\\$\\{\\{ *matrix\\.[A-Za-z_][A-Za-z0-9_-]* *}}$");
    private static final Pattern BLOCK = Pattern.compile("^ *(?:- +)?[^:#]+: *[|>](?:[1-9][+-]?|[+-][1-9]?)? *(?:#.*)?$");

    record Hint(String method, String version) {}

    private CiJavaVersionSignal() {}

    static boolean supports(String path) {
        return path.startsWith(".github/workflows/") && (path.endsWith(".yml") || path.endsWith(".yaml"));
    }

    static Map<Integer, Hint> inspect(List<String> lines) {
        var result = new LinkedHashMap<Integer, Hint>();
        int blockIndent = -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || line.stripLeading().startsWith("#")) continue;
            int indent = 0;
            while (indent < line.length() && line.charAt(indent) == ' ') indent++;
            if (blockIndent >= 0 && indent > blockIndent) continue;
            blockIndent = -1;
            if (line.length() > 4096 || line.indexOf('\t') >= 0) continue;
            var field = FIELD.matcher(line);
            if (field.matches()) {
                String value = field.group(1).stripTrailing();
                var literal = LITERAL.matcher(value);
                if (literal.matches()) {
                    String version = literal.group(1) != null ? literal.group(1)
                            : literal.group(2) != null ? literal.group(2) : literal.group(3);
                    if (version.matches("1\\.[0-9]+")) version = version.substring(2);
                    result.put(i, new Hint("ci_java_version", version));
                } else {
                    // Do not store the expression or expand it. Even a literal matrix axis
                    // is not an effective version (include/exclude and overrides may apply).
                    String candidate = value;
                    int comment = candidate.indexOf(" #");
                    if (comment >= 0) candidate = candidate.substring(0, comment).stripTrailing();
                    if (candidate.length() >= 2 && ((candidate.startsWith("'") && candidate.endsWith("'"))
                            || (candidate.startsWith("\"") && candidate.endsWith("\"")))) {
                        candidate = candidate.substring(1, candidate.length() - 1);
                    }
                    result.put(i, new Hint(MATRIX.matcher(candidate).matches()
                            ? "ci_java_version_matrix_expression" : "ci_java_version_unresolved", null));
                }
            }
            // Ignore the contents of the common indented YAML block scalar forms.
            // This is not a general YAML parser; unsupported syntax stays unconfirmed.
            if (BLOCK.matcher(line).matches()) {
                blockIndent = line.stripLeading().startsWith("- ") ? indent + 2 : indent;
            }
        }
        return Map.copyOf(result);
    }
}
