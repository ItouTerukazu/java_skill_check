package jp.automation.javaskill;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Thin Java entry point. Dependencies are composed separately and tests invoke
 * {@link CliApplication} without calling System.exit or capturing global output.
 */
public final class Cli {
    private Cli() {}

    public static void main(String[] args) {
        int exitCode = run(List.of(args), System.out, System.err);
        if (exitCode != 0) System.exit(exitCode);
    }

    static int run(List<String> arguments, PrintStream stdout, PrintStream stderr) {
        try {
            List<String> args = new ArrayList<>(arguments);
            Path root = defaultKnowledgeRoot();
            if (!args.isEmpty() && args.get(0).equals("--knowledge-root")) {
                JsonValues.require(args.size() >= 2, "missing knowledge root path");
                root = Path.of(args.get(1)).toAbsolutePath().normalize();
                args.subList(0, 2).clear();
            }
            CliApplication.Result result = CliComposition.fileSystem(root).execute(args);
            writeJson(stdout, result.json());
            return result.exitCode();
        } catch (Exception exception) {
            writeJson(stderr, JsonValues.obj("error", String.valueOf(exception.getMessage()),
                    "type", exception.getClass().getSimpleName()));
            return 2;
        }
    }

    private static void writeJson(PrintStream stream, Object value) {
        // Machine-readable output is UTF-8 even when the console uses another charset.
        byte[] bytes = (Json.stringify(value) + "\n").getBytes(StandardCharsets.UTF_8);
        stream.write(bytes, 0, bytes.length);
        stream.flush();
    }

    static Path defaultKnowledgeRoot() {
        String configured = System.getenv("JAVA_SKILL_KNOWLEDGE");
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        return Path.of(System.getProperty("user.dir"), "references").toAbsolutePath().normalize();
    }
}
