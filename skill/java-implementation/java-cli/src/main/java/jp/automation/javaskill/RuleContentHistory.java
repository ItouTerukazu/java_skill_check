package jp.automation.javaskill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Rule-body drift detection. It does not authenticate Git revisions or reviewers. */
public final class RuleContentHistory {
    private final KnowledgeRepository repository;
    private static final String ALGORITHM = "sha256-utf16-framed-v1";

    public RuleContentHistory(KnowledgeRepository repository) {
        this.repository = java.util.Objects.requireNonNull(repository);
    }

    public static String fingerprint(Map<String, Object> descriptor, Map<String, Object> rule) {
        Map<String, Object> body = new LinkedHashMap<>(rule);
        body.remove("version"); // Catalog-wide version is checked independently.
        return digest(obj("module_id", descriptor.get("id"), "layer", descriptor.get("layer"),
                "activation", descriptor.get("activation"), "rule", body));
    }

    static String digest(Object value) {
        StringBuilder framed = new StringBuilder();
        frame(value, framed, 0);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(framed.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("required SHA-256 unavailable", e);
        }
    }

    private static void frame(Object value, StringBuilder out, int depth) {
        require(depth <= 64, "rule content nesting exceeds limit");
        if (value == null) out.append('n');
        else if (value instanceof Boolean b) out.append(b ? 't' : 'f');
        else if (value instanceof String s) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (Character.isHighSurrogate(c)) {
                    require(i + 1 < s.length() && Character.isLowSurrogate(s.charAt(++i)), "unpaired surrogate");
                } else require(!Character.isLowSurrogate(c), "unpaired surrogate");
            }
            out.append('s').append(s.length()).append(':').append(s);
        } else if (value instanceof List<?> values) {
            out.append('a').append(values.size()).append(':');
            for (Object item : values) frame(item, out, depth + 1);
        } else if (value instanceof Map<?, ?>) {
            var object = map(value);
            var keys = object.keySet().stream().sorted().toList();
            out.append('o').append(keys.size()).append(':');
            for (String key : keys) {
                frame(key, out, depth + 1);
                frame(object.get(key), out, depth + 1);
            }
        } else throw invalid("unsupported rule content value; extend fingerprint contract explicitly");
    }

    public Map<String, Object> validate(Map<String, String> actual) throws IOException {
        var manifest = repository.manifest();
        require("rule-content-history.json".equals(manifest.get("rule_content_file")), "invalid rule content history pointer");
        var history = map(repository.reference("rule-content-history.json"));
        keys(history, "schema_version", "version", "algorithm", "baseline", "transitions");
        require(number(history.get("schema_version")) == 2 && ALGORITHM.equals(history.get("algorithm")),
                "unsupported rule content history contract");
        String current = str(manifest.get("version"));
        require(current.equals(history.get("version")), "rule content history version drift");
        var baseline = map(history.get("baseline"));
        keys(baseline, "version", "source_revision", "reason", "fingerprints");
        String previous = metadata(baseline);
        Map<String, String> live = new LinkedHashMap<>();
        for (var entry : map(baseline.get("fingerprints")).entrySet()) {
            live.put(ruleId(entry.getKey()), hash(entry.getValue()));
        }
        require(!live.isEmpty(), "empty rule content baseline");
        Set<String> ever = new HashSet<>(live.keySet());
        int changed = 0, added = 0, retired = 0;
        List<Object> steps = list(history.get("transitions"));
        var versions = new NumericVersionComparator();
        for (Object raw : steps) {
            var step = map(raw);
            keys(step, "version", "source_revision", "reason", "changes");
            String version = metadata(step);
            require(versions.compare(version, previous).orElse(0) > 0, "rule content versions must increase");
            Set<String> seen = new HashSet<>();
            for (Object item : list(step.get("changes"))) {
                var change = map(item);
                keys(change, "id", "before_sha256", "after_sha256", "reason");
                String id = ruleId(change.get("id"));
                str(change.get("reason"));
                require(seen.add(id), "duplicate body change: " + id);
                String before = change.get("before_sha256") == null ? null : hash(change.get("before_sha256"));
                String after = change.get("after_sha256") == null ? null : hash(change.get("after_sha256"));
                require(!java.util.Objects.equals(before, after), "empty body change: " + id);
                require(java.util.Objects.equals(before, live.get(id)), "body change predecessor mismatch: " + id);
                if (before == null) {
                    require(ever.add(id), "body history ID reused: " + id);
                    added++;
                } else if (after == null) retired++;
                else changed++;
                if (after == null) live.remove(id);
                else live.put(id, after);
            }
            previous = version;
        }
        require(previous.equals(current), "body history does not reach current ontology version");
        require(live.keySet().equals(actual.keySet()), "body history rule ID coverage mismatch");
        for (var entry : live.entrySet()) {
            require(entry.getValue().equals(actual.get(entry.getKey())), "unrecorded rule body change: " + entry.getKey());
        }
        return obj("live_fingerprints", live.size(), "changed", changed, "added", added, "retired", retired,
                "transitions", steps.size(), "scope", "content fingerprints only; historical revisions and change reasons are not authenticated");
    }

    private static String metadata(Map<String, Object> row) {
        String version = str(row.get("version"));
        require(version.matches("[0-9]+\\.[0-9]+\\.[0-9]+"), "invalid body history version");
        require(str(row.get("source_revision")).matches("[0-9a-f]{40}"), "invalid body history revision");
        str(row.get("reason"));
        return version;
    }

    private static String ruleId(Object raw) {
        String id = str(raw);
        require(id.matches("[A-Z][A-Z0-9]*-\\d{2,}"), "invalid body history rule ID");
        return id;
    }

    private static String hash(Object raw) {
        String hash = str(raw);
        require(hash.matches("[0-9a-f]{64}"), "invalid body SHA-256");
        return hash;
    }
}
