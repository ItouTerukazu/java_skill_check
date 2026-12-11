package jp.automation.javaskill;

import java.util.OptionalInt;

/** Strategy for comparing explicitly supported version formats. */
@FunctionalInterface
public interface VersionComparator {
    OptionalInt compare(String actualVersion, String requiredVersion);
}
