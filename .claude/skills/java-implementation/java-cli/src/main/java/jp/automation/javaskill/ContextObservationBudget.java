package jp.automation.javaskill;

import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;

import static jp.automation.javaskill.JsonValues.obj;

/** Counts attempted evidence records; path groups are not inferred Maven/Gradle modules. */
final class ContextObservationBudget {
    private static final int MAX_REPORTED_GROUPS = 20;
    private final int limit;
    private long seen;
    private int retained;
    private final Map<String, Long> omitted = new TreeMap<>();

    ContextObservationBudget(int limit) {
        if (limit < 0) throw new IllegalArgumentException("negative evidence limit");
        this.limit = limit;
    }

    boolean admit(String path) {
        seen++;
        if (retained < limit) {
            retained++;
            return true;
        }
        int slash = path.indexOf('/');
        String group = slash < 0 ? "." : path.substring(0, slash);
        omitted.merge(group, 1L, Long::sum);
        return false;
    }

    boolean truncated() { return seen > retained; }

    Map<String, Object> summary() {
        var groups = omitted.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue)
                        .reversed().thenComparing(Map.Entry::getKey))
                .limit(MAX_REPORTED_GROUPS).toList();
        long listed = groups.stream().mapToLong(Map.Entry::getValue).sum();
        return obj("observation_limit", limit, "hints_seen", seen, "hints_retained", retained,
                "hints_omitted", seen - retained,
                "omitted_scope_groups", groups.stream()
                        .map(entry -> obj("path_group", entry.getKey(), "omitted_hints", entry.getValue())).toList(),
                "other_omitted_hints", seen - retained - listed,
                "scope_note", "Counts are attempted observations, not unique facts or complete file coverage; path groups are not modules. Inspect actual modules and shared root configuration separately.");
    }
}
