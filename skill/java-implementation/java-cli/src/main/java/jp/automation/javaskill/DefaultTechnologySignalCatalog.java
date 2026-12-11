package jp.automation.javaskill;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Default evidence signatures; add new signals without editing the detector. */
public final class DefaultTechnologySignalCatalog implements TechnologySignalCatalog {
    private final Map<String, Pattern> signals;
    private final Map<String, Pattern> lockSignals;

    public DefaultTechnologySignalCatalog() {
        Map<String, Pattern> patterns = new LinkedHashMap<>();
        patterns.put("spring-framework", Pattern.compile("org\\.springframework|spring-context|spring-beans"));
        patterns.put("spring-boot", Pattern.compile("spring-boot|org\\.springframework\\.boot"));
        patterns.put("spring-security", Pattern.compile("spring-security|org\\.springframework\\.security"));
        patterns.put("spring-data-jpa", Pattern.compile("spring-data-jpa|spring-boot-starter-data-jpa|org\\.springframework\\.data\\.jpa"));
        patterns.put("spring-kafka", Pattern.compile("spring-kafka|org\\.springframework\\.kafka"));
        patterns.put("kafka", Pattern.compile("org\\.apache\\.kafka|kafka-clients|spring-kafka"));
        patterns.put("rabbitmq", Pattern.compile("com\\.rabbitmq|spring-amqp|rabbitmq-client"));
        patterns.put("mysql", Pattern.compile("com\\.mysql|mysql-connector-j|jdbc:mysql"));
        patterns.put("hibernate-orm", Pattern.compile("org\\.hibernate|hibernate-core"));
        patterns.put("quarkus", Pattern.compile("io\\.quarkus|quarkus-[a-z]"));
        patterns.put("micronaut", Pattern.compile("io\\.micronaut|micronaut-[a-z]"));
        patterns.put("jakarta-persistence", Pattern.compile("jakarta\\.persistence|jakarta.persistence-api"));
        patterns.put("resilience4j", Pattern.compile("io\\.github\\.resilience4j|resilience4j-[a-z]"));
        patterns.put("testcontainers", Pattern.compile("org\\.testcontainers|testcontainers-[a-z]"));
        patterns.put("archunit", Pattern.compile("com\\.tngtech\\.archunit|archunit"));
        patterns.put("jspecify", Pattern.compile("org\\.jspecify|jspecify"));
        patterns.put("mapstruct", Pattern.compile("org\\.mapstruct|mapstruct"));
        patterns.put("caffeine", Pattern.compile("com\\.github\\.benmanes\\.caffeine|caffeine"));
        patterns.put("opa", Pattern.compile("openpolicyagent|opa\\.url|opa-client"));
        patterns.put("jooq", Pattern.compile("org\\.jooq|jooq"));
        patterns.put("picocli", Pattern.compile("info\\.picocli|picocli"));
        patterns.put("opentelemetry", Pattern.compile("io\\.opentelemetry|opentelemetry"));
        patterns.put("spring-batch", Pattern.compile("spring-batch|org\\.springframework\\.batch"));
        patterns.put("spring-modulith", Pattern.compile("spring-modulith|org\\.springframework\\.modulith"));
        patterns.put("graalvm-native-image", Pattern.compile("org\\.graalvm\\.buildtools\\.native|native-maven-plugin|native-image"));
        patterns.put("openrewrite", Pattern.compile("org\\.openrewrite|rewrite-maven-plugin|rewrite-gradle-plugin"));
        signals = Map.copyOf(patterns);

        // Lockfile versions belong to the artifact's own family, not technologies
        // mentioned by a wrapper, integration, validator or transitive dependency.
        Map<String, Pattern> locks = new LinkedHashMap<>();
        lock(locks, "spring-framework", "org.springframework", "spring-[a-z0-9.-]+");
        lock(locks, "spring-boot", "org.springframework.boot", "spring-boot(?:-[a-z0-9.-]+)?");
        lock(locks, "spring-security", "org.springframework.security", "spring-security-[a-z0-9.-]+");
        lock(locks, "spring-data-jpa", "org.springframework.data", "spring-data-jpa");
        lock(locks, "spring-kafka", "org.springframework.kafka", "spring-kafka(?:-test)?");
        lock(locks, "kafka", "org.apache.kafka", "[a-z0-9.-]+");
        lock(locks, "rabbitmq", "com.rabbitmq", "amqp-client");
        lock(locks, "mysql", "com.mysql", "mysql-connector-j");
        lock(locks, "hibernate-orm", "org.hibernate.orm", "hibernate-[a-z0-9.-]+");
        lock(locks, "quarkus", "io.quarkus", "quarkus-[a-z0-9.-]+");
        lock(locks, "micronaut", "io.micronaut", "micronaut-[a-z0-9.-]+");
        lock(locks, "jakarta-persistence", "jakarta.persistence", "jakarta[.]persistence-api");
        lock(locks, "resilience4j", "io.github.resilience4j", "resilience4j-[a-z0-9.-]+");
        lock(locks, "testcontainers", "org.testcontainers", "[a-z0-9.-]+");
        lock(locks, "archunit", "com.tngtech.archunit", "archunit(?:-[a-z0-9.-]+)?");
        lock(locks, "jspecify", "org.jspecify", "jspecify");
        lock(locks, "mapstruct", "org.mapstruct", "mapstruct(?:-processor)?");
        lock(locks, "caffeine", "com.github.ben-manes.caffeine", "caffeine");
        lock(locks, "jooq", "org.jooq", "jooq(?:-[a-z0-9.-]+)?");
        lock(locks, "picocli", "info.picocli", "picocli(?:-codegen)?");
        lock(locks, "opentelemetry", "io.opentelemetry", "opentelemetry-[a-z0-9.-]+");
        lock(locks, "spring-batch", "org.springframework.batch", "spring-batch-[a-z0-9.-]+");
        lock(locks, "spring-modulith", "org.springframework.modulith", "spring-modulith-[a-z0-9.-]+");
        lock(locks, "openrewrite", "org.openrewrite", "rewrite-[a-z0-9.-]+");
        // Legacy coordinates still denote the same library family, not a new dependency.
        locks.put("mysql", Pattern.compile("(?:" + locks.get("mysql").pattern()
                + "|" + Pattern.quote("mysql:mysql-connector-java") + ")"));
        locks.put("hibernate-orm", Pattern.compile("(?:" + locks.get("hibernate-orm").pattern()
                + "|" + Pattern.quote("org.hibernate:hibernate-core") + ")"));
        lockSignals = Map.copyOf(locks);
    }

    private static void lock(Map<String, Pattern> patterns, String technology, String group, String artifact) {
        patterns.put(technology, Pattern.compile(Pattern.quote(group) + ":(?:" + artifact + ")"));
    }

    @Override
    public Map<String, Pattern> lockHints() {
        return lockSignals;
    }

    @Override
    public Map<String, Pattern> hints() {
        return signals;
    }
}
