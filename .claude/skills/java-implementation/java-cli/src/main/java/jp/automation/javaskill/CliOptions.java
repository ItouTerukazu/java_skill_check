package jp.automation.javaskill;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Strict, testable parsing for one command's named options. */
public final class CliOptions {
    private CliOptions() {}

    public static Map<String, String> parse(List<String> args, Set<String> values, Set<String> flags) {
        Map<String, String> parsed = new LinkedHashMap<>();
        for (int index = 0; index < args.size(); index++) {
            String key = args.get(index);
            JsonValues.require(!parsed.containsKey(key), "duplicate CLI option: " + key);
            if (values.contains(key)) {
                JsonValues.require(index + 1 < args.size() && !args.get(index + 1).startsWith("--"),
                        "missing option value for " + key);
                parsed.put(key, args.get(++index));
            } else if (flags.contains(key)) {
                parsed.put(key, "true");
            } else {
                throw JsonValues.invalid("unknown CLI option: " + key);
            }
        }
        return parsed;
    }
}
