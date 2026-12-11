package jp.automation.javaskill;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal strict JSON codec for the offline bootstrap CLI (Java 17+).
 *
 * <p>Only the JSON types required by the skill's bounded interchange contract
 * are supported. Duplicate keys, invalid UTF-16, invalid escapes, nonfinite
 * numbers and excessive nesting are rejected. This is not a general-purpose
 * JSON binding or schema validation framework.
 */
public final class Json {
    private static final int MAX_INPUT_CHARS = 2_097_152;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_COLLECTION_SIZE = 100_000;

    private Json() {}

    public static Object parse(String source) {
        return new Parser(source).parse();
    }

    public static String stringify(Object value) {
        StringBuilder output = new StringBuilder();
        write(value, output, 0);
        return output.toString();
    }

    private static void write(Object value, StringBuilder output, int depth) {
        if (depth > MAX_DEPTH) throw new IllegalArgumentException("JSON depth exceeds limit");
        if (value == null) {
            output.append("null");
        } else if (value instanceof String text) {
            quote(text, output);
        } else if (value instanceof Boolean || value instanceof BigDecimal
                || value instanceof Integer || value instanceof Long) {
            output.append(value);
        } else if (value instanceof Number numeric) {
            if (!Double.isFinite(numeric.doubleValue())) {
                throw new IllegalArgumentException("nonfinite JSON number");
            }
            output.append(numeric);
        } else if (value instanceof Map<?, ?> map) {
            output.append('{');
            boolean first = true;
            for (var entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new IllegalArgumentException("JSON object keys must be strings");
                }
                if (!first) output.append(',');
                first = false;
                quote(key, output);
                output.append(':');
                write(entry.getValue(), output, depth + 1);
            }
            output.append('}');
        } else if (value instanceof Iterable<?> values) {
            output.append('[');
            boolean first = true;
            for (Object item : values) {
                if (!first) output.append(',');
                first = false;
                write(item, output, depth + 1);
            }
            output.append(']');
        } else {
            throw new IllegalArgumentException("unsupported JSON type: " + value.getClass().getName());
        }
    }

    private static void quote(String input, StringBuilder output) {
        output.append('"');
        for (int index = 0; index < input.length(); index++) {
            char c = input.charAt(index);
            switch (c) {
                case '"' -> output.append("\\\"");
                case '\\' -> output.append("\\\\");
                case '\n' -> output.append("\\n");
                case '\r' -> output.append("\\r");
                case '\t' -> output.append("\\t");
                case '\b' -> output.append("\\b");
                case '\f' -> output.append("\\f");
                default -> {
                    if (c < 32) {
                        output.append("\\u").append(String.format("%04x", (int) c));
                    } else if (Character.isHighSurrogate(c)) {
                        if (index + 1 >= input.length()
                                || !Character.isLowSurrogate(input.charAt(index + 1))) {
                            throw new IllegalArgumentException("unpaired high surrogate in JSON string");
                        }
                        output.append(c).append(input.charAt(++index));
                    } else if (Character.isLowSurrogate(c)) {
                        throw new IllegalArgumentException("unpaired low surrogate in JSON string");
                    } else {
                        output.append(c);
                    }
                }
            }
        }
        output.append('"');
    }

    private static final class Parser {
        private final String text;
        private int position;

        private Parser(String text) {
            if (text == null || text.length() > MAX_INPUT_CHARS) {
                throw new IllegalArgumentException("JSON document exceeds maximum length");
            }
            this.text = text;
        }

        private Object parse() {
            whitespace();
            Object value = readValue(0);
            whitespace();
            if (position != text.length()) throw error("trailing JSON characters");
            return value;
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at character " + position);
        }

        private void whitespace() {
            while (position < text.length()) {
                char c = text.charAt(position);
                if (c != ' ' && c != '\r' && c != '\t' && c != '\n') break;
                position++;
            }
        }

        private char current() {
            if (position >= text.length()) throw error("unexpected end of JSON input");
            return text.charAt(position);
        }

        private boolean take(char value) {
            if (position < text.length() && text.charAt(position) == value) {
                position++;
                return true;
            }
            return false;
        }

        private Object readValue(int depth) {
            if (depth > MAX_DEPTH) throw error("JSON nesting too deep");
            whitespace();
            char c = current();
            if (c == '{') return readObject(depth + 1);
            if (c == '[') return readArray(depth + 1);
            if (c == '"') return readString();
            if (c == 't') { literal("true"); return Boolean.TRUE; }
            if (c == 'f') { literal("false"); return Boolean.FALSE; }
            if (c == 'n') { literal("null"); return null; }
            if (c == '-' || (c >= '0' && c <= '9')) return readNumber();
            throw error("invalid JSON value");
        }

        private void literal(String literal) {
            if (!text.startsWith(literal, position)) throw error("invalid JSON literal");
            position += literal.length();
        }

        private Map<String, Object> readObject(int depth) {
            position++;  // opening brace
            whitespace();
            Map<String, Object> object = new LinkedHashMap<>();
            if (take('}')) return object;
            while (true) {
                whitespace();
                if (current() != '"') throw error("JSON object key must be quoted");
                String key = readString();
                whitespace();
                if (!take(':')) throw error("expected ':' after JSON key");
                Object value = readValue(depth);
                if (object.containsKey(key)) throw error("duplicate JSON key: " + key);
                object.put(key, value);
                if (object.size() > MAX_COLLECTION_SIZE) throw error("object too large");
                whitespace();
                if (take('}')) return object;
                if (!take(',')) throw error("expected comma in object");
            }
        }

        private List<Object> readArray(int depth) {
            position++;  // opening bracket
            whitespace();
            List<Object> array = new ArrayList<>();
            if (take(']')) return array;
            while (true) {
                array.add(readValue(depth));
                if (array.size() > MAX_COLLECTION_SIZE) throw error("array too large");
                whitespace();
                if (take(']')) return array;
                if (!take(',')) throw error("expected comma in array");
            }
        }

        private String readString() {
            if (!take('"')) throw error("expected JSON quote");
            StringBuilder value = new StringBuilder();
            while (true) {
                char c = current();
                position++;
                if (c == '"') return value.toString();
                if (c < 32) throw error("unescaped JSON control character");
                if (c == '\\') {
                    char escaped = current();
                    position++;
                    switch (escaped) {
                        case '"' -> value.append('"');
                        case '\\' -> value.append('\\');
                        case '/' -> value.append('/');
                        case 'b' -> value.append('\b');
                        case 'f' -> value.append('\f');
                        case 'n' -> value.append('\n');
                        case 'r' -> value.append('\r');
                        case 't' -> value.append('\t');
                        case 'u' -> appendCodepoint(value, readUnicodeCodeUnit());
                        default -> throw error("invalid JSON escape");
                    }
                } else if (Character.isHighSurrogate(c)) {
                    if (position >= text.length() || !Character.isLowSurrogate(text.charAt(position))) {
                        throw error("unpaired surrogate in input string");
                    }
                    value.append(c).append(text.charAt(position++));
                } else if (Character.isLowSurrogate(c)) {
                    throw error("unpaired surrogate in input string");
                } else {
                    value.append(c);
                }
                if (value.length() > MAX_INPUT_CHARS) throw error("string too long");
            }
        }

        private void appendCodepoint(StringBuilder output, char unit) {
            if (Character.isHighSurrogate(unit)) {
                if (!take('\\') || !take('u')) throw error("missing escaped low surrogate");
                char low = readUnicodeCodeUnit();
                if (!Character.isLowSurrogate(low)) throw error("invalid low surrogate");
                output.append(unit).append(low);
            } else if (Character.isLowSurrogate(unit)) {
                throw error("unpaired low surrogate");
            } else {
                output.append(unit);
            }
        }

        private char readUnicodeCodeUnit() {
            if (position + 4 > text.length()) throw error("incomplete unicode escape");
            int codeUnit = 0;
            for (int index = 0; index < 4; index++) {
                char digit = text.charAt(position++);
                int hex = Character.digit(digit, 16);
                if (hex < 0 || !((digit >= '0' && digit <= '9')
                        || (digit >= 'a' && digit <= 'f')
                        || (digit >= 'A' && digit <= 'F'))) {
                    throw error("invalid unicode escape");
                }
                codeUnit = codeUnit * 16 + hex;
            }
            return (char) codeUnit;
        }

        private BigDecimal readNumber() {
            int start = position;
            take('-');
            if (take('0')) {
                if (position < text.length() && Character.isDigit(text.charAt(position))) {
                    throw error("leading zero in number");
                }
            } else {
                if (position >= text.length() || text.charAt(position) < '1'
                        || text.charAt(position) > '9') throw error("invalid JSON number");
                while (position < text.length() && decimalDigit(text.charAt(position))) position++;
            }
            if (take('.')) {
                if (position >= text.length() || !decimalDigit(text.charAt(position))) {
                    throw error("invalid decimal fraction");
                }
                while (position < text.length() && decimalDigit(text.charAt(position))) position++;
            }
            if (position < text.length() && (text.charAt(position) == 'e'
                    || text.charAt(position) == 'E')) {
                position++;
                if (position < text.length() && (text.charAt(position) == '+'
                        || text.charAt(position) == '-')) position++;
                if (position >= text.length() || !decimalDigit(text.charAt(position))) {
                    throw error("invalid exponent");
                }
                while (position < text.length() && decimalDigit(text.charAt(position))) position++;
            }
            try {
                return new BigDecimal(text.substring(start, position));
            } catch (NumberFormatException exception) {
                throw error("invalid JSON number");
            }
        }

        private static boolean decimalDigit(char c) {
            return c >= '0' && c <= '9';
        }
    }
}
