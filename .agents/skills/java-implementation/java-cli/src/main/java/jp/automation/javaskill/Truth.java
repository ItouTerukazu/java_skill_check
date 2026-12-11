package jp.automation.javaskill;

/** Three-valued applicability; UNKNOWN is never interpreted as FALSE. */
public enum Truth {
    TRUE, FALSE, UNKNOWN;

    public static Truth of(Boolean value) {
        return value == null ? UNKNOWN : value ? TRUE : FALSE;
    }

    public String applicability() {
        return switch (this) {
            case TRUE -> "applicable";
            case FALSE -> "not_applicable";
            case UNKNOWN -> "unknown";
        };
    }

    public Truth not() {
        return switch (this) {
            case TRUE -> FALSE;
            case FALSE -> TRUE;
            case UNKNOWN -> UNKNOWN;
        };
    }
}
