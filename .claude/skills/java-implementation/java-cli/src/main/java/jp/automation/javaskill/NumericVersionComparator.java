package jp.automation.javaskill;

import java.util.OptionalInt;
import java.util.regex.Pattern;

/**
 * Compares numeric Java/tool versions with up to four components. Versions
 * containing prerelease metadata are UNKNOWN rather than treated as stable.
 */
public final class NumericVersionComparator implements VersionComparator {
    private static final Pattern VERSION = Pattern.compile("[0-9]+(?:\\.[0-9]+){0,3}");

    @Override
    public OptionalInt compare(String actual, String required) {
        if (!VERSION.matcher(actual).matches() || !VERSION.matcher(required).matches()) {
            return OptionalInt.empty();
        }
        String[] left = actual.split("\\.");
        String[] right = required.split("\\.");
        try {
            for (int index = 0; index < 4; index++) {
                long a = index < left.length ? Long.parseLong(left[index]) : 0;
                long b = index < right.length ? Long.parseLong(right[index]) : 0;
                if (a != b) return OptionalInt.of(Long.compare(a, b));
            }
            return OptionalInt.of(0);
        } catch (NumberFormatException exception) {
            return OptionalInt.empty();
        }
    }
}
