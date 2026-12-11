package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.obj;

/** Injectable snapshot of the CLI's *own* JVM, never the target project's JVM. */
@FunctionalInterface
public interface RuntimeEnvironment {
    Map<String, Object> describe();

    static RuntimeEnvironment system() {
        return () -> {
            String home = System.getProperty("java.home");
            String suffix = System.getProperty("os.name").toLowerCase().contains("win") ? ".exe" : "";
            Path java = Path.of(home, "bin", "java" + suffix);
            Path javac = Path.of(home, "bin", "javac" + suffix);
            return obj("vendor", System.getProperty("java.vendor"),
                    "runtime_version", System.getProperty("java.runtime.version"),
                    "java_version", System.getProperty("java.version"),
                    "java_home", home, "java_path", java.toString(),
                    "javac_path", javac.toString(), "javac_exists", Files.isRegularFile(javac),
                    "os", System.getProperty("os.name"), "arch", System.getProperty("os.arch"),
                    "environment_java_home", System.getenv("JAVA_HOME"));
        };
    }
}
